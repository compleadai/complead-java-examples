package ai.complead.examples.bank;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What the bank answers when a complead call fails: complead's own error for a 400, "complead_unavailable" for
 * anything else. The body of a failure can be a gateway's HTML page, so it is never assumed to be JSON.
 */
public record ApiFailure(String error, String message) {

    private static final Logger log = LoggerFactory.getLogger(ApiFailure.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static ApiFailure of(int code, String responseBody) {
        if (code != 400) {
            log.warn("complead answered {} (0 = no answer): {}", code, responseBody);
            return new ApiFailure("complead_unavailable", null);
        }
        JsonNode body;
        try {
            body = MAPPER.readTree(responseBody);
        } catch (Exception e) {
            return new ApiFailure("rejected", null);
        }
        if (body == null || !body.isObject() || body.path("errorCode").asText().isEmpty()) {
            return new ApiFailure("rejected", null);
        }
        return new ApiFailure(body.path("errorCode").asText(), body.path("errorMessage").asText(null));
    }

    // The SDK throws UncheckedIOException (no answer) or IllegalStateException (rejected answer) when its token request fails.
    public static ApiFailure ofTokenRequest(RuntimeException cause) {
        log.warn("complead token request failed", cause);
        return new ApiFailure("complead_unavailable", null);
    }
}
