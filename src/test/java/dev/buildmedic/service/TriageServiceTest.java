package dev.buildmedic.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.sun.net.httpserver.HttpServer;
import dev.buildmedic.llm.OllamaClient;
import dev.buildmedic.safety.FailureClassifier;
import dev.buildmedic.safety.LogSanitizer;
import dev.buildmedic.safety.PatchValidator;
import dev.buildmedic.safety.ProcessRunner;
import dev.buildmedic.worktree.WorktreeTester;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TriageServiceTest {
    @TempDir Path temp;

    @Test
    void buildsScopedProposalFromSanitizedLogsAndFailedCommitSource() throws Exception {
        Path repository = temp.resolve("repo");
        Path sourceFile = repository.resolve("module/src/test/java/sample/CalculatorTest.java");
        Files.createDirectories(sourceFile.getParent());
        Files.writeString(sourceFile, """
                package sample;
                class CalculatorTest {
                    void test() { assertEquals(5, calculator.add(2, 2)); }
                }
                """);
        run(repository, "git", "init");
        run(repository, "git", "config", "user.name", "BuildMedic Test");
        run(repository, "git", "config", "user.email", "buildmedic@example.invalid");
        run(repository, "git", "add", ".");
        run(repository, "git", "commit", "-m", "failed fixture");
        String commit = run(repository, "git", "rev-parse", "HEAD").strip();

        AtomicReference<String> requestBody = new AtomicReference<>("");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/chat", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String content = """
                    {"diagnosis":"Incorrect expected result","evidence":"expected 5 but was 4","confidence":"high","unifiedDiff":"diff --git a/module/src/test/java/sample/CalculatorTest.java b/module/src/test/java/sample/CalculatorTest.java\\n--- a/module/src/test/java/sample/CalculatorTest.java\\n+++ b/module/src/test/java/sample/CalculatorTest.java\\n@@ -3 +3 @@\\n-    void test() { assertEquals(5, calculator.add(2, 2)); }\\n+    void test() { assertEquals(4, calculator.add(2, 2)); }"}
                    """;
            byte[] body = ("{\"message\":{\"content\":" + new com.fasterxml.jackson.databind.ObjectMapper()
                    .writeValueAsString(content) + "}}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            ProcessRunner processes = new ProcessRunner(Duration.ofMinutes(1), 100_000);
            TriageService service = new TriageService(new LogSanitizer(), new FailureClassifier(),
                    new GitSourceContextReader(processes),
                    new OllamaClient(URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "test-model"),
                    new PatchValidator());
            var report = service.triage("Fixture CI", null, commit,
                    "[ERROR] Tests run: 1, Failures: 1\nat sample.CalculatorTest.test(CalculatorTest.java:3)\n",
                    repository, Path.of("module"), new WorktreeTester(processes), 4000, false);

            assertTrue(report.patchAccepted());
            assertFalse(report.patchTestPassed());
            assertTrue(report.proposedDiff().contains("CalculatorTest.java"));
            assertTrue(requestBody.get().contains("assertEquals(5"));
            assertTrue(report.testSummary().contains("--run-tests"));
        } finally {
            server.stop(0);
        }
    }

    private static String run(Path directory, String... command) throws Exception {
        ProcessRunner.Result result = new ProcessRunner(Duration.ofMinutes(1), 100_000).run(directory, command);
        if (result.exitCode() != 0) throw new IllegalStateException("Test command failed: " + command[0]);
        return result.stdout();
    }
}
