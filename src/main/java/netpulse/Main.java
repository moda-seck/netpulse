package netpulse;

import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;

public final class Main {
    public static void main(String[] args) throws Exception {
        Path configPath = Path.of(args.length > 0 ? args[0] : "netpulse.properties");
        Path historyPath = Path.of(args.length > 1 ? args[1] : "data/history.csv");
        Config config = Config.load(configPath);
        String filename = historyPath.getFileName().toString();
        Path database = historyPath.resolveSibling(filename.endsWith(".csv")
                ? filename.substring(0, filename.length() - 4) + ".sqlite" : filename + ".sqlite");
        History history = new History(database, historyPath, config.historyLimit());
        System.out.println("SQLite history: " + database.toAbsolutePath());
        var registry = new TargetRegistry(config.targets(), config.historyLimit(),
                historyPath.resolveSibling("targets.properties"), history.latest().keySet());
        try (Monitor monitor = new Monitor(config, history, registry, history.replayIncidents()); Dashboard web = new Dashboard(config, history, monitor)) {
            var stop = new CountDownLatch(1);
            Runtime.getRuntime().addShutdownHook(new Thread(stop::countDown));
            web.start(); monitor.start();
            System.out.println("NetPulse dashboard: http://127.0.0.1:" + config.port());
            stop.await();
        }
    }
}
