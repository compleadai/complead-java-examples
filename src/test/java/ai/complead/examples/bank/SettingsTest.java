package ai.complead.examples.bank;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SettingsTest {

    private static Map<String, String> complete() {
        Map<String, String> env = new HashMap<>();
        env.put("COMPLEAD_CLIENT_ID", "id");
        env.put("COMPLEAD_CLIENT_SECRET", "secret");
        env.put("COMPLEAD_RULE_SET_KEY", "rules");
        env.put("COMPLEAD_TRANSACTION_SOURCE", "1");
        env.put("COMPLEAD_TRANSACTION_CHANNEL", "2");
        return env;
    }

    @Test
    void Optional_variables_have_their_defaults() {
        Settings settings = Settings.from(complete());

        assertEquals("https://api.complead.ai", settings.apiBaseUrl());
        assertEquals("https://signals.complead.ai", settings.signalsBaseUrl());
        assertEquals("http://localhost:5173", settings.allowedOrigin());
    }

    @Test
    void A_missing_variable_is_named_in_the_startup_error() {
        Map<String, String> env = complete();
        env.remove("COMPLEAD_RULE_SET_KEY");

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> Settings.from(env));

        assertEquals("Missing environment variable COMPLEAD_RULE_SET_KEY", error.getMessage());
    }

    @Test
    void A_trailing_slash_of_a_base_url_is_dropped() {
        Map<String, String> env = complete();
        env.put("COMPLEAD_API_BASE_URL", "https://api.example.com/");

        assertEquals("https://api.example.com", Settings.from(env).apiBaseUrl());
    }
}
