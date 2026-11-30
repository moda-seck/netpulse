package netpulse;

/** Tiny JSON string encoder to keep this project dependency-free. */
final class Json {
    static String quote(String s) {
        var out = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                default -> { if (c < 32) out.append(String.format("\\u%04x", (int)c)); else out.append(c); }
            }
        }
        return out.append('"').toString();
    }
    static String result(Result r) {
        return "{\"id\":" + quote(r.id()) + ",\"timestamp\":" + quote(r.timestamp().toString()) + ",\"status\":" + quote(r.status().name()) + ",\"latencyMs\":" + r.latencyMs() + ",\"httpStatus\":" + r.httpStatus() + "}";
    }
}
