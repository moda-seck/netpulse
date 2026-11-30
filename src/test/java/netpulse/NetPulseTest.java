package netpulse;

import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.List;

/** No test framework dependency: assertions always enabled via require(). */
public class NetPulseTest {
    static int count;
    static void require(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
        System.out.println("PASS " + name); count++;
    }
    static HttpResponse<String> mutate(HttpClient client, String uri, String method, String form, boolean header, String origin) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create(uri+"/api/targets"))
                .header("Content-Type","application/x-www-form-urlencoded")
                .method(method,HttpRequest.BodyPublishers.ofString(form));
        if(header) builder.header("X-NetPulse-Action","1");
        if(origin != null) builder.header("Origin",origin);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
    public static void main(String[] args) throws Exception {
        var probe = new TcpProbe(); int port;
        try (var socket = new ServerSocket(0, 8, InetAddress.getLoopbackAddress())) {
            port = socket.getLocalPort();
            require(probe.check(new Target("local", socket.getInetAddress().getHostAddress(), port), 500).status() == Result.Status.UP, "TCP open port");
        }
        require(probe.check(new Target("local", InetAddress.getLoopbackAddress().getHostAddress(), port), 500).status() == Result.Status.REFUSED, "TCP closed port");
        var tmp = Files.createTempDirectory("netpulse-test-");
        var configFile = tmp.resolve("test.properties");
        Files.writeString(configFile, "target.local=127.0.0.1,"+port+"\ncheck.interval.seconds=1\n");
        var config = Config.load(configFile);
        require(config.targets().size()==1 && config.intervalSeconds()==1, "configuration parsing");
        boolean rejected=false;try {new Target("invalid id","localhost",80);}catch(IllegalArgumentException e){rejected=true;}
        require(rejected,"target validation");
        var file = tmp.resolve("history.csv"); var h = new History(file, 2);
        for (int i=0;i<3;i++) h.add(new Result("local",Instant.now(),Result.Status.UP,i));
        require(h.recent().size()==2 && h.latest().get("local").latencyMs()==2,"bounded history");
        require(new History(file,2).recent().size()==2,"CSV persistence and reload");
        var failureFile = tmp.resolve("failures.csv");
        var failures = new History(failureFile, 2);
        require(failures.consecutiveFailures("unknown") == 0, "unknown target failure count");
        failures.add(new Result("a", Instant.now(), Result.Status.REFUSED, 1));
        failures.add(new Result("b", Instant.now(), Result.Status.REFUSED, 1));
        failures.add(new Result("a", Instant.now(), Result.Status.TIMEOUT, 500));
        require(failures.consecutiveFailures("a") == 2 && failures.consecutiveFailures("b") == 1,
                "independent consecutive failures");
        failures = new History(failureFile, 2);
        require(failures.consecutiveFailures("a") == 2 && failures.consecutiveFailures("b") == 1,
                "failure count restored beyond memory limit");
        failures.add(new Result("a", Instant.now(), Result.Status.UP, 1));
        require(failures.consecutiveFailures("a") == 0 && failures.consecutiveFailures("b") == 1,
                "failure count reset on recovery");
        require(Json.quote("a\"\n").equals("\"a\\\"\\u000a\""),"JSON escaping");
        var oldRow = "legacy,2026-01-01T00:00:00Z,UP,4";
        require(Result.parse(oldRow).httpStatus() == null, "legacy CSV compatibility");
        var httpRow = new Result("web", Instant.now(), Result.Status.HTTP_ERROR, 12, 503);
        require(Result.parse(httpRow.csv()).equals(httpRow), "HTTP CSV roundtrip");
        Files.writeString(configFile, "target.web=127.0.0.1,443,https,/health\n");
        var secure = Config.load(configFile).targets().getFirst();
        require(secure.protocol() == Target.Protocol.HTTPS && secure.uri().toString().equals("https://127.0.0.1:443/health"), "HTTPS configuration");
        var server = com.sun.net.httpserver.HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ok", e -> { e.sendResponseHeaders(200, -1); e.close(); });
        server.createContext("/fail", e -> { e.sendResponseHeaders(503, -1); e.close(); });
        server.createContext("/redirect", e -> { e.getResponseHeaders().set("Location", "/ok"); e.sendResponseHeaders(302, -1); e.close(); });
        server.createContext("/slow", e -> {
            try { Thread.sleep(600); e.sendResponseHeaders(200, -1); }
            catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            finally { e.close(); }
        });
        server.start();
        try {
            var http = new HttpProbe(1500);
            int webPort = server.getAddress().getPort();
            var ok = http.check(new Target("web", "127.0.0.1", webPort, Target.Protocol.HTTP, "/ok"), 1500);
            require(ok.status() == Result.Status.UP && ok.httpStatus() == 200, "HTTP 200 success");
            var fail = http.check(new Target("web", "127.0.0.1", webPort, Target.Protocol.HTTP, "/fail"), 1500);
            require(fail.status() == Result.Status.HTTP_ERROR && fail.httpStatus() == 503, "HTTP 503 failure");
            var redirect = http.check(new Target("web", "127.0.0.1", webPort, Target.Protocol.HTTP, "/redirect"), 1500);
            require(redirect.status() == Result.Status.HTTP_ERROR && redirect.httpStatus() == 302, "HTTP redirects not followed");
            var slow = http.check(new Target("web", "127.0.0.1", webPort, Target.Protocol.HTTP, "/slow"), 100);
            require(slow.status() == Result.Status.TIMEOUT, "HTTP response timeout");
        } finally { server.stop(0); }
        int httpPort;try(var socket=new ServerSocket(0)){httpPort=socket.getLocalPort();}
        var cfg = new Config(httpPort,1,500,2,10,List.of(new Target("dashboard","127.0.0.1",httpPort), new Target("dashboard-http","127.0.0.1",httpPort,Target.Protocol.HTTP,"/")));
        var hist = new History(tmp.resolve("integration.csv"),10);
        try(var monitor=new Monitor(cfg,hist);var web=new Dashboard(cfg,hist,monitor)) {
            web.start(); monitor.cycle();
            var client=HttpClient.newHttpClient(); var uri="http://127.0.0.1:"+httpPort;
            var resp=client.send(HttpRequest.newBuilder(URI.create(uri+"/api/status")).build(),HttpResponse.BodyHandlers.ofString());
            require(resp.statusCode()==200 && resp.body().contains("\"status\":\"UP\""),"HTTP status integration");
            require(resp.body().contains("\"protocol\":\"HTTP\"") && resp.body().contains("\"httpStatus\":200") && hist.latest().get("dashboard-http").status() == Result.Status.UP, "HTTP monitor and API integration");
            hist.add(new Result("dashboard", Instant.now(), Result.Status.REFUSED, 1));
            hist.add(new Result("dashboard", Instant.now(), Result.Status.TIMEOUT, 500));
            var failedStatus = client.send(HttpRequest.newBuilder(URI.create(uri + "/api/status")).build(),
                    HttpResponse.BodyHandlers.ofString());
            require(failedStatus.statusCode() == 200
                    && failedStatus.body().contains("\"consecutiveFailures\":2")
                    && failedStatus.body().contains("\"status\":\"TIMEOUT\""), "HTTP failure count integration");
            require(client.send(HttpRequest.newBuilder(URI.create(uri+"/api/history")).build(),HttpResponse.BodyHandlers.ofString()).body().contains("dashboard"),"HTTP history integration");
            var csvExport = client.send(HttpRequest.newBuilder(URI.create(uri+"/api/export.csv")).build(),HttpResponse.BodyHandlers.ofString());
            require(csvExport.statusCode()==200 && csvExport.body().startsWith("target_id,timestamp,status,latency_ms,http_status\n") && csvExport.body().contains(",TIMEOUT,500,"), "CSV export with header and failures");
            require(csvExport.headers().firstValue("Content-Disposition").orElse("").contains("netpulse-probes.csv"), "CSV download filename");
            var jsonExport = client.send(HttpRequest.newBuilder(URI.create(uri+"/api/export.json")).build(),HttpResponse.BodyHandlers.ofString());
            require(jsonExport.statusCode()==200 && jsonExport.body().startsWith("[") && jsonExport.body().contains("\"httpStatus\":200"), "JSON export preserves HTTP codes");
            require(client.send(HttpRequest.newBuilder(URI.create(uri+"/api/export.csv")).POST(HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString()).statusCode()==405,"export read-only");
            require(hist.exportRecent(1).size()==1 && hist.exportRecent(1).getFirst().status()==Result.Status.TIMEOUT,"bounded export ordering");
            require(client.send(HttpRequest.newBuilder(URI.create(uri+"/")).build(),HttpResponse.BodyHandlers.ofString()).body().contains("NetPulse"),"dashboard resource");
            require(client.send(HttpRequest.newBuilder(URI.create(uri+"/missing")).build(),HttpResponse.BodyHandlers.ofString()).statusCode()==404,"unknown route");
            require(client.send(HttpRequest.newBuilder(URI.create(uri+"/api/status")).POST(HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString()).statusCode()==405,"read-only API");
        }
        var tracker = new IncidentTracker();
        var instant = Instant.parse("2026-01-01T00:00:00Z");
        var failure = new Result("a", instant, Result.Status.REFUSED, 1);
        tracker.accept(failure); tracker.accept(failure);
        require(tracker.snapshot().isEmpty(), "incident threshold filters short failures");
        tracker.accept(new Result("b", instant, Result.Status.TIMEOUT, 1));
        tracker.accept(new Result("a", instant.plusSeconds(10), Result.Status.TIMEOUT, 1));
        require(tracker.snapshot().size()==1 && tracker.snapshot().getFirst().openedAt().equals(instant.plusSeconds(10)), "incident opens on third failure per target");
        tracker.accept(failure);
        require(tracker.snapshot().size()==1, "no duplicate open incident");
        tracker.accept(new Result("a", instant.plusSeconds(20), Result.Status.UP, 1));
        require(tracker.snapshot().getFirst().closedAt().equals(instant.plusSeconds(20)), "incident closes on recovery");
        tracker.accept(failure); tracker.accept(failure);
        require(tracker.snapshot().size()==1, "recovery resets incident threshold");
        var incidentFile = tmp.resolve("incidents-history.csv");
        Files.writeString(incidentFile, failure.csv()+"\n"+failure.csv()+"\n"+failure.csv()+"\n");
        var replay = IncidentTracker.replay(incidentFile);
        require(replay.snapshot().size()==1 && replay.snapshot().getFirst().closedAt()==null, "incident reconstructed from CSV");
        var incidentRegistry = new TargetRegistry(cfg.targets(), cfg.historyLimit(), null, java.util.Set.of());
        try (var monitor = new Monitor(cfg, hist, incidentRegistry, replay); var web = new Dashboard(cfg, hist, monitor)) {
            web.start();
            var client = HttpClient.newHttpClient();
            var response = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+httpPort+"/api/incidents")).build(), HttpResponse.BodyHandlers.ofString());
            require(response.statusCode()==200 && response.body().contains("\"id\":\"a\"") && response.body().contains("\"active\":false"), "incident API marks retired targets");
        }
        var registryFile = tmp.resolve("targets.properties");
        var registry = new TargetRegistry(cfg.targets(), cfg.historyLimit(), registryFile, java.util.Set.of());
        try (var monitor = new Monitor(cfg, hist, registry); var web = new Dashboard(cfg, hist, monitor)) {
            web.start();
            var client = HttpClient.newHttpClient();
            String uri = "http://127.0.0.1:" + httpPort;
            String form = "id=new-http&host=127.0.0.1&port="+httpPort+"&protocol=HTTP&path=%2F";
            require(mutate(client, uri, "POST", form, false, null).statusCode()==403, "mutation requires action header");
            require(mutate(client, uri, "POST", form, true, "https://evil.example").statusCode()==403, "cross-origin write rejected");
            require(mutate(client, uri, "POST", form.replace("host=127.0.0.1", "host=+127.0.0.1+"), true, null).statusCode()==201, "add target API with surrounding host spaces");
            require(registry.snapshot().stream().anyMatch(t -> t.id().equals("new-http") && t.host().equals("127.0.0.1")), "host normalized before persistence");
            require(registry.snapshot().size()==3 && new TargetRegistry(cfg.targets(),10,registryFile,java.util.Set.of()).snapshot().size()==3, "target registry persistence");
            monitor.cycle();
            require(hist.latest().get("new-http").status()==Result.Status.UP, "new target probed without restart");
            require(mutate(client, uri, "POST", form, true, null).statusCode()==400, "duplicate ID rejected");
            require(mutate(client, uri, "POST", "id=bad&host=localhost&port=0&protocol=TCP", true, null).statusCode()==400, "invalid endpoint rejected");
            require(mutate(client, uri, "PUT", form.replace("new-http","new-http-v2")+"&oldId=new-http", true, null).statusCode()==200, "replace target API");
            require(registry.snapshot().stream().noneMatch(t->t.id().equals("new-http")) && hist.latest().containsKey("new-http"), "old measurements retained on edit");
            require(mutate(client, uri, "DELETE", "id=new-http-v2", true, null).statusCode()==200, "remove target API");
            var reload = new TargetRegistry(cfg.targets(),10,registryFile,java.util.Set.of());
            require(reload.snapshot().size()==2 && mutate(client,uri,"POST",form,true,null).statusCode()==400, "deletion persists and retired ID cannot be reused");
            require(mutate(client,uri,"DELETE","id=missing",true,null).statusCode()==404, "unknown target rejected");
        }
        try(var paths=Files.walk(tmp)){for(var p:paths.sorted(java.util.Comparator.reverseOrder()).toList())Files.delete(p);}
        System.out.println(count+" tests passed");
    }
}
