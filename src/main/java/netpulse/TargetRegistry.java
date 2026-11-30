package netpulse;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Immutable snapshots for readers; persist changes before publishing a new snapshot. */
public final class TargetRegistry {
    private final Path file;
    private final int limit;
    private volatile List<Target> targets;
    private Set<String> used;

    public TargetRegistry(List<Target> initial, int limit, Path file, Set<String> historicalIds) throws IOException {
        this.file = file;
        this.limit = Math.min(100, limit);
        var active = new ArrayList<>(initial);
        var ids = new HashSet<>(historicalIds);
        if (file != null && Files.exists(file)) {
            Properties p = new Properties();
            try (var in = Files.newInputStream(file)) { p.load(in); }
            if (!"1".equals(p.getProperty("version"))) throw new IOException("Unknown target registry format");
            active.clear();
            for (String key : p.stringPropertyNames().stream().sorted().toList()) {
                if (key.startsWith("used.")) ids.add(key.substring(5));
                if (!key.startsWith("target.")) continue;
                String id = key.substring(7);
                active.add(new Target(id, p.getProperty(key), Integer.parseInt(p.getProperty("port."+id)),
                        Target.Protocol.valueOf(p.getProperty("protocol."+id)), p.getProperty("path."+id, "")));
            }
        }
        if (active.size() > this.limit) throw new IllegalArgumentException("Too many active targets");
        active.forEach(t -> ids.add(t.id()));
        targets = List.copyOf(active);
        used = Set.copyOf(ids);
    }

    public List<Target> snapshot() { return targets; }

    /** Editing an endpoint requires a new ID so old measurements cannot be mixed. */
    public synchronized void replace(String oldId, Target target) throws IOException {
        var next = new ArrayList<>(targets);
        if (oldId != null && !next.removeIf(t -> t.id().equals(oldId)))
            throw new NoSuchElementException("Unknown target");
        if (used.contains(target.id())) throw new IllegalArgumentException("ID already used; choose a new one");
        if (next.size() >= limit) throw new IllegalArgumentException("Target limit reached");
        next.add(target);
        var ids = new HashSet<>(used);
        ids.add(target.id());
        persist(next, ids);
    }

    public synchronized void remove(String id) throws IOException {
        var next = new ArrayList<>(targets);
        if (!next.removeIf(t -> t.id().equals(id))) throw new NoSuchElementException("Unknown target");
        persist(next, used);
    }

    private void persist(List<Target> next, Set<String> ids) throws IOException {
        if (file != null) {
            Path destination = file.toAbsolutePath();
            Files.createDirectories(destination.getParent());
            Properties p = new Properties();
            p.setProperty("version", "1");
            for (String id : ids) p.setProperty("used." + id, "true");
            for (Target t : next) {
                p.setProperty("target." + t.id(), t.host());
                p.setProperty("port." + t.id(), Integer.toString(t.port()));
                p.setProperty("protocol." + t.id(), t.protocol().name());
                p.setProperty("path." + t.id(), t.path());
            }
            Path temp = Files.createTempFile(destination.getParent(), "targets-", ".tmp");
            try {
                try (var out = Files.newOutputStream(temp)) { p.store(out, "NetPulse dynamic targets"); }
                Files.move(temp, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally { Files.deleteIfExists(temp); }
        }
        used = Set.copyOf(ids);
        targets = List.copyOf(next);
    }
}
