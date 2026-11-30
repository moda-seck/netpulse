package netpulse;

import java.nio.file.*;
import java.io.IOException;
import java.util.*;

public record Config(int port, int intervalSeconds, int timeoutMs, int workers, int historyLimit, List<Target> targets) {
    public static Config load(Path path) throws IOException {
        Properties p = new Properties();
        try (var in = Files.newInputStream(path)) { p.load(in); }
        int port = number(p, "server.port", 8080, 1, 65535);
        int interval = number(p, "check.interval.seconds", 10, 1, 3600);
        int timeout = number(p, "check.timeout.ms", 1500, 100, 30000);
        int workers = number(p, "check.workers", 4, 1, 32);
        int history = number(p, "history.limit", 2000, 10, 100000);
        List<Target> targets = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (String name : p.stringPropertyNames().stream().sorted().toList()) {
            if (!name.startsWith("target.")) continue;
            String[] fields = p.getProperty(name).split(",", -1);
            if (fields.length != 2 && fields.length != 4)
                throw new IllegalArgumentException("Expected host,port or host,port,protocol,path for " + name);
            var t = fields.length == 2
                ? new Target(name.substring(7), fields[0].trim(), Integer.parseInt(fields[1].trim()))
                : new Target(name.substring(7), fields[0].trim(), Integer.parseInt(fields[1].trim()),
                    Target.Protocol.valueOf(fields[2].trim().toUpperCase(Locale.ROOT)), fields[3].trim());
            if (!ids.add(t.id())) throw new IllegalArgumentException("Duplicate target ID");
            targets.add(t);
        }
        if (targets.isEmpty() || targets.size() > 100) throw new IllegalArgumentException("Configure 1 to 100 targets");
        if (history < targets.size()) throw new IllegalArgumentException("history.limit must cover all targets");
        return new Config(port, interval, timeout, workers, history, List.copyOf(targets));
    }
    private static int number(Properties p, String key, int fallback, int min, int max) {
        int n = Integer.parseInt(p.getProperty(key, Integer.toString(fallback)));
        if (n < min || n > max) throw new IllegalArgumentException(key + " outside allowed range");
        return n;
    }
}
