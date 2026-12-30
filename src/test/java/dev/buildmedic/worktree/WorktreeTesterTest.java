package dev.buildmedic.worktree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import dev.buildmedic.safety.ProcessRunner;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorktreeTesterTest {
    @TempDir Path temp;

    @Test
    void appliesAndTestsPatchInTemporaryWorktreeWithoutChangingOriginalCheckout() throws Exception {
        Path repository = temp.resolve("repo");
        Path module = repository.resolve("module");
        Files.createDirectories(module.resolve("src"));
        Files.writeString(module.resolve("src/Value.java"), "value=5\n");
        if (System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win")) {
            Files.writeString(module.resolve("mvnw.cmd"), "@exit /b 0\r\n");
        } else {
            Files.writeString(module.resolve("mvnw"), "exit 0\n");
        }

        run(repository, "git", "init");
        run(repository, "git", "config", "user.name", "BuildMedic Test");
        run(repository, "git", "config", "user.email", "buildmedic@example.invalid");
        run(repository, "git", "add", ".");
        run(repository, "git", "commit", "-m", "broken fixture");
        String commit = run(repository, "git", "rev-parse", "HEAD").strip();

        String patch = """
                diff --git a/module/src/Value.java b/module/src/Value.java
                --- a/module/src/Value.java
                +++ b/module/src/Value.java
                @@ -1 +1 @@
                -value=5
                +value=4
                """;
        WorktreeTester tester = new WorktreeTester(new ProcessRunner(Duration.ofMinutes(1), 100_000));
        var result = tester.testPatch(repository, commit, Path.of("module"), patch, java.util.List.of("module/src/Value.java"));

        assertTrue(result.passed(), result.summary());
        assertEquals("value=5\n", Files.readString(module.resolve("src/Value.java")));
        String worktrees = run(repository, "git", "worktree", "list", "--porcelain");
        assertEquals(1, worktrees.lines().filter(line -> line.startsWith("worktree ")).count());
    }

    private static String run(Path directory, String... command) throws Exception {
        ProcessRunner.Result result = new ProcessRunner(Duration.ofMinutes(1), 100_000).run(directory, command);
        if (result.exitCode() != 0) throw new IllegalStateException("Test command failed: " + command[0]);
        return result.stdout();
    }
}
