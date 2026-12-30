package dev.buildmedic.safety;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class ProcessRunnerTest {
    @Test
    void retainsTailOfLargeCommandOutput() throws Exception {
        ProcessRunner runner = new ProcessRunner(Duration.ofSeconds(10), 8);
        ProcessRunner.Result result;
        if (System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win")) {
            result = runner.run(Path.of("."), "cmd.exe", "/d", "/c", "echo first&echo last");
        } else {
            result = runner.run(Path.of("."), "sh", "-c", "printf 'first\\nlast\\n'");
        }

        assertTrue(result.truncated());
        assertTrue(result.stdout().contains("last"));
        assertFalse(result.stdout().contains("first"));
    }
}
