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
        int httpPort;try(var socket=new ServerSocket(0)){httpPort=socket.getLocalPort();}
        var cfg = new Config(httpPort,1,500,2,10,List.of(new Target("dashboard","127.0.0.1",httpPort)));
        var hist = new History(tmp.resolve("integration.csv"),10);
        try(var monitor=new Monitor(cfg,hist);var web=new Dashboard(cfg,hist,monitor)) {
            web.start(); monitor.cycle();
            var client=HttpClient.newHttpClient(); var uri="http://127.0.0.1:"+httpPort;
            var resp=client.send(HttpRequest.newBuilder(URI.create(uri+"/api/status")).build(),HttpResponse.BodyHandlers.ofString());
            require(resp.statusCode()==200 && resp.body().contains("\"status\":\"UP\""),"HTTP status integration");
            hist.add(new Result("dashboard", Instant.now(), Result.Status.REFUSED, 1));
            hist.add(new Result("dashboard", Instant.now(), Result.Status.TIMEOUT, 500));
            var failedStatus = client.send(HttpRequest.newBuilder(URI.create(uri + "/api/status")).build(),
                    HttpResponse.BodyHandlers.ofString());
            require(failedStatus.statusCode() == 200
                    && failedStatus.body().contains("\"consecutiveFailures\":2")
                    && failedStatus.body().contains("\"status\":\"TIMEOUT\""), "HTTP failure count integration");
            require(client.send(HttpRequest.newBuilder(URI.create(uri+"/api/history")).build(),HttpResponse.BodyHandlers.ofString()).body().contains("dashboard"),"HTTP history integration");
            require(client.send(HttpRequest.newBuilder(URI.create(uri+"/")).build(),HttpResponse.BodyHandlers.ofString()).body().contains("NetPulse"),"dashboard resource");
            require(client.send(HttpRequest.newBuilder(URI.create(uri+"/missing")).build(),HttpResponse.BodyHandlers.ofString()).statusCode()==404,"unknown route");
            require(client.send(HttpRequest.newBuilder(URI.create(uri+"/api/status")).POST(HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString()).statusCode()==405,"read-only API");
        }
        try(var paths=Files.walk(tmp)){for(var p:paths.sorted(java.util.Comparator.reverseOrder()).toList())Files.delete(p);}
        System.out.println(count+" tests passed");
    }
}
