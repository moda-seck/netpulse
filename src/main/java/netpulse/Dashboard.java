package netpulse;

import com.sun.net.httpserver.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.stream.Collectors;

public final class Dashboard implements AutoCloseable {
    private final HttpServer server;
    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    public Dashboard(Config config, History history, Monitor monitor) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", config.port()), 16);
        server.setExecutor(executor);
        server.createContext("/api/status", exchange -> {
            if (!valid(exchange, "/api/status")) return;
            String targets;
            // Read the latest result and its failure count atomically.
            synchronized (history) {
                var latest = history.latest();
                targets = config.targets().stream().map(t ->
                        "{\"id\":" + Json.quote(t.id())
                        + ",\"host\":" + Json.quote(t.host())
                        + ",\"port\":" + t.port()
                        + ",\"protocol\":" + Json.quote(t.protocol().name())
                        + ",\"path\":" + Json.quote(t.path())
                        + ",\"consecutiveFailures\":" + history.consecutiveFailures(t.id())
                        + ",\"latest\":" + (latest.containsKey(t.id())
                                ? Json.result(latest.get(t.id())) : "null")
                        + "}").collect(Collectors.joining(","));
            }
            send(exchange, 200, "application/json", "{\"intervalSeconds\":" + config.intervalSeconds() + ",\"error\":" + Json.quote(monitor.error()) + ",\"targets\":[" + targets + "]}");
        });
        server.createContext("/api/history", exchange -> {
            if (!valid(exchange, "/api/history")) return;
            send(exchange, 200, "application/json", history.recent().stream().map(Json::result).collect(Collectors.joining(",", "[", "]")));
        });
        server.createContext("/", exchange -> {
            if (!valid(exchange, "/")) return;
            try (var in = Dashboard.class.getResourceAsStream("/index.html")) {
                if (in == null) { send(exchange, 500, "text/plain", "Dashboard resource missing"); return; }
                send(exchange, 200, "text/html", new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        });
    }
    private static boolean valid(HttpExchange e, String path) throws IOException {
        if (!e.getRequestURI().getPath().equals(path)) { send(e, 404, "text/plain", "Not found"); return false; }
        if (!e.getRequestMethod().equals("GET")) { e.getResponseHeaders().set("Allow", "GET"); send(e, 405, "text/plain", "Method not allowed"); return false; }
        return true;
    }
    private static void send(HttpExchange e, int code, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        e.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
        e.getResponseHeaders().set("Cache-Control", "no-store");
        e.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        e.getResponseHeaders().set("X-Frame-Options", "DENY");
        e.getResponseHeaders().set("Content-Security-Policy", "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'");
        try { e.sendResponseHeaders(code, bytes.length); e.getResponseBody().write(bytes); }
        finally { e.close(); }
    }
    public void start() { server.start(); }
    @Override public void close() { server.stop(0); executor.shutdownNow(); }
}
