package dev.buildmedic.service;

import dev.buildmedic.llm.OllamaClient;
import dev.buildmedic.model.Advice;
import dev.buildmedic.model.FailureEvidence;
import dev.buildmedic.model.TriageReport;
import dev.buildmedic.safety.FailureClassifier;
import dev.buildmedic.safety.LogSanitizer;
import dev.buildmedic.safety.PatchValidator;
import dev.buildmedic.worktree.WorktreeTester;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

public final class TriageService {
    private final LogSanitizer sanitizer;
    private final FailureClassifier classifier;
    private final GitSourceContextReader sourceReader;
    private final OllamaClient ollama;
    private final PatchValidator patches;

    public TriageService(LogSanitizer sanitizer, FailureClassifier classifier, GitSourceContextReader sourceReader,
            OllamaClient ollama, PatchValidator patches) {
        this.sanitizer = sanitizer;
        this.classifier = classifier;
        this.sourceReader = sourceReader;
        this.ollama = ollama;
        this.patches = patches;
    }

    public TriageReport triage(String workflow, String url, String commit, String originalLogs,
            Path repository, Path testScope, WorktreeTester tester, int maxLogChars, boolean runTests)
            throws IOException, InterruptedException {
        String sanitizedLogs = sanitizer.sanitize(originalLogs);
        FailureEvidence failure = classifier.classify(sanitizedLogs, maxLogChars);
        String sourceContext = sourceReader.read(repository, commit, testScope, failure.excerpt());
        sourceContext = sanitizer.sanitize(sourceContext);
        String scope = testScope.normalize().toString().replace('\\', '/');
        if (scope.isBlank()) scope = ".";
        Advice rawAdvice = ollama.advise(failure, sourceContext, scope);
        String diagnosis = sanitizer.scrubKnownValues(
                sanitizer.scrubKnownValues(rawAdvice.diagnosis(), originalLogs), sourceContext);
        String evidence = sanitizer.scrubKnownValues(
                sanitizer.scrubKnownValues(rawAdvice.evidence(), originalLogs), sourceContext);
        String confidence = sanitizer.scrubKnownValues(
                sanitizer.scrubKnownValues(rawAdvice.confidence(), originalLogs), sourceContext);
        String proposed = rawAdvice.unifiedDiff();
        String safeProposed = sanitizer.scrubKnownValues(
                sanitizer.scrubKnownValues(proposed, originalLogs), sourceContext);
        if (proposed.isBlank()) {
            return new TriageReport(workflow, url, commit, failure.category(), diagnosis, evidence, confidence,
                    "", false, false, "No patch proposed; no test was run.", List.of());
        }
        String diff = patches.cleanModelDiff(proposed);
        PatchValidator.Validation validation = patches.validate(diff, testScope);
        if (!validation.accepted()) {
            return new TriageReport(workflow, url, commit, failure.category(), diagnosis, evidence, confidence,
                    safeProposed, false, false, validation.reason(), List.of());
        }
        if (!runTests) {
            return new TriageReport(workflow, url, commit, failure.category(), diagnosis, evidence, confidence,
                    sanitizer.scrubKnownValues(sanitizer.scrubKnownValues(diff, originalLogs), sourceContext),
                    true, false,
                    "Not run. Review the patch; pass --run-tests to execute Maven in a temporary worktree.",
                    validation.files());
        }
        WorktreeTester.TestResult test = tester.testPatch(repository, commit, testScope, diff, validation.files());
        return new TriageReport(workflow, url, commit, failure.category(), diagnosis, evidence, confidence,
                sanitizer.scrubKnownValues(sanitizer.scrubKnownValues(diff, originalLogs), sourceContext),
                true, test.passed(), test.summary(),
                validation.files());
    }
}
