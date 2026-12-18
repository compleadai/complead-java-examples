package ai.complead.examples.bank;

import ai.complead.examples.bank.BankStore.Customer;
import ai.complead.signals.api.SignalsApi;
import ai.complead.signals.model.ServerEventRequest;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SignalsEvents implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(SignalsEvents.class);

    private final SignalsApi signalsApi;
    private final Duration maxWait;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public SignalsEvents(SignalsApi signalsApi, Duration signalsMaxWait) {
        this.signalsApi = signalsApi;
        this.maxWait = signalsMaxWait;
    }

    // Never throws: a Signals problem must not change the answer of a login or a transfer.
    public void send(String type, String sessionId, Customer customer, HttpServletRequest request) {
        if (sessionId == null || sessionId.isBlank()) {
            log.info("Signals event {} skipped: no X-Session-Id header", type);
            return;
        }
        ServerEventRequest event = new ServerEventRequest()
                .eventId(UUID.randomUUID())
                .sessionId(sessionId)
                .type(type)
                .ts(OffsetDateTime.now(ZoneOffset.UTC))
                .endUserIp(clientIp(request))
                .userAgent(request.getHeader("User-Agent"));
        if (customer != null) {
            event.customerNumber(customer.customerNumber());
            if (!type.equals("logout")) {
                event.customerGuid(customer.customerGuid());
            }
        }
        Future<?> call = executor.submit(() -> {
            try {
                signalsApi.sendServerEvent(event);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        try {
            // This wait is the bound of the whole call, token request included.
            call.get(maxWait.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            call.cancel(true);
            Thread.currentThread().interrupt();
            log.warn("Signals event {} interrupted", type);
        } catch (TimeoutException e) {
            // Interrupting aborts the HTTP request that is still running.
            call.cancel(true);
            log.warn("Signals event {} gave up after {} ms", type, maxWait.toMillis());
        } catch (Exception e) {
            log.warn("Signals event {} failed: {}", type, e.toString());
        }
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }

    // An IPv4 address can arrive as an IPv4-mapped IPv6 address (::ffff:1.2.3.4).
    private static String clientIp(HttpServletRequest request) {
        String address = request.getRemoteAddr();
        if (address.regionMatches(true, 0, "::ffff:", 0, 7) && address.indexOf('.') > 0) {
            return address.substring(7);
        }
        return address;
    }
}
