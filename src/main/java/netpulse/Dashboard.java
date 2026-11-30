package netpulse;

import com.sun.net.httpserver.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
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
                targets = monitor.registry().snapshot().stream().map(t ->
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
        server.createContext("/api/targets", exchange -> mutate(exchange, config.port(), monitor.registry()));
        server.createContext("/api/incidents", exchange -> {
            if (!valid(exchange, "/api/incidents")) return;
            var active = monitor.registry().snapshot().stream().map(Target::id).collect(Collectors.toSet());
            String items = monitor.incidents().snapshot().stream().map(i ->
                    "{\"id\":" + Json.quote(i.id())
                    + ",\"openedAt\":" + Json.quote(i.openedAt().toString())
                    + ",\"closedAt\":" + (i.closedAt() == null ? "null" : Json.quote(i.closedAt().toString()))
                    + ",\"cause\":" + Json.quote(i.cause().name())
                    + ",\"active\":" + active.contains(i.id()) + "}").collect(Collectors.joining(",", "[", "]"));
            send(exchange, 200, "application/json", items);
        });
        server.createContext("/api/history", exchange -> {
            if (!valid(exchange, "/api/history")) return;
            send(exchange, 200, "application/json", history.recent().stream().map(Json::result).collect(Collectors.joining(",", "[", "]")));
        });
        server.createContext("/api/export.csv", exchange -> export(exchange, history, config.port(), true));
        server.createContext("/api/export.json", exchange -> export(exchange, history, config.port(), false));
        server.createContext("/", exchange -> {
            if (!valid(exchange, "/")) return;
            try (var in = Dashboard.class.getResourceAsStream("/index.html")) {
                if (in == null) { send(exchange, 500, "text/plain", "Dashboard resource missing"); return; }
                send(exchange, 200, "text/html", new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        });
    }
    private static void export(HttpExchange e, History history, int port, boolean csv) throws IOException {
        String extension = csv ? "csv" : "json";
        if (!valid(e, "/api/export." + extension)) return;
        String host = e.getRequestHeaders().getFirst("Host");
        if (!("127.0.0.1:" + port).equals(host) && !("localhost:" + port).equals(host)) {
            send(e, 403, "text/plain", "Local access only"); return;
        }
        List<Result> rows;
        try { rows = history.exportRecent(10_000); }
        catch (IOException ex) { send(e, 500, "text/plain", "Cannot export history"); return; }
        String body = csv ? rows.stream().map(Result::csv).collect(Collectors.joining("\n",
                "target_id,timestamp,status,latency_ms,http_status\n", rows.isEmpty() ? "" : "\n"))
                : rows.stream().map(Json::result).collect(Collectors.joining(",", "[", "]"));
        e.getResponseHeaders().set("Content-Disposition", "attachment; filename=netpulse-probes." + extension);
        send(e, 200, csv ? "text/csv" : "application/json", body);
    }

    private static void mutate(HttpExchange e, int port, TargetRegistry registry) throws IOException {
        if (!e.getRequestURI().getPath().equals("/api/targets")) { send(e, 404, "text/plain", "Not found"); return; }
        String method = e.getRequestMethod();
        if (!Set.of("POST", "PUT", "DELETE").contains(method)) {
            e.getResponseHeaders().set("Allow", "POST, PUT, DELETE");
            send(e, 405, "text/plain", "Method not allowed"); return;
        }
        // Loopback binding alone does not prevent browser cross-origin writes or DNS rebinding.
        String host = e.getRequestHeaders().getFirst("Host");
        String origin = e.getRequestHeaders().getFirst("Origin");
        var hosts = Set.of("127.0.0.1:" + port, "localhost:" + port);
        if (host == null || !hosts.contains(host) || (origin != null && !origin.equals("http://" + host))
                || !"1".equals(e.getRequestHeaders().getFirst("X-NetPulse-Action"))) {
            send(e, 403, "text/plain", "Local same-origin requests only"); return;
        }
        String type = e.getRequestHeaders().getFirst("Content-Type");
        if (type == null || !type.split(";", 2)[0].trim().equalsIgnoreCase("application/x-www-form-urlencoded")) {
            send(e, 415, "text/plain", "Expected form data"); return;
        }
        byte[] bytes = e.getRequestBody().readNBytes(8193);
        if (bytes.length > 8192) { send(e, 413, "text/plain", "Request too large"); return; }
        try {
            Map<String,String> fields = new HashMap<>();
            for (String part : new String(bytes, StandardCharsets.UTF_8).split("&")) {
                String[] pair = part.split("=", 2);
                if (pair.length != 2 || fields.putIfAbsent(URLDecoder.decode(pair[0], StandardCharsets.UTF_8),
                        URLDecoder.decode(pair[1], StandardCharsets.UTF_8)) != null)
                    throw new IllegalArgumentException("Invalid form data");
            }
            if (method.equals("DELETE")) registry.remove(required(fields, "id"));
            else {
                var target = new Target(required(fields, "id"), required(fields, "host").strip(),
                        Integer.parseInt(required(fields, "port")), Target.Protocol.valueOf(required(fields, "protocol")),
                        fields.getOrDefault("path", ""));
                registry.replace(method.equals("PUT") ? required(fields, "oldId") : null, target);
            }
            send(e, method.equals("POST") ? 201 : 200, "application/json", "{\"ok\":true}");
        } catch (NoSuchElementException ex) { send(e, 404, "text/plain", ex.getMessage()); }
        catch (IllegalArgumentException ex) { send(e, 400, "text/plain", ex.getMessage()); }
        catch (IOException ex) { send(e, 500, "text/plain", "Could not persist target registry"); }
    }
    private static String required(Map<String,String> fields, String key) {
        String value = fields.get(key);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing " + key);
        return value;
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
