package netpulse;

/** A TCP endpoint that the operator is authorized to monitor. */
public record Target(String id, String host, int port) {
    public Target {
        if (id == null || !id.matches("[A-Za-z0-9_-]{1,40}")) throw new IllegalArgumentException("Invalid target ID");
        if (host == null || host.isBlank() || host.matches(".*[\\s,;].*")) throw new IllegalArgumentException("Invalid host");
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Invalid port");
    }
}
