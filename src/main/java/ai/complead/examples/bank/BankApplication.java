package ai.complead.examples.bank;

import ai.complead.customerriskassessment.api.CustomerApi;
import ai.complead.namescreening.api.ScanApi;
import ai.complead.signals.api.SignalsApi;
import ai.complead.transactionfraudmonitoring.api.TransactionApi;
import java.time.Duration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@SpringBootApplication
public class BankApplication {

    public static void main(String[] args) {
        SpringApplication.run(BankApplication.class, args);
    }

    @Bean
    Settings settings() {
        return Settings.from(System.getenv());
    }

    // Each package has its own ApiClient. Set the base URI first, then the credentials, then create the API classes:
    // they copy the settings of the client when they are created.
    @Bean
    ScanApi scanApi(Settings settings) {
        ai.complead.namescreening.ApiClient client = new ai.complead.namescreening.ApiClient();
        client.updateBaseUri(settings.apiBaseUrl());
        client.setClientCredentials(settings.clientId(), settings.clientSecret(), tokenUrl(settings));
        return new ScanApi(client);
    }

    @Bean
    CustomerApi customerApi(Settings settings) {
        ai.complead.customerriskassessment.ApiClient client = new ai.complead.customerriskassessment.ApiClient();
        client.updateBaseUri(settings.apiBaseUrl());
        client.setClientCredentials(settings.clientId(), settings.clientSecret(), tokenUrl(settings));
        return new CustomerApi(client);
    }

    @Bean
    TransactionApi transactionApi(Settings settings) {
        ai.complead.transactionfraudmonitoring.ApiClient client = new ai.complead.transactionfraudmonitoring.ApiClient();
        client.updateBaseUri(settings.apiBaseUrl());
        client.setClientCredentials(settings.clientId(), settings.clientSecret(), tokenUrl(settings));
        return new TransactionApi(client);
    }

    // The Signals client would otherwise fetch its token from api.complead.ai whatever its base URI is.
    @Bean
    SignalsApi signalsApi(Settings settings) {
        ai.complead.signals.ApiClient client = new ai.complead.signals.ApiClient();
        client.updateBaseUri(settings.signalsBaseUrl());
        client.setConnectTimeout(Duration.ofSeconds(2));
        client.setClientCredentials(settings.clientId(), settings.clientSecret(), tokenUrl(settings));
        return new SignalsApi(client);
    }

    @Bean
    SignalsEvents signalsEvents(SignalsApi signalsApi) {
        return new SignalsEvents(signalsApi, Duration.ofSeconds(2));
    }

    @Bean
    WebMvcConfigurer cors(Settings settings) {
        return new WebMvcConfigurer() {
            @Override
            public void addCorsMappings(CorsRegistry registry) {
                registry.addMapping("/**")
                        .allowedOrigins(settings.allowedOrigin())
                        .allowedMethods("GET", "POST")
                        .allowedHeaders("Content-Type", "Authorization", "X-Session-Id");
            }
        };
    }

    private static String tokenUrl(Settings settings) {
        return settings.apiBaseUrl() + "/oauth/token";
    }
}
