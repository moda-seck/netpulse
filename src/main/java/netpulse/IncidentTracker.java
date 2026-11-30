package netpulse;

import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.logging.Logger;

/** Rebuilds incidents from the durable probe log; one open incident per target. */
public final class IncidentTracker {
    private static final Logger LOG = Logger.getLogger(IncidentTracker.class.getName());
    public static final int THRESHOLD = 3;
    private static final int CLOSED_LIMIT = 100;
    public record Incident(String id, Instant openedAt, Instant closedAt, Result.Status cause) {}
    private final Map<String, Integer> failures = new HashMap<>();
    private final Map<String, Incident> open = new HashMap<>();
    private final ArrayDeque<Incident> closed = new ArrayDeque<>();

    public static IncidentTracker replay(Path file) throws IOException {
        var tracker = new IncidentTracker();
        if (Files.exists(file)) {
            try (var lines = Files.lines(file)) {
                lines.forEach(line -> {
                    try { tracker.accept(Result.parse(line)); }
                    catch (RuntimeException e) { LOG.warning("Ignoring malformed incident source row"); }
                });
            }
        }
        return tracker;
    }

    public synchronized void accept(Result result) {
        String id = result.id();
        if (result.status() == Result.Status.UP) {
            failures.remove(id);
            Incident previous = open.remove(id);
            if (previous != null) {
                closed.addLast(new Incident(id, previous.openedAt(), result.timestamp(), previous.cause()));
                if (closed.size() > CLOSED_LIMIT) closed.removeFirst();
            }
        } else if (!open.containsKey(id)) {
            int count = failures.merge(id, 1, Integer::sum);
            if (count >= THRESHOLD) {
                open.put(id, new Incident(id, result.timestamp(), null, result.status()));
                failures.remove(id);
            }
        }
    }

    public synchronized List<Incident> snapshot() {
        var all = new ArrayList<>(open.values());
        all.addAll(closed);
        all.sort(Comparator.comparing(Incident::openedAt).reversed().thenComparing(Incident::id));
        return List.copyOf(all);
    }
}
