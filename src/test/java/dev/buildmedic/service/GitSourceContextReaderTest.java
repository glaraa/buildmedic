package dev.buildmedic.service;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import dev.buildmedic.safety.ProcessRunner;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GitSourceContextReaderTest {
    @TempDir Path temp;

    @Test
    void readsOnlyJavaFilesReferencedByFailureAndNearbySiblingSources() throws Exception {
        Path repository = temp.resolve("repo");
        Path packageDirectory = repository.resolve("module/src/test/java/sample");
        Path productionDirectory = repository.resolve("module/src/main/java/sample");
        Files.createDirectories(packageDirectory);
        Files.createDirectories(productionDirectory);
        Files.writeString(packageDirectory.resolve("CalculatorTest.java"), "class CalculatorTest {}\n");
        Files.writeString(packageDirectory.resolve("Unrelated.java"), "class Unrelated {}\n");
        Files.writeString(productionDirectory.resolve("Calculator.java"), "class Calculator {}\n");
        run(repository, "git", "init");
        run(repository, "git", "config", "user.name", "BuildMedic Test");
        run(repository, "git", "config", "user.email", "buildmedic@example.invalid");
        run(repository, "git", "add", ".");
        run(repository, "git", "commit", "-m", "source fixture");
        String commit = run(repository, "git", "rev-parse", "HEAD").strip();

        String context = new GitSourceContextReader(new ProcessRunner(Duration.ofMinutes(1), 100_000))
                .read(repository, commit, Path.of("module"), "at sample.CalculatorTest.add(CalculatorTest.java:9)");

        assertTrue(context.contains("CalculatorTest.java"));
        assertTrue(context.contains("module/src/main/java/sample/Calculator.java"));
        assertTrue(context.contains("class Calculator {}"));
        assertFalse(context.contains("Unrelated.java"));
    }

    private static String run(Path directory, String... command) throws Exception {
        ProcessRunner.Result result = new ProcessRunner(Duration.ofMinutes(1), 100_000).run(directory, command);
        if (result.exitCode() != 0) throw new IllegalStateException("Test command failed: " + command[0]);
        return result.stdout();
    }
}
