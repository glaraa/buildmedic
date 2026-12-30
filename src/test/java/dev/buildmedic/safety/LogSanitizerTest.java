package dev.buildmedic.safety;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class LogSanitizerTest {
    private final LogSanitizer sanitizer = new LogSanitizer();

    @Test
    void redactsCredentialAssignmentsAndKnownTokenFormats() {
        String secret = "my-test-password-value";
        String log = "password=" + secret + "\nAuthorization: Bearer ghp_123456789012345678901234567890123456";

        String clean = sanitizer.sanitize(log);

        assertFalse(clean.contains(secret));
        assertFalse(clean.contains("ghp_123456789012345678901234567890123456"));
        assertTrue(clean.contains("[REDACTED]"));
    }

    @Test
    void scrubsMatchedSecretWhenModelRepeatsIt() {
        String secret = "prod-password-value";
        String output = sanitizer.scrubKnownValues("The password is " + secret, "password=" + secret);

        assertFalse(output.contains(secret));
        assertTrue(output.contains("[REDACTED]"));
    }

    @Test
    void redactsQuotedValuesContainingSpaces() {
        String original = "password=\"two words are still secret\"";
        String clean = sanitizer.sanitize(original);

        assertFalse(clean.contains("two words"));
        assertTrue(clean.contains("[REDACTED]"));
        assertFalse(sanitizer.scrubKnownValues("two words are still secret", original)
                .contains("two words"));
    }
}
