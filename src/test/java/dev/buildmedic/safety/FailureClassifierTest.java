package dev.buildmedic.safety;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import dev.buildmedic.model.FailureCategory;

class FailureClassifierTest {
    private final FailureClassifier classifier = new FailureClassifier();

    @Test
    void classifiesTestFailureAndKeepsRelevantEvidenceOnly() {
        var result = classifier.classify("""
                [INFO] Running sample
                [ERROR] Tests run: 1, Failures: 1, Errors: 0, Skipped: 0
                org.opentest4j.AssertionFailedError: expected: <4> but was: <5>
                [INFO] BUILD FAILURE
                """, 2000);

        assertEquals(FailureCategory.TEST, result.category());
        assertTrue(result.excerpt().contains("AssertionFailedError"));
        assertFalse(result.excerpt().isBlank());
    }
}
