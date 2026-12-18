package ai.complead.examples.bank;

import ai.complead.customerriskassessment.api.CustomerApi;
import ai.complead.customerriskassessment.model.CustomerRequest;
import ai.complead.customerriskassessment.model.CustomerResponse;
import ai.complead.customerriskassessment.model.CustomerTypeEnum;
import ai.complead.examples.bank.BankStore.Customer;
import ai.complead.namescreening.api.ScanApi;
import ai.complead.namescreening.model.ApiInnerSearchResultDTO;
import ai.complead.namescreening.model.NameSearchTypeEnum;
import jakarta.servlet.http.HttpServletRequest;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.springframework.stereotype.Component;

@Component
public class Onboarding {

    public record NewCustomer(String fullName, String username, String password, String birthDate, String nationality) {
    }

    public record OnboardingResult(Customer customer, ApiFailure failure) {
    }

    private final ScanApi scanApi;
    private final CustomerApi customerApi;
    private final BankStore store;
    private final SignalsEvents signals;

    public Onboarding(ScanApi scanApi, CustomerApi customerApi, BankStore store, SignalsEvents signals) {
        this.scanApi = scanApi;
        this.customerApi = customerApi;
        this.store = store;
        this.signals = signals;
    }

    public OnboardingResult register(NewCustomer input, String sessionId, HttpServletRequest request) {
        if (store.usernameTaken(input.username())) {
            return new OnboardingResult(null, new ApiFailure("username_taken", null));
        }
        String customerNumber = store.newCustomerNumber();
        LocalDate birthDate = input.birthDate() == null ? null : LocalDate.parse(input.birthDate());

        // 1. Screen the name. Screening is never repeated automatically: it spends credits.
        ApiInnerSearchResultDTO scan;
        try {
            scan = scanApi.scanName(new ScanApi.APIScanNameRequest.Builder()
                    .name(input.fullName())
                    .searchType(NameSearchTypeEnum.Individual)
                    .outReferenceNumber(customerNumber)
                    .birthYear(birthDate == null ? null : String.valueOf(birthDate.getYear()))
                    .build()).getResult();
        } catch (ai.complead.namescreening.ApiException e) {
            return new OnboardingResult(null, ApiFailure.of(e.getCode(), e.getResponseBody()));
        } catch (UncheckedIOException | IllegalStateException e) {
            return new OnboardingResult(null, ApiFailure.ofTokenRequest(e));
        }

        // 2. Register the customer in complead; its customerGuid is what Signals events need.
        CustomerRequest customerRequest = new CustomerRequest()
                .customerNumber(customerNumber)
                .customerName(input.fullName())
                .customerTypeId(CustomerTypeEnum.Individual)
                .nationalityIsoCode(input.nationality())
                .customerBirthDate(birthDate == null ? null : birthDate.atStartOfDay().atOffset(ZoneOffset.UTC));
        CustomerResponse registered;
        try {
            registered = createCustomer(customerRequest);
        } catch (ai.complead.customerriskassessment.ApiException e) {
            return new OnboardingResult(null, ApiFailure.of(e.getCode(), e.getResponseBody()));
        } catch (UncheckedIOException | IllegalStateException e) {
            return new OnboardingResult(null, ApiFailure.ofTokenRequest(e));
        }

        boolean match = scan.getTotalProfileCount() != null && scan.getTotalProfileCount() > 0;
        Customer customer = new Customer(
                customerNumber,
                registered.getCustomerGuid(),
                input.fullName(),
                input.username(),
                store.hashPassword(input.password()),
                match ? "in_review" : "active",
                registered.getRiskLevelId().getValue(),
                scan.getReferenceNumber());
        store.addCustomer(customer);

        signals.send("account_created", sessionId, customer, request);
        return new OnboardingResult(customer, null);
    }

    // A timeout does not tell whether complead stored the customer: read it first, create again only on 404.
    private CustomerResponse createCustomer(CustomerRequest customerRequest)
            throws ai.complead.customerriskassessment.ApiException {
        try {
            return customerApi.create(customerRequest).getResult();
        } catch (ai.complead.customerriskassessment.ApiException e) {
            if (e.getCode() != 0) {
                throw e;
            }
        }
        try {
            return customerApi.get(customerRequest.getCustomerNumber()).getResult();
        } catch (ai.complead.customerriskassessment.ApiException e) {
            if (e.getCode() != 404) {
                throw e;
            }
        }
        return customerApi.create(customerRequest).getResult();
    }
}
