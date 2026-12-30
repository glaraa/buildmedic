package dev.buildmedic.cli;

import dev.buildmedic.github.GitHubCliClient;
import dev.buildmedic.github.PullRequestCommentPublisher;
import dev.buildmedic.llm.OllamaClient;
import dev.buildmedic.model.TriageReport;
import dev.buildmedic.report.ReportWriter;
import dev.buildmedic.safety.FailureClassifier;
import dev.buildmedic.safety.LogSanitizer;
import dev.buildmedic.safety.PatchValidator;
import dev.buildmedic.safety.ProcessRunner;
import dev.buildmedic.service.TriageService;
import dev.buildmedic.service.GitSourceContextReader;
import dev.buildmedic.worktree.WorktreeTester;
import java.io.PrintWriter;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(name = "triage", description = "Analyze a failed Actions run or local log.",
        mixinStandardHelpOptions = true)
public final class TriageCommand implements Callable<Integer> {
    @Option(names = "--repo", description = "GitHub repository in owner/name form; required with --run-id.")
    private String repository;

    @Option(names = "--run-id", description = "Failed GitHub Actions run ID.")
    private Long runId;

    @Option(names = "--log-file", description = "Analyze a local log instead of fetching a run.")
    private Path logFile;

    @Option(names = "--repo-path", description = "Local Git checkout for isolated patch testing.", defaultValue = ".")
    private Path repoPath;

    @Option(names = "--test-path", description = "Relative Maven project directory to test in the worktree.", defaultValue = ".")
    private Path testPath;

    @Option(names = "--model", description = "Ollama model name.", defaultValue = "qwen2.5-coder:7b")
    private String model;

    @Option(names = "--ollama-url", description = "Ollama base URL.", defaultValue = "http://localhost:11434")
    private URI ollamaUrl;

    @Option(names = "--report", description = "Report format: console or json.", defaultValue = "console")
    private String reportFormat;

    @Option(names = "--output", description = "Optional report output file.")
    private Path output;

    @Option(names = "--run-tests",
            description = "Explicitly allow the proposed Java patch to be applied and Maven tests to run in a temporary worktree.")
    private boolean runTests;

    @Option(names = "--post-pr-comment",
            description = "Post one inline (when mapped to a PR-added line) or overall comment on an associated same-repository PR.")
    private boolean postPrComment;

    @Option(names = "--max-log-chars", description = "Maximum sanitized log excerpt sent to the model.", defaultValue = "24000")
    private int maxLogChars;

    @Override
    public Integer call() throws Exception {
        if ((runId == null) == (logFile == null)) {
            throw new IllegalArgumentException("Specify exactly one of --run-id or --log-file.");
        }
        if (postPrComment && runId == null) {
            throw new IllegalArgumentException("--post-pr-comment requires --run-id.");
        }
        if (runId != null && (repository == null || !repository.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) {
            throw new IllegalArgumentException("--repo must be in owner/name form when --run-id is used.");
        }
        if (runId != null && runId < 1) {
            throw new IllegalArgumentException("--run-id must be a positive integer.");
        }
        if (testPath.isAbsolute() || testPath.normalize().startsWith("..")) {
            throw new IllegalArgumentException("--test-path must stay inside --repo-path.");
        }
        if (!reportFormat.equalsIgnoreCase("console") && !reportFormat.equalsIgnoreCase("json")) {
            throw new IllegalArgumentException("--report must be 'console' or 'json'.");
        }
        if (maxLogChars < 1000 || maxLogChars > 100_000) {
            throw new IllegalArgumentException("--max-log-chars must be between 1000 and 100000.");
        }

        Path root = repoPath.toAbsolutePath().normalize();
        Path reportFile = output == null ? null : (output.isAbsolute() ? output : root.resolve(output).normalize());
        Path log = logFile == null ? null : (logFile.isAbsolute() ? logFile : root.resolve(logFile).normalize());
        ProcessRunner processes = new ProcessRunner(Duration.ofMinutes(10), 8_000_000);
        GitHubCliClient github = new GitHubCliClient(processes);
        TriageService service = new TriageService(new LogSanitizer(), new FailureClassifier(),
                new GitSourceContextReader(processes),
                new OllamaClient(ollamaUrl, model), new PatchValidator());

        TriageReport report;
        GitHubCliClient.Run failedRun = null;
        if (runId != null) {
            failedRun = github.getRun(root, repository, runId);
            String logs = github.getLogs(root, repository, runId);
            report = service.triage(failedRun.workflowName(), failedRun.url(), failedRun.headSha(), logs, root, testPath,
                    new WorktreeTester(processes), maxLogChars, runTests);
        } else {
            if (!log.toFile().isFile()) throw new IllegalArgumentException("Log file not found: " + log);
            if (java.nio.file.Files.size(log) > 50_000_000) {
                throw new IllegalArgumentException("Local log exceeds the 50 MB safety limit.");
            }
            String logs = java.nio.file.Files.readString(log);
            ProcessRunner.Result head = processes.run(root, "git", "rev-parse", "HEAD");
            if (head.exitCode() != 0) {
                throw new IllegalArgumentException("--repo-path must be a Git checkout.");
            }
            String headSha = head.stdout().strip();
            report = service.triage("Local log", null, headSha, logs, root, testPath,
                    new WorktreeTester(processes), maxLogChars, runTests);
        }

        new ReportWriter().write(report, reportFormat, reportFile, new PrintWriter(System.out, true));
        if (postPrComment) {
            PullRequestCommentPublisher.Result comment = new PullRequestCommentPublisher(processes)
                    .publish(root, repository, failedRun, report);
            System.out.println("PR feedback: " + comment.message());
        }
        return report.patchTestPassed() ? 0 : 1;
    }
}
