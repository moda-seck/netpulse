package netpulse;

import java.time.Instant;

public record Result(String id, Instant timestamp, Status status, long latencyMs, Integer httpStatus) {
    public enum Status { UP, REFUSED, TIMEOUT, DNS_ERROR, IO_ERROR, HTTP_ERROR, TLS_ERROR }
    public Result(String id, Instant timestamp, Status status, long latencyMs) {
        this(id, timestamp, status, latencyMs, null);
    }
    public String csv() { return id + "," + timestamp + "," + status + "," + latencyMs + "," + (httpStatus == null ? "" : httpStatus); }
    public static Result parse(String line) {
        String[] v = line.split(",", -1);
        if (v.length != 4 && v.length != 5) throw new IllegalArgumentException("Malformed history row");
        return new Result(v[0], Instant.parse(v[1]), Status.valueOf(v[2]), Long.parseLong(v[3]),
                v.length == 5 && !v[4].isEmpty() ? Integer.valueOf(v[4]) : null);
    }
}
