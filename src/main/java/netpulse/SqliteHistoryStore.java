package netpulse;

import java.io.IOException;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.util.function.Consumer;

/** Durable, ordered probe log. CSV migration is transactional and runs only once. */
final class SqliteHistoryStore {
    private final String url;
    private static final String INSERT = "INSERT INTO probes(target_id, timestamp, status, latency_ms, http_status) VALUES (?, ?, ?, ?, ?)";

    SqliteHistoryStore(Path db, Path legacyCsv) throws IOException {
        if (db.getParent() != null) Files.createDirectories(db.getParent());
        url = "jdbc:sqlite:" + db.toAbsolutePath();
        try (Connection c = connect()) {
            c.setAutoCommit(false);
            try {
                try (Statement s = c.createStatement()) {
                    s.executeUpdate("CREATE TABLE IF NOT EXISTS probes (seq INTEGER PRIMARY KEY, target_id TEXT NOT NULL, timestamp TEXT NOT NULL, status TEXT NOT NULL, latency_ms INTEGER NOT NULL, http_status INTEGER)");
                    s.executeUpdate("CREATE INDEX IF NOT EXISTS probes_target_seq ON probes(target_id, seq)");
                    s.executeUpdate("CREATE TABLE IF NOT EXISTS metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
                }
                // The marker and all imported rows commit together, or none do.
                boolean imported;
                try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT 1 FROM metadata WHERE key='csv_migrated'")) {
                    imported = rs.next();
                }
                if (!imported) {
                    if (Files.exists(legacyCsv)) {
                        try (var reader = Files.newBufferedReader(legacyCsv); var statement = c.prepareStatement(INSERT)) {
                            String line; int lineNumber = 0;
                            while ((line = reader.readLine()) != null) {
                                lineNumber++;
                                if (line.isBlank()) continue;
                                Result r;
                                try { r = Result.parse(line); }
                                catch (RuntimeException e) { throw new IOException("Invalid CSV row " + lineNumber + "; migration rolled back", e); }
                                bind(statement, r);
                                statement.executeUpdate();
                            }
                        }
                    }
                    try (Statement s = c.createStatement()) {
                        s.executeUpdate("INSERT INTO metadata(key,value) VALUES ('csv_migrated','1')");
                    }
                }
                c.commit();
            } catch (SQLException | IOException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        } catch (SQLException e) { throw new IOException("Cannot initialize SQLite history", e); }
    }

    private Connection connect() throws SQLException {
        Connection c = DriverManager.getConnection(url);
        try (Statement s = c.createStatement()) { s.execute("PRAGMA busy_timeout=5000"); }
        catch (SQLException e) { c.close(); throw e; }
        return c;
    }

    private static void bind(PreparedStatement p, Result r) throws SQLException {
        p.setString(1, r.id());
        p.setString(2, r.timestamp().toString());
        p.setString(3, r.status().name());
        p.setLong(4, r.latencyMs());
        if (r.httpStatus() == null) p.setNull(5, Types.INTEGER);
        else p.setInt(5, r.httpStatus());
    }

    void append(Result r) throws IOException {
        try (Connection c = connect(); PreparedStatement p = c.prepareStatement(INSERT)) {
            bind(p, r);
            p.executeUpdate();
        } catch (SQLException e) { throw new IOException("Cannot persist probe", e); }
    }

    /** Latest persisted probes, returned in chronological insertion order. */
    java.util.List<Result> exportRecent(int limit) throws IOException {
        var rows = new java.util.ArrayList<Result>();
        try (Connection c = connect(); PreparedStatement p = c.prepareStatement(
                "SELECT target_id,timestamp,status,latency_ms,http_status FROM probes ORDER BY seq DESC LIMIT ?")) {
            p.setInt(1, limit);
            try (ResultSet rs = p.executeQuery()) {
                while (rs.next()) {
                    int code = rs.getInt(5);
                    Integer http = rs.wasNull() ? null : code;
                    rows.add(new Result(rs.getString(1), Instant.parse(rs.getString(2)),
                            Result.Status.valueOf(rs.getString(3)), rs.getLong(4), http));
                }
            }
        } catch (SQLException e) { throw new IOException("Cannot export SQLite history", e); }
        java.util.Collections.reverse(rows);
        return java.util.List.copyOf(rows);
    }

    void replay(Consumer<Result> consumer) throws IOException {
        try (Connection c = connect(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT target_id,timestamp,status,latency_ms,http_status FROM probes ORDER BY seq")) {
            while (rs.next()) {
                int code = rs.getInt(5);
                Integer http = rs.wasNull() ? null : code;
                consumer.accept(new Result(rs.getString(1), Instant.parse(rs.getString(2)),
                        Result.Status.valueOf(rs.getString(3)), rs.getLong(4), http));
            }
        } catch (SQLException e) { throw new IOException("Cannot read SQLite history", e); }
    }
}
