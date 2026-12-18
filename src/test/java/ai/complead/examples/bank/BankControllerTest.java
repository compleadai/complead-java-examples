package ai.complead.examples.bank;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ai.complead.examples.bank.BankStore.Customer;
import ai.complead.examples.bank.Onboarding.OnboardingResult;
import ai.complead.examples.bank.Transfers.NewTransfer;
import ai.complead.examples.bank.Transfers.TransferResult;
import ai.complead.signals.ApiException;
import ai.complead.signals.api.SignalsApi;
import ai.complead.signals.model.ServerEventRequest;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class BankControllerTest {

    private final SignalsApi signalsApi = mock(SignalsApi.class);
    private final Transfers transfers = mock(Transfers.class);
    private final BankStore store = new BankStore();
    private final SignalsEvents signals = new SignalsEvents(signalsApi, Duration.ofMillis(300));
    private final Onboarding onboarding = mock(Onboarding.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new BankController(onboarding, transfers, store, signals)).build();
    private final UUID guid = UUID.randomUUID();
    private String token;

    @BeforeEach
    void setUp() {
        store.addCustomer(new Customer("CUST-000001", guid, "Ada Lovelace", "ada", store.hashPassword("pw"), "active", 2, "ref"));
    }

    private org.springframework.test.web.servlet.ResultActions login(String body, String sessionId, String ip) throws Exception {
        var request = post("/login").contentType(MediaType.APPLICATION_JSON).content(body).with(r -> {
            r.setRemoteAddr(ip);
            return r;
        });
        if (sessionId != null) {
            request.header("X-Session-Id", sessionId);
        }
        return mvc.perform(request);
    }

    private ServerEventRequest sentEvent() throws Exception {
        ArgumentCaptor<ServerEventRequest> sent = ArgumentCaptor.forClass(ServerEventRequest.class);
        verify(signalsApi).sendServerEvent(sent.capture());
        return sent.getValue();
    }

    @Test
    void A_successful_login_sends_login_success_with_the_customer_and_the_plain_ip() throws Exception {
        login("{\"username\":\"ada\",\"password\":\"pw\"}", "sess-1", "::ffff:203.0.113.7")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerNumber").value("CUST-000001"));

        ServerEventRequest event = sentEvent();
        assertEquals("login_success", event.getType());
        assertEquals("sess-1", event.getSessionId());
        assertEquals(guid, event.getCustomerGuid());
        assertEquals("CUST-000001", event.getCustomerNumber());
        assertEquals("203.0.113.7", event.getEndUserIp());
    }

    @Test
    void A_request_without_session_id_sends_no_signals_event_and_still_succeeds() throws Exception {
        login("{\"username\":\"ada\",\"password\":\"pw\"}", null, "203.0.113.7").andExpect(status().isOk());
        verify(signalsApi, never()).sendServerEvent(any(ServerEventRequest.class));

        String token = store.openSession("CUST-000001");
        when(transfers.send(any(), any(), any())).thenReturn(new TransferResult("TRF-1", "approved", "Low", 1.0, null));
        mvc.perform(post("/transfers")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toIban\":\"TR1\",\"toName\":\"Grace\",\"amount\":10,\"currency\":\"TRY\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("approved"));
        verify(signalsApi, never()).sendServerEvent(any(ServerEventRequest.class));
    }

    @Test
    void A_failing_signals_call_does_not_fail_the_login() throws Exception {
        doThrow(new ApiException(new HttpTimeoutException("signals down"))).when(signalsApi).sendServerEvent(any(ServerEventRequest.class));

        login("{\"username\":\"ada\",\"password\":\"pw\"}", "sess-1", "203.0.113.7").andExpect(status().isOk());
    }

    @Test
    void A_signals_call_that_never_completes_is_given_up_and_the_login_still_succeeds() throws Exception {
        CountDownLatch never = new CountDownLatch(1);
        CountDownLatch aborted = new CountDownLatch(1);
        doAnswer(invocation -> {
            try {
                never.await();
            } catch (InterruptedException e) {
                aborted.countDown();
            }
            return null;
        }).when(signalsApi).sendServerEvent(any(ServerEventRequest.class));

        long start = System.nanoTime();
        login("{\"username\":\"ada\",\"password\":\"pw\"}", "sess-1", "203.0.113.7").andExpect(status().isOk());

        assertTrue(Duration.ofNanos(System.nanoTime() - start).toSeconds() < 5);
        assertTrue(aborted.await(2, TimeUnit.SECONDS));
    }

    @Test
    void An_unknown_username_sends_login_failed_without_customer_guid() throws Exception {
        login("{\"username\":\"nobody\",\"password\":\"pw\"}", "sess-1", "::ffff:198.51.100.9")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("invalid_credentials"));

        ServerEventRequest event = sentEvent();
        assertEquals("login_failed", event.getType());
        assertNull(event.getCustomerGuid());
        assertNull(event.getCustomerNumber());
        assertEquals("198.51.100.9", event.getEndUserIp());
    }

    @Test
    void A_wrong_password_of_a_known_user_sends_login_failed_with_the_customer() throws Exception {
        login("{\"username\":\"ada\",\"password\":\"wrong\"}", "sess-1", "203.0.113.7").andExpect(status().isUnauthorized());

        ServerEventRequest event = sentEvent();
        assertEquals("login_failed", event.getType());
        assertEquals(guid, event.getCustomerGuid());
    }

    @Test
    void Logout_sends_only_the_customer_number_and_closes_the_session() throws Exception {
        token = store.openSession("CUST-000001");

        mvc.perform(post("/logout").header("Authorization", "Bearer " + token).header("X-Session-Id", "sess-1"))
                .andExpect(status().isNoContent());

        ServerEventRequest event = sentEvent();
        assertEquals("logout", event.getType());
        assertEquals("CUST-000001", event.getCustomerNumber());
        assertNull(event.getCustomerGuid());
        assertNull(store.customerOfToken(token));
    }

    @Test
    void A_transfer_without_a_token_is_refused() throws Exception {
        mvc.perform(post("/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toIban\":\"TR1\",\"toName\":\"Grace\",\"amount\":10,\"currency\":\"TRY\"}"))
                .andExpect(status().isUnauthorized());
        verify(transfers, never()).send(any(), any(NewTransfer.class), any());
    }

    private org.springframework.test.web.servlet.ResultActions transfer() throws Exception {
        return mvc.perform(post("/transfers")
                .header("Authorization", "Bearer " + store.openSession("CUST-000001"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"toIban\":\"TR1\",\"toName\":\"Grace\",\"amount\":10,\"currency\":\"TRY\"}"));
    }

    @Test
    void A_rejected_transfer_answers_422_with_the_complead_error_code() throws Exception {
        when(transfers.send(any(), any(), any()))
                .thenReturn(new TransferResult("TRF-1", null, null, null, new ApiFailure("TXN1001", "Rule set not found")));

        transfer().andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error").value("TXN1001"))
                .andExpect(jsonPath("$.message").value("Rule set not found"));
    }

    @Test
    void A_transfer_while_complead_is_unavailable_answers_503() throws Exception {
        when(transfers.send(any(), any(), any()))
                .thenReturn(new TransferResult("TRF-1", null, null, null, new ApiFailure("complead_unavailable", null)));

        transfer().andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.error").value("complead_unavailable"));
    }

    @Test
    void A_taken_username_answers_409() throws Exception {
        when(onboarding.register(any(), any(), any())).thenReturn(new OnboardingResult(null, new ApiFailure("username_taken", null)));

        mvc.perform(post("/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Ada\",\"username\":\"ada\",\"password\":\"pw\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("username_taken"));
    }
}
