package ai.complead.examples.bank;

import ai.complead.examples.bank.BankStore.Customer;
import ai.complead.examples.bank.Onboarding.NewCustomer;
import ai.complead.examples.bank.Onboarding.OnboardingResult;
import ai.complead.examples.bank.Transfers.NewTransfer;
import ai.complead.examples.bank.Transfers.TransferResult;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BankController {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ErrorBody(String error, String message) {
    }

    public record CustomerBody(String customerNumber, String status, String screeningReference, int riskLevelId) {
    }

    public record LoginRequest(String username, String password) {
    }

    public record LoginBody(String token, String customerNumber) {
    }

    public record TransferBody(String transferId, String status, String triggeredAlarm, Double totalScore) {
    }

    private final Onboarding onboarding;
    private final Transfers transfers;
    private final BankStore store;
    private final SignalsEvents signals;

    public BankController(Onboarding onboarding, Transfers transfers, BankStore store, SignalsEvents signals) {
        this.onboarding = onboarding;
        this.transfers = transfers;
        this.store = store;
        this.signals = signals;
    }

    @PostMapping("/customers")
    ResponseEntity<?> register(
            @RequestBody NewCustomer body,
            @RequestHeader(value = "X-Session-Id", required = false) String sessionId,
            HttpServletRequest request) {
        OnboardingResult result = onboarding.register(body, sessionId, request);
        if (result.failure() != null) {
            return failure(result.failure());
        }
        Customer customer = result.customer();
        return ResponseEntity.status(HttpStatus.CREATED).body(new CustomerBody(
                customer.customerNumber(), customer.status(), customer.screeningReference(), customer.riskLevelId()));
    }

    @PostMapping("/login")
    ResponseEntity<?> login(
            @RequestBody LoginRequest body,
            @RequestHeader(value = "X-Session-Id", required = false) String sessionId,
            HttpServletRequest request) {
        Customer customer = store.findByUsername(body.username());
        if (customer == null || !store.passwordMatches(body.password(), customer.passwordHash())) {
            signals.send("login_failed", sessionId, customer, request);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new ErrorBody("invalid_credentials", null));
        }
        String token = store.openSession(customer.customerNumber());
        signals.send("login_success", sessionId, customer, request);
        return ResponseEntity.ok(new LoginBody(token, customer.customerNumber()));
    }

    @PostMapping("/logout")
    ResponseEntity<?> logout(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "X-Session-Id", required = false) String sessionId,
            HttpServletRequest request) {
        Customer customer = customerOf(authorization);
        if (customer == null) {
            return unauthorized();
        }
        store.closeSession(authorization.substring("Bearer ".length()));
        signals.send("logout", sessionId, customer, request);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/transfers")
    ResponseEntity<?> transfer(
            @RequestBody NewTransfer body,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "X-Session-Id", required = false) String sessionId) {
        Customer customer = customerOf(authorization);
        if (customer == null) {
            return unauthorized();
        }
        TransferResult result = transfers.send(customer, body, sessionId);
        if (result.failure() != null) {
            return failure(result.failure());
        }
        return ResponseEntity.ok(
                new TransferBody(result.transferId(), result.status(), result.triggeredAlarm(), result.totalScore()));
    }

    private Customer customerOf(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return null;
        }
        return store.customerOfToken(authorization.substring("Bearer ".length()));
    }

    private static ResponseEntity<ErrorBody> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new ErrorBody("unauthorized", null));
    }

    private static ResponseEntity<ErrorBody> failure(ApiFailure failure) {
        HttpStatus status = switch (failure.error()) {
            case "username_taken" -> HttpStatus.CONFLICT;
            case "complead_unavailable" -> HttpStatus.SERVICE_UNAVAILABLE;
            default -> HttpStatus.UNPROCESSABLE_CONTENT;
        };
        return ResponseEntity.status(status).body(new ErrorBody(failure.error(), failure.message()));
    }
}
