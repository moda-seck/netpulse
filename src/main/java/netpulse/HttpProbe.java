package netpulse;

import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.time.*;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLException;

/** GET probe: evaluates response headers and HTTP status, not the response body. */
public final class HttpProbe {
    private final HttpClient client;

    public HttpProbe(int timeoutMs) {
        client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(timeoutMs))
                .followRedirects(HttpClient.Redirect.NEVER)
                .proxy(HttpClient.Builder.NO_PROXY)
                .build();
    }

    public Result check(Target target, int timeoutMs) {
        long start = System.nanoTime();
        Result.Status status;
        Integer code = null;
        try {
            var request = HttpRequest.newBuilder(target.uri())
                    .timeout(Duration.ofMillis(timeoutMs)).GET().build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var body = response.body()) {
                code = response.statusCode();
                status = code >= 200 && code < 300 ? Result.Status.UP : Result.Status.HTTP_ERROR;
            }
        } catch (HttpTimeoutException e) { status = Result.Status.TIMEOUT; }
        catch (SSLException e) { status = Result.Status.TLS_ERROR; }
        catch (IOException e) {
            status = Result.Status.IO_ERROR;
            for (Throwable cause = e; cause != null; cause = cause.getCause()) {
                if (cause instanceof UnknownHostException || cause instanceof java.nio.channels.UnresolvedAddressException) {
                    status = Result.Status.DNS_ERROR; break;
                }
                if (cause instanceof SSLException) { status = Result.Status.TLS_ERROR; break; }
                if (cause instanceof ConnectException) status = Result.Status.REFUSED;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); status = Result.Status.IO_ERROR;
        }
        return new Result(target.id(), Instant.now(), status,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), code);
    }
}
