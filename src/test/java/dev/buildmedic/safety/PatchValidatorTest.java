package dev.buildmedic.safety;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class PatchValidatorTest {
    private final PatchValidator validator = new PatchValidator();
    private static final String VALID_PATCH = """
            diff --git a/examples/ci-fixture/src/test/java/dev/CalculatorTest.java b/examples/ci-fixture/src/test/java/dev/CalculatorTest.java
            --- a/examples/ci-fixture/src/test/java/dev/CalculatorTest.java
            +++ b/examples/ci-fixture/src/test/java/dev/CalculatorTest.java
            @@ -1 +1 @@
            -assertEquals(5, calculator.add(2, 2));
            +assertEquals(4, calculator.add(2, 2));
            """;

    @Test
    void acceptsPatchWithinRequestedScope() {
        assertTrue(validator.validate(VALID_PATCH, Path.of("examples/ci-fixture")).accepted());
    }

    @Test
    void rejectsPatchOutsideScopeAndWorkflowChanges() {
        String outside = VALID_PATCH.replace("examples/ci-fixture/", "src/main/");
        String workflow = VALID_PATCH.replace("examples/ci-fixture/src/test/java/dev/CalculatorTest.java",
                ".github/workflows/ci.yml");

        assertFalse(validator.validate(outside, Path.of("examples/ci-fixture")).accepted());
        assertFalse(validator.validate(workflow, Path.of(".")).accepted());
    }

    @Test
    void rejectsPathTraversal() {
        String traversal = VALID_PATCH.replace("examples/ci-fixture/src/test/java/dev/CalculatorTest.java",
                "examples/ci-fixture/../../../../.git/config");

        assertFalse(validator.validate(traversal, Path.of("examples/ci-fixture")).accepted());
    }

    @Test
    void rejectsBuildAndScriptFilesEvenInsideScope() {
        String pom = VALID_PATCH.replace("examples/ci-fixture/src/test/java/dev/CalculatorTest.java",
                "examples/ci-fixture/pom.xml");
        String script = VALID_PATCH.replace("examples/ci-fixture/src/test/java/dev/CalculatorTest.java",
                "examples/ci-fixture/mvnw.cmd");

        assertFalse(validator.validate(pom, Path.of("examples/ci-fixture")).accepted());
        assertFalse(validator.validate(script, Path.of("examples/ci-fixture")).accepted());
    }

    @Test
    void rejectsNoOpAndWhitespaceOnlyDiffs() {
        String noOp = VALID_PATCH.replace(
                "-assertEquals(5, calculator.add(2, 2));\n+assertEquals(4, calculator.add(2, 2));",
                "-assertEquals(5, calculator.add(2, 2));\n+assertEquals(5, calculator.add(2, 2));");
        String whitespaceOnly = VALID_PATCH.replace(
                "-assertEquals(5, calculator.add(2, 2));\n+assertEquals(4, calculator.add(2, 2));",
                "-assertEquals(4, calculator.add(2, 2));\n+  assertEquals(4, calculator.add(2, 2));");

        assertFalse(validator.validate(noOp, Path.of("examples/ci-fixture")).accepted());
        assertFalse(validator.validate(whitespaceOnly, Path.of("examples/ci-fixture")).accepted());
    }

    @Test
    void rejectsCommentOnlyDiffs() {
        String commentOnly = VALID_PATCH.replace(
                "-assertEquals(5, calculator.add(2, 2));\n+assertEquals(4, calculator.add(2, 2));",
                "-// The expected result is 5.\n+// The expected result is 4.");

        assertFalse(validator.validate(commentOnly, Path.of("examples/ci-fixture")).accepted());
        assertEquals(PatchValidator.COMMENT_ONLY_CHANGE,
                validator.validate(commentOnly, Path.of("examples/ci-fixture")).reason());
    }
}
