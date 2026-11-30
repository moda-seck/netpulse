package netpulse;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Objects;

/** Endpoint that the operator is authorized to monitor. */
public record Target(String id, String host, int port, Protocol protocol, String path) {
    public enum Protocol { TCP, HTTP, HTTPS }

    public Target(String id, String host, int port) {
        this(id, host, port, Protocol.TCP, "");
    }

    public Target {
        if (id == null || !id.matches("[A-Za-z0-9_-]{1,40}")) throw new IllegalArgumentException("Invalid target ID");
        if (host == null || host.isBlank() || host.matches(".*[\\s,;].*")) throw new IllegalArgumentException("Invalid host");
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Invalid port");
        Objects.requireNonNull(protocol, "protocol");
        Objects.requireNonNull(path, "path");
        if (protocol == Protocol.TCP) {
            if (!path.isEmpty()) throw new IllegalArgumentException("TCP target must not have a path");
        } else {
            if (!path.startsWith("/") || path.contains("?") || path.contains("#"))
                throw new IllegalArgumentException("Expected an absolute HTTP path without query or fragment");
            webUri(host, port, protocol, path);
        }
    }

    public URI uri() {
        if (protocol == Protocol.TCP) throw new IllegalStateException("TCP has no HTTP URI");
        return webUri(host, port, protocol, path);
    }

    private static URI webUri(String host, int port, Protocol protocol, String path) {
        try {
            var uri = new URI(protocol.name().toLowerCase(java.util.Locale.ROOT), null, host, port, path, null, null);
            if (uri.getHost() == null) throw new IllegalArgumentException("Invalid HTTP host");
            return uri;
        } catch (URISyntaxException e) { throw new IllegalArgumentException("Invalid HTTP endpoint", e); }
    }
}
