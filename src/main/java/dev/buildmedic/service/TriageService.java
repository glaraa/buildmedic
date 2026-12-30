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
        String diagnosis = safeAdviceText(rawAdvice.diagnosis(), originalLogs, sourceContext);
        String evidence = safeAdviceText(rawAdvice.evidence(), originalLogs, sourceContext);
        String confidence = safeAdviceText(rawAdvice.confidence(), originalLogs, sourceContext);
        String proposed = rawAdvice.unifiedDiff();
        if (proposed.isBlank()) {
            return new TriageReport(workflow, url, commit, failure.category(), diagnosis, evidence, confidence,
                    "", false, false, "No patch proposed; no test was run.", List.of());
        }
        String retryReason = null;
        String diff = null;
        try {
            diff = patches.cleanModelDiff(proposed);
        } catch (IOException ignored) {
            retryReason = "The response did not contain a parseable unified diff.";
        }
        PatchValidator.Validation validation = null;
        if (retryReason == null) {
            validation = patches.validate(diff, testScope);
            if (!validation.accepted()) {
                if (PatchValidator.NO_EFFECTIVE_CHANGE.equals(validation.reason())
                        || PatchValidator.COMMENT_ONLY_CHANGE.equals(validation.reason())) {
                    retryReason = validation.reason();
                } else {
                    return rejectedPatch(workflow, url, commit, failure, diagnosis, evidence, confidence,
                            proposed, originalLogs, sourceContext, validation.reason());
                }
            }
        }
        if (retryReason != null) {
            rawAdvice = ollama.retryWithDiff(failure, sourceContext, scope, diagnosis, evidence, retryReason);
            diagnosis = safeAdviceText(rawAdvice.diagnosis(), originalLogs, sourceContext);
            evidence = safeAdviceText(rawAdvice.evidence(), originalLogs, sourceContext);
            confidence = safeAdviceText(rawAdvice.confidence(), originalLogs, sourceContext);
            proposed = rawAdvice.unifiedDiff();
            if (proposed.isBlank()) {
                return new TriageReport(workflow, url, commit, failure.category(), diagnosis, evidence, confidence,
                        "", false, false,
                        "Ollama did not provide a usable patch after one correction retry; nothing was applied or tested.",
                        List.of());
            }
            try {
                diff = patches.cleanModelDiff(proposed);
            } catch (IOException ignored) {
                return new TriageReport(workflow, url, commit, failure.category(), diagnosis, evidence, confidence,
                        "", false, false,
                        "Ollama still did not return a valid unified diff after one retry; nothing was applied or tested.",
                        List.of());
            }
            validation = patches.validate(diff, testScope);
            if (!validation.accepted()) {
                return rejectedPatch(workflow, url, commit, failure, diagnosis, evidence, confidence,
                        proposed, originalLogs, sourceContext, validation.reason());
            }
        } else {
            diagnosis = safeAdviceText(rawAdvice.diagnosis(), originalLogs, sourceContext);
            evidence = safeAdviceText(rawAdvice.evidence(), originalLogs, sourceContext);
            confidence = safeAdviceText(rawAdvice.confidence(), originalLogs, sourceContext);
        }
        if (!runTests) {
            return new TriageReport(workflow, url, commit, failure.category(), diagnosis, evidence, confidence,
                    safeAdviceText(diff, originalLogs, sourceContext),
                    true, false,
                    "Not run. Review the patch; pass --run-tests to execute Maven in a temporary worktree.",
                    validation.files());
        }
        WorktreeTester.TestResult test = tester.testPatch(repository, commit, testScope, diff, validation.files());
        return new TriageReport(workflow, url, commit, failure.category(), diagnosis, evidence, confidence,
                safeAdviceText(diff, originalLogs, sourceContext),
                true, test.passed(), test.summary(),
                validation.files());
    }

    private TriageReport rejectedPatch(
            String workflow, String url, String commit, FailureEvidence failure,
            String diagnosis, String evidence, String confidence, String proposed,
            String originalLogs, String sourceContext, String reason) {
        return new TriageReport(workflow, url, commit, failure.category(), diagnosis, evidence, confidence,
                safeAdviceText(proposed, originalLogs, sourceContext), false, false, reason, List.of());
    }

    private String safeAdviceText(String value, String originalLogs, String sourceContext) {
        return sanitizer.scrubKnownValues(sanitizer.scrubKnownValues(value, originalLogs), sourceContext);
    }
}
