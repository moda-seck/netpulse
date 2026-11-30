package netpulse;

import java.util.*;
import java.util.concurrent.*;
import java.util.logging.*;

public final class Monitor implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(Monitor.class.getName());
    private final Config config;
    private final History history;
    private final TargetRegistry registry;
    private final IncidentTracker incidents;
    private final ExecutorService workers;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private final TcpProbe probe = new TcpProbe();
    private final HttpProbe httpProbe;
    private volatile String error = "";
    public Monitor(Config config, History history) throws java.io.IOException {
        this(config, history, new TargetRegistry(config.targets(), config.historyLimit(), null, history.latest().keySet()));
    }
    public Monitor(Config config, History history, TargetRegistry registry) {
        this(config, history, registry, seedIncidents(history));
    }
    public Monitor(Config config, History history, TargetRegistry registry, IncidentTracker incidents) {
        this.config = config; this.history = history; this.registry = registry; this.incidents = incidents;
        httpProbe = new HttpProbe(config.timeoutMs());
        workers = Executors.newFixedThreadPool(config.workers());
    }
    private static IncidentTracker seedIncidents(History history) {
        var tracker = new IncidentTracker();
        history.recent().forEach(tracker::accept);
        return tracker;
    }
    public IncidentTracker incidents() { return incidents; }
    public void start() { timer.scheduleWithFixedDelay(this::cycle, 0, config.intervalSeconds(), TimeUnit.SECONDS); }
    void cycle() {
        try {
            var tasks = registry.snapshot().stream().<Callable<Result>>map(t -> () -> t.protocol() == Target.Protocol.TCP
                    ? probe.check(t, config.timeoutMs()) : httpProbe.check(t, config.timeoutMs())).toList();
            error = "";
            for (var future : workers.invokeAll(tasks)) {
                var r = future.get();
                var old = history.latest().get(r.id());
                history.add(r);
                incidents.accept(r);
                if (old == null || old.status() != r.status()) LOG.info(r.id() + " -> " + r.status());
            }
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        catch (Exception e) { error = "Monitoring cycle failed; inspect server logs."; LOG.log(Level.WARNING, error, e); }
    }
    public TargetRegistry registry() { return registry; }
    public String error() { return error; }
    @Override public void close() { timer.shutdownNow(); workers.shutdownNow(); }
}
