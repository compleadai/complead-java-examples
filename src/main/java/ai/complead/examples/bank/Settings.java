package ai.complead.examples.bank;

import java.util.Map;

public record Settings(
        String clientId,
        String clientSecret,
        String ruleSetKey,
        int transactionSource,
        int transactionChannel,
        String apiBaseUrl,
        String signalsBaseUrl,
        String allowedOrigin) {

    public static Settings from(Map<String, String> env) {
        return new Settings(
                required(env, "COMPLEAD_CLIENT_ID"),
                required(env, "COMPLEAD_CLIENT_SECRET"),
                required(env, "COMPLEAD_RULE_SET_KEY"),
                Integer.parseInt(required(env, "COMPLEAD_TRANSACTION_SOURCE")),
                Integer.parseInt(required(env, "COMPLEAD_TRANSACTION_CHANNEL")),
                withoutTrailingSlash(env.getOrDefault("COMPLEAD_API_BASE_URL", "https://api.complead.ai")),
                withoutTrailingSlash(env.getOrDefault("COMPLEAD_SIGNALS_BASE_URL", "https://signals.complead.ai")),
                env.getOrDefault("BANK_ALLOWED_ORIGIN", "http://localhost:5173"));
    }

    private static String required(Map<String, String> env, String name) {
        String value = env.get(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing environment variable " + name);
        }
        return value;
    }

    private static String withoutTrailingSlash(String url) {
        return url.replaceAll("/+$", "");
    }
}
