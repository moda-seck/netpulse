package netpulse;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.logging.Logger;

/**
 * Bounded in-memory history with persistent CSV storage
 * and consecutive failure tracking.
 */
public final class History {

    private static final Logger LOG =
            Logger.getLogger(History.class.getName());

    private final Path file;
    private final int limit;
    private final SqliteHistoryStore sqlite;

    private final ArrayDeque<Result> rows = new ArrayDeque<>();

    private final Map<String, Result> latest = new HashMap<>();

    private final Map<String, Integer> consecutiveFailures =
            new HashMap<>();

    public History(Path file, int limit) throws IOException {

        this.file = file;
        this.limit = limit;
        this.sqlite = null;

        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }

        if (Files.exists(file)) {

            try (var lines = Files.lines(file)) {

                lines.forEach(line -> {

                    try {
                        remember(Result.parse(line));

                    } catch (RuntimeException e) {
                        LOG.warning("Ignoring malformed history row");
                    }

                });
            }
        }
    }

    /** SQLite is the production backend; CSV constructor remains for legacy fixtures. */
    public History(Path database, Path legacyCsv, int limit) throws IOException {
        this.file = legacyCsv;
        this.limit = limit;
        this.sqlite = new SqliteHistoryStore(database, legacyCsv);
        sqlite.replay(this::remember);
    }

    public synchronized IncidentTracker replayIncidents() throws IOException {
        if (sqlite == null) return IncidentTracker.replay(file);
        var tracker = new IncidentTracker();
        sqlite.replay(tracker::accept);
        return tracker;
    }

    private void remember(Result r) {

        rows.addLast(r);

        while (rows.size() > limit) {
            rows.removeFirst();
        }

        latest.put(r.id(), r);

        if (r.status() == Result.Status.UP) {

            consecutiveFailures.put(r.id(), 0);

        } else {

            consecutiveFailures.merge(r.id(), 1, Integer::sum);

        }
    }

    public synchronized void add(Result r) throws IOException {

        if (sqlite != null) {
            sqlite.append(r);
        } else {
        Files.writeString(
                file,
                r.csv() + "\n",
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND
        );
        }

        remember(r);
    }

    /** Bounded export: SQLite can return more than the live memory window. */
    public synchronized List<Result> exportRecent(int max) throws IOException {
        if (max < 1 || max > 10_000) throw new IllegalArgumentException("Invalid export limit");
        if (sqlite != null) return sqlite.exportRecent(max);
        var snapshot = List.copyOf(rows);
        return snapshot.subList(Math.max(0, snapshot.size() - max), snapshot.size());
    }

    public synchronized List<Result> recent() {
        return List.copyOf(rows);
    }

    public synchronized Map<String, Result> latest() {
        return Map.copyOf(latest);
    }

    public synchronized int consecutiveFailures(String id) {
        return consecutiveFailures.getOrDefault(id, 0);
    }
}