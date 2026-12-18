package ai.complead.examples.bank;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ai.complead.examples.bank.BankStore.Customer;
import ai.complead.examples.bank.Transfers.NewTransfer;
import ai.complead.examples.bank.Transfers.TransferResult;
import ai.complead.transactionfraudmonitoring.ApiException;
import ai.complead.transactionfraudmonitoring.api.TransactionApi;
import ai.complead.transactionfraudmonitoring.model.TMApiResponseOfTransactionDetailApiModel;
import ai.complead.transactionfraudmonitoring.model.TMApiResponseOfTransactionExecutionResultModel;
import ai.complead.transactionfraudmonitoring.model.TMCurrencyCodeEnum;
import ai.complead.transactionfraudmonitoring.model.TMExecuteTransactionApiModel;
import ai.complead.transactionfraudmonitoring.model.TMTransactionDetailApiModel;
import ai.complead.transactionfraudmonitoring.model.TMTransactionDirectionEnum;
import ai.complead.transactionfraudmonitoring.model.TMTransactionExecutionResultModel;
import java.net.http.HttpTimeoutException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

class TransfersTest {

    private final TransactionApi transactionApi = mock(TransactionApi.class);
    private final Settings settings =
            new Settings("id", "secret", "rules", 7, 9, "https://api.example.test", "https://signals.example.test", "http://localhost");
    private final Transfers transfers = new Transfers(transactionApi, new BankStore(), settings);
    private final Customer customer =
            new Customer("CUST-000001", UUID.randomUUID(), "Ada Lovelace", "ada", "hash", "active", 2, "ref");
    private final NewTransfer transfer = new NewTransfer("TR000000000000000000000001", "Grace Hopper", 125.5, "TRY");


    private static TMApiResponseOfTransactionExecutionResultModel created(String decision) {
        return new TMApiResponseOfTransactionExecutionResultModel().result(new TMTransactionExecutionResultModel()
                .decision(decision)
                .triggeredAlarm("Low")
                .totalScore(12.0));
    }

    private static ApiException timeout() {
        return new ApiException(new HttpTimeoutException("request timed out"));
    }

    @Test
    void Approve_decision_marks_the_transfer_approved() throws Exception {
        when(transactionApi.create(any(TMExecuteTransactionApiModel.class))).thenReturn(created("Approve"));

        TransferResult result = transfers.send(customer, transfer, "sess-1");

        assertEquals("approved", result.status());
        assertEquals("Low", result.triggeredAlarm());
        assertEquals(12.0, result.totalScore());
        assertNull(result.failure());
    }

    @ParameterizedTest
    @CsvSource({"Approve,approved", "Review,in_review", "Hold,held", "Block,blocked", "Something,in_review"})
    void Each_decision_maps_to_a_transfer_status(String decision, String status) throws Exception {
        when(transactionApi.create(any(TMExecuteTransactionApiModel.class))).thenReturn(created(decision));

        assertEquals(status, transfers.send(customer, transfer, "sess-1").status());
    }

    @Test
    void The_transaction_carries_the_transfer_the_customer_and_the_settings() throws Exception {
        when(transactionApi.create(any(TMExecuteTransactionApiModel.class))).thenReturn(created("Approve"));

        TransferResult result = transfers.send(customer, transfer, "sess-1");

        ArgumentCaptor<TMExecuteTransactionApiModel> sent = ArgumentCaptor.forClass(TMExecuteTransactionApiModel.class);
        verify(transactionApi).create(sent.capture());
        TMExecuteTransactionApiModel transaction = sent.getValue();
        assertEquals(result.transferId(), transaction.getTransactionID());
        assertEquals(TMTransactionDirectionEnum.Outbound, transaction.getDirection());
        assertEquals(TMCurrencyCodeEnum.TRY, transaction.getAmountCurrencyCode());
        assertEquals("CUST-000001", transaction.getOriginatorNumber());
        assertEquals(customer.customerGuid(), transaction.getOriginatorCustomerGuid());
        assertEquals("TR000000000000000000000001", transaction.getBeneficiaryIBAN());
        assertEquals("rules", transaction.getTriggeredRuleSetKey());
        assertEquals(7, transaction.getSource());
        assertEquals(9, transaction.getChannel());
        assertEquals("sess-1", transaction.getSessionId());
    }

    @Test
    void A_timeout_after_the_transaction_was_stored_does_not_send_it_again() throws Exception {
        when(transactionApi.create(any(TMExecuteTransactionApiModel.class))).thenThrow(timeout());
        when(transactionApi.get(any(String.class), any())).thenReturn(new TMApiResponseOfTransactionDetailApiModel()
                .result(new TMTransactionDetailApiModel().firstDecision("Hold").lastDecision("Approve").triggeredAlarm("High").totalScore(80.0)));

        TransferResult result = transfers.send(customer, transfer, "sess-1");

        verify(transactionApi, times(1)).create(any(TMExecuteTransactionApiModel.class));
        verify(transactionApi).get(eq(result.transferId()), any());
        assertEquals("held", result.status());
        assertEquals("High", result.triggeredAlarm());
        assertEquals(80.0, result.totalScore());
    }

    @Test
    void A_timeout_before_the_transaction_was_stored_sends_it_once_more() throws Exception {
        when(transactionApi.create(any(TMExecuteTransactionApiModel.class)))
                .thenThrow(timeout())
                .thenReturn(created("Approve"));
        when(transactionApi.get(any(String.class), any())).thenThrow(new ApiException(404, "not found"));

        TransferResult result = transfers.send(customer, transfer, "sess-1");

        verify(transactionApi, times(2)).create(any(TMExecuteTransactionApiModel.class));
        assertEquals("approved", result.status());
    }

    @Test
    void A_rejected_transaction_returns_complead_error_code() throws Exception {
        when(transactionApi.create(any(TMExecuteTransactionApiModel.class)))
                .thenThrow(new ApiException(400, "bad request", null, "{\"errorCode\":\"TXN1001\",\"errorMessage\":\"Rule set not found\"}"));

        TransferResult result = transfers.send(customer, transfer, "sess-1");

        assertEquals("TXN1001", result.failure().error());
        assertEquals("Rule set not found", result.failure().message());
        verify(transactionApi, times(1)).create(any(TMExecuteTransactionApiModel.class));
        verify(transactionApi, never()).get(any(String.class), any());
    }

    @Test
    void An_unknown_currency_is_refused_without_calling_complead() throws Exception {
        TransferResult result = transfers.send(customer, new NewTransfer("TR1", "Grace Hopper", 10, "ZZZ"), "sess-1");

        assertEquals("invalid_currency", result.failure().error());
        verify(transactionApi, never()).create(any(TMExecuteTransactionApiModel.class));
    }

    @Test
    void A_lowercase_currency_is_accepted() throws Exception {
        when(transactionApi.create(any(TMExecuteTransactionApiModel.class))).thenReturn(created("Approve"));

        TransferResult result = transfers.send(customer, new NewTransfer("TR1", "Grace Hopper", 10, "try"), "sess-1");

        assertEquals("approved", result.status());
    }

    @Test
    void Another_complead_error_is_reported_as_unavailable_and_not_retried() throws Exception {
        when(transactionApi.create(any(TMExecuteTransactionApiModel.class))).thenThrow(new ApiException(500, "boom"));

        TransferResult result = transfers.send(customer, transfer, "sess-1");

        assertEquals("complead_unavailable", result.failure().error());
        verify(transactionApi, times(1)).create(any(TMExecuteTransactionApiModel.class));
    }

    @Test
    void A_gateway_error_page_is_reported_as_unavailable() throws Exception {
        when(transactionApi.create(any(TMExecuteTransactionApiModel.class)))
                .thenThrow(new ApiException(502, "bad gateway", null, "<html><body>Bad Gateway</body></html>"));

        assertEquals("complead_unavailable", transfers.send(customer, transfer, "sess-1").failure().error());
    }

    @Test
    void A_rejection_without_a_json_object_body_is_reported_as_rejected() throws Exception {
        when(transactionApi.create(any(TMExecuteTransactionApiModel.class)))
                .thenThrow(new ApiException(400, "bad request", null, "<html>Bad Request</html>"));

        assertEquals("rejected", transfers.send(customer, transfer, "sess-1").failure().error());
    }

    @Test
    void A_failed_token_request_is_reported_as_unavailable() throws Exception {
        when(transactionApi.create(any(TMExecuteTransactionApiModel.class)))
                .thenThrow(new java.io.UncheckedIOException(new java.io.IOException("no route")));

        assertEquals("complead_unavailable", transfers.send(customer, transfer, "sess-1").failure().error());
        verify(transactionApi, never()).get(any(String.class), any());
    }
}
