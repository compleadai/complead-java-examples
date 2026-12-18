package ai.complead.examples.bank;

import ai.complead.examples.bank.BankStore.Customer;
import ai.complead.examples.bank.BankStore.Transfer;
import ai.complead.transactionfraudmonitoring.ApiException;
import ai.complead.transactionfraudmonitoring.api.TransactionApi;
import ai.complead.transactionfraudmonitoring.model.TMCurrencyCodeEnum;
import ai.complead.transactionfraudmonitoring.model.TMExecuteTransactionApiModel;
import ai.complead.transactionfraudmonitoring.model.TMTransactionDetailApiModel;
import ai.complead.transactionfraudmonitoring.model.TMTransactionDirectionEnum;
import ai.complead.transactionfraudmonitoring.model.TMTransactionExecutionResultModel;
import java.io.UncheckedIOException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class Transfers {

    public record NewTransfer(String toIban, String toName, double amount, String currency) {
    }

    public record TransferResult(
            String transferId, String status, String triggeredAlarm, Double totalScore, ApiFailure failure) {
    }

    private final TransactionApi transactionApi;
    private final BankStore store;
    private final Settings settings;

    public Transfers(TransactionApi transactionApi, BankStore store, Settings settings) {
        this.transactionApi = transactionApi;
        this.store = store;
        this.settings = settings;
    }

    public TransferResult send(Customer customer, NewTransfer input, String sessionId) {
        String transferId = "TRF-" + UUID.randomUUID();
        TMCurrencyCodeEnum currency = null;
        for (TMCurrencyCodeEnum candidate : TMCurrencyCodeEnum.values()) {
            if (candidate.name().equalsIgnoreCase(input.currency())) {
                currency = candidate;
            }
        }
        if (currency == null) {
            return new TransferResult(
                    null, null, null, null, new ApiFailure("invalid_currency", "Unknown currency " + input.currency()));
        }
        TMExecuteTransactionApiModel transaction = new TMExecuteTransactionApiModel()
                .transactionID(transferId)
                .transactionDate(OffsetDateTime.now(ZoneOffset.UTC))
                .amount(input.amount())
                .amountCurrencyCode(currency)
                .originatorAccountCurrencyCode(currency)
                .beneficiaryAccountCurrencyCode(currency)
                .originatorNumber(customer.customerNumber())
                .originatorCustomerGuid(customer.customerGuid())
                .originator(customer.fullName())
                .beneficiary(input.toName())
                .beneficiaryIBAN(input.toIban())
                .direction(TMTransactionDirectionEnum.Outbound)
                .source(settings.transactionSource())
                .channel(settings.transactionChannel())
                .triggeredRuleSetKey(settings.ruleSetKey())
                .sessionId(sessionId);

        TransferResult result;
        try {
            result = submit(transaction, transferId);
        } catch (ApiException e) {
            return new TransferResult(transferId, null, null, null, ApiFailure.of(e.getCode(), e.getResponseBody()));
        } catch (UncheckedIOException | IllegalStateException e) {
            return new TransferResult(transferId, null, null, null, ApiFailure.ofTokenRequest(e));
        }
        store.addTransfer(new Transfer(transferId, customer.customerNumber(), result.status()));
        return result;
    }

    // A timeout does not tell whether complead stored the transaction: read it first, send again only when it is not there.
    private TransferResult submit(TMExecuteTransactionApiModel transaction, String transferId) throws ApiException {
        try {
            TMTransactionExecutionResultModel created = transactionApi.create(transaction).getResult();
            return new TransferResult(
                    transferId, status(created.getDecision()), created.getTriggeredAlarm(), created.getTotalScore(), null);
        } catch (ApiException e) {
            if (e.getCode() != 0) {
                throw e;
            }
        }
        try {
            TMTransactionDetailApiModel stored = transactionApi.get(transferId, null).getResult();
            return new TransferResult(
                    transferId, status(stored.getFirstDecision()), stored.getTriggeredAlarm(), stored.getTotalScore(), null);
        } catch (ApiException e) {
            if (e.getCode() != 404 && !ApiFailure.of(e.getCode(), e.getResponseBody()).error().equals("TXN1009")) {
                throw e;
            }
        }
        TMTransactionExecutionResultModel created = transactionApi.create(transaction).getResult();
        return new TransferResult(
                transferId, status(created.getDecision()), created.getTriggeredAlarm(), created.getTotalScore(), null);
    }

    private static String status(String decision) {
        if (decision == null) {
            return "in_review";
        }
        return switch (decision) {
            case "Approve" -> "approved";
            case "Hold" -> "held";
            case "Block" -> "blocked";
            default -> "in_review";
        };
    }
}
