package dev.buildmedic.worktree;

import dev.buildmedic.safety.ProcessRunner;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

public final class WorktreeTester {
    public record TestResult(boolean passed, String summary) {}

    private final ProcessRunner processes;

    public WorktreeTester(ProcessRunner processes) {
        this.processes = processes;
    }

    public TestResult testPatch(Path repository, String commit, Path testScope, String patch,
            java.util.List<String> changedFiles) throws IOException, InterruptedException {
        Path normalizedScope = normalizeScope(testScope);
        Path worktree = Path.of(System.getProperty("java.io.tmpdir"), "buildmedic-" + UUID.randomUUID())
                .toAbsolutePath().normalize();
        boolean added = false;
        try {
            ensureCommit(repository, commit);
            ProcessRunner.Result add = processes.run(repository, "git", "worktree", "add",
                    "--detach", worktree.toString(), commit);
            if (add.exitCode() != 0) throw new IOException("Could not create isolated worktree.");
            added = true;
            Path scopedDirectory = worktree.resolve(normalizedScope).normalize();
            if (!scopedDirectory.startsWith(worktree) || !Files.isDirectory(scopedDirectory)) {
                return new TestResult(false, "Selected Maven test directory does not exist in the failed commit.");
            }

            Path patchFile = Files.createTempFile("buildmedic-", ".patch");
            try {
                Files.writeString(patchFile, patch);
                ProcessRunner.Result check = processes.run(worktree, "git", "apply", "--check", patchFile.toString());
                if (check.exitCode() != 0) return new TestResult(false, "Proposed patch does not apply cleanly.");
                ProcessRunner.Result apply = processes.run(worktree, "git", "apply", patchFile.toString());
                if (apply.exitCode() != 0) return new TestResult(false, "Could not apply proposed patch.");
            } finally {
                Files.deleteIfExists(patchFile);
            }
            return runMavenTest(scopedDirectory);
        } finally {
            if (added) {
                ProcessRunner.Result remove = processes.run(repository, "git", "worktree", "remove", "--force",
                        worktree.toString());
                if (remove.exitCode() != 0) throw new IOException("Could not remove temporary Git worktree.");
            }
            if (Files.exists(worktree)) deleteTree(worktree);
        }
    }

    private void ensureCommit(Path repository, String commit) throws IOException, InterruptedException {
        ProcessRunner.Result exists = processes.run(repository, "git", "cat-file", "-e", commit + "^{commit}");
        if (exists.exitCode() == 0) return;
        ProcessRunner.Result fetch = processes.run(repository, "git", "fetch", "--no-tags", "origin", commit);
        if (fetch.exitCode() != 0) {
            throw new IOException("Failed-run commit is not available locally and could not be fetched from origin.");
        }
    }

    private TestResult runMavenTest(Path directory)
            throws IOException, InterruptedException {
        String command;
        if (Files.isRegularFile(directory.resolve("mvnw.cmd"))) {
            command = ".\\mvnw.cmd --batch-mode --no-transfer-progress test";
        } else if (Files.isRegularFile(directory.resolve("mvnw"))) {
            command = "./mvnw --batch-mode --no-transfer-progress test";
        } else {
            command = (isWindows() ? "mvn.cmd" : "mvn")
                    + " --batch-mode --no-transfer-progress test";
        }
        ProcessRunner.Result result = isWindows()
                ? processes.run(directory, "cmd.exe", "/d", "/s", "/c", command)
                : command.startsWith("./mvnw ")
                        ? processes.run(directory, "sh", "./mvnw", "--batch-mode", "--no-transfer-progress", "test")
                        : processes.run(directory, "sh", "-c", command);
        String summary = result.exitCode() == 0
                ? "Maven test command passed in an isolated worktree."
                : "Maven test command failed in an isolated worktree (exit " + result.exitCode() + ").";
        if (result.truncated()) summary += " Test output was truncated.";
        return new TestResult(result.exitCode() == 0, summary);
    }

    private static Path normalizeScope(Path scope) throws IOException {
        if (scope.isAbsolute()) throw new IOException("--test-path must be relative to the repository.");
        Path normalized = scope.normalize();
        if (normalized.startsWith("..")) throw new IOException("--test-path cannot escape the repository.");
        return normalized;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win");
    }

    private static void deleteTree(Path path) throws IOException {
        try (var paths = Files.walk(path)) {
            for (Path entry : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(entry);
            }
        }
    }
}
