package netpulse;

import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;

public final class Main {
    public static void main(String[] args) throws Exception {
        Path configPath = Path.of(args.length > 0 ? args[0] : "netpulse.properties");
        Path historyPath = Path.of(args.length > 1 ? args[1] : "data/history.csv");
        Config config = Config.load(configPath);
        History history = new History(historyPath, config.historyLimit());
        var registry = new TargetRegistry(config.targets(), config.historyLimit(),
                historyPath.resolveSibling("targets.properties"), history.latest().keySet());
        try (Monitor monitor = new Monitor(config, history, registry, IncidentTracker.replay(historyPath)); Dashboard web = new Dashboard(config, history, monitor)) {
            var stop = new CountDownLatch(1);
            Runtime.getRuntime().addShutdownHook(new Thread(stop::countDown));
            web.start(); monitor.start();
            System.out.println("NetPulse dashboard: http://127.0.0.1:" + config.port());
            stop.await();
        }
    }
}
