package ai.complead.examples.bank;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ai.complead.customerriskassessment.ApiException;
import ai.complead.customerriskassessment.api.CustomerApi;
import ai.complead.customerriskassessment.model.ApiResponseOfCustomerResponse;
import ai.complead.customerriskassessment.model.CustomerRequest;
import ai.complead.customerriskassessment.model.CustomerResponse;
import ai.complead.customerriskassessment.model.CustomerRiskLevelEnum;
import ai.complead.examples.bank.Onboarding.NewCustomer;
import ai.complead.examples.bank.Onboarding.OnboardingResult;
import ai.complead.namescreening.api.ScanApi;
import ai.complead.namescreening.model.ApiInnerSearchResultDTO;
import ai.complead.namescreening.model.ApiResponseOfApiInnerSearchResultDTO;
import java.net.http.HttpTimeoutException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class OnboardingTest {

    private final ScanApi scanApi = mock(ScanApi.class);
    private final CustomerApi customerApi = mock(CustomerApi.class);
    private final SignalsEvents signals = mock(SignalsEvents.class);
    private final BankStore store = new BankStore();
    private final Onboarding onboarding = new Onboarding(scanApi, customerApi, store, signals);
    private final NewCustomer input = new NewCustomer("Ada Lovelace", "ada", "pw", "1990-05-17", "GB");
    private final UUID guid = UUID.randomUUID();

    private void scanReturns(int profiles) throws Exception {
        when(scanApi.scanName(any(ScanApi.APIScanNameRequest.class)))
                .thenReturn(new ApiResponseOfApiInnerSearchResultDTO()
                        .result(new ApiInnerSearchResultDTO().totalProfileCount(profiles).referenceNumber("scan-1")));
    }

    private ApiResponseOfCustomerResponse registered() {
        return new ApiResponseOfCustomerResponse()
                .result(new CustomerResponse().customerGuid(guid).riskLevelId(CustomerRiskLevelEnum.Low));
    }

    @Test
    void A_screening_match_registers_the_customer_in_review() throws Exception {
        scanReturns(2);
        when(customerApi.create(any(CustomerRequest.class))).thenReturn(registered());

        OnboardingResult result = onboarding.register(input, "sess-1", new MockHttpServletRequest());

        assertEquals("in_review", result.customer().status());
        assertEquals("scan-1", result.customer().screeningReference());
        assertEquals(guid, result.customer().customerGuid());
        assertEquals(2, result.customer().riskLevelId());
        assertNotNull(store.findByUsername("ada"));
        verify(signals).send(any(), any(), any(), any());
    }

    @Test
    void Without_a_screening_match_the_customer_is_active() throws Exception {
        scanReturns(0);
        when(customerApi.create(any(CustomerRequest.class))).thenReturn(registered());

        OnboardingResult result = onboarding.register(input, "sess-1", new MockHttpServletRequest());

        assertEquals("active", result.customer().status());
        assertNull(result.failure());
    }

    @Test
    void A_timeout_after_the_customer_was_stored_reads_it_instead_of_creating_it_again() throws Exception {
        scanReturns(0);
        when(customerApi.create(any(CustomerRequest.class))).thenThrow(new ApiException(new HttpTimeoutException("t")));
        when(customerApi.get(any(String.class))).thenReturn(registered());

        OnboardingResult result = onboarding.register(input, "sess-1", new MockHttpServletRequest());

        verify(customerApi, times(1)).create(any(CustomerRequest.class));
        assertEquals(guid, result.customer().customerGuid());
    }

    @Test
    void A_taken_username_is_refused_before_complead_is_called() throws Exception {
        scanReturns(0);
        when(customerApi.create(any(CustomerRequest.class))).thenReturn(registered());
        onboarding.register(input, "sess-1", new MockHttpServletRequest());

        OnboardingResult second = onboarding.register(input, "sess-1", new MockHttpServletRequest());

        assertEquals("username_taken", second.failure().error());
        verify(scanApi, times(1)).scanName(any(ScanApi.APIScanNameRequest.class));
    }
}
