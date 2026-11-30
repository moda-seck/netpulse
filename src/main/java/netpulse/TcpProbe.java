package netpulse;

import java.net.*;
import java.io.IOException;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

/** TCP connect check, not ICMP ping or an application health check. */
public final class TcpProbe {
    public Result check(Target target, int timeoutMs) {
        long start = System.nanoTime();
        Result.Status status;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(target.host(), target.port()), timeoutMs);
            status = Result.Status.UP;
        } catch (UnknownHostException e) { status = Result.Status.DNS_ERROR; }
        catch (SocketTimeoutException e) { status = Result.Status.TIMEOUT; }
        catch (ConnectException e) { status = Result.Status.REFUSED; }
        catch (IOException e) { status = Result.Status.IO_ERROR; }
        return new Result(target.id(), Instant.now(), status, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
    }
}
