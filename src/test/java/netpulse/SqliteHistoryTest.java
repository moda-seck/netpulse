package netpulse;

import java.io.IOException;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.util.Comparator;

public final class SqliteHistoryTest {
    private static long count(Path db) throws SQLException {
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + db.toAbsolutePath());
             var s = c.createStatement(); var r = s.executeQuery("SELECT COUNT(*) FROM probes")) {
            r.next(); return r.getLong(1);
        }
    }
    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("netpulse-sqlite-");
        try {
            Path csv = tmp.resolve("history.csv"), db = tmp.resolve("history.sqlite");
            var t = Instant.parse("2026-01-01T00:00:00Z");
            var failure = new Result("web", t, Result.Status.HTTP_ERROR, 3, 503);
            String content = "legacy," + t + ",UP,4\n" + failure.csv() + "\n" + failure.csv() + "\n" + failure.csv() + "\n";
            Files.writeString(csv, content);
            var history = new History(db,csv,2);
            NetPulseTest.require(count(db)==4 && history.recent().size()==2,"SQLite imports CSV and bounds memory");
            NetPulseTest.require(history.latest().get("legacy").httpStatus()==null && history.latest().get("web").httpStatus()==503,"SQLite preserves nullable HTTP codes");
            NetPulseTest.require(history.consecutiveFailures("web")==3 && history.replayIncidents().snapshot().size()==1,"SQLite restores counters and incidents beyond memory window");
            var up = new Result("web",t.plusSeconds(5),Result.Status.UP,2,200);
            history.add(up);
            history = new History(db,csv,2);
            NetPulseTest.require(count(db)==5 && history.latest().get("web").equals(up),"SQLite persists new probes without duplicate imports");
            NetPulseTest.require(history.consecutiveFailures("web")==0 && history.replayIncidents().snapshot().getFirst().closedAt().equals(up.timestamp()),"SQLite restores recovery");
            NetPulseTest.require(Files.readString(csv).equals(content),"CSV preserved unchanged");
            Path bad = tmp.resolve("bad.csv"), badDb = tmp.resolve("bad.sqlite");
            Files.writeString(bad, content + "bad row\n");
            boolean rejected=false;
            try { new History(badDb,bad,2); } catch (IOException e) { rejected=true; }
            Files.writeString(bad,content);
            new History(badDb,bad,2);
            NetPulseTest.require(rejected && count(badDb)==4,"Malformed CSV migration rolls back and can be retried");
            NetPulseTest.require(history.exportRecent(10).size()==5 && history.exportRecent(10).getFirst().id().equals("legacy"), "SQLite export includes probes outside memory window");
            NetPulseTest.require(history.exportRecent(1).equals(java.util.List.of(up)), "SQLite export limit and chronological order");
            System.out.println(NetPulseTest.count + " SQLite tests passed");
        } finally {
            try (var paths = Files.walk(tmp)) { for (var p : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p); }
        }
    }
}
