package netpulse;

import java.time.Instant;

public record Result(String id, Instant timestamp, Status status, long latencyMs) {
    public enum Status { UP, REFUSED, TIMEOUT, DNS_ERROR, IO_ERROR }
    public String csv() { return id + "," + timestamp + "," + status + "," + latencyMs; }
    public static Result parse(String line) {
        String[] v = line.split(",", -1);
        if (v.length != 4) throw new IllegalArgumentException("Malformed history row");
        return new Result(v[0], Instant.parse(v[1]), Status.valueOf(v[2]), Long.parseLong(v[3]));
    }
}
