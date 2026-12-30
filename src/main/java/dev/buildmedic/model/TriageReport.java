package dev.buildmedic.model;

import java.util.List;

public record TriageReport(
        String workflowName,
        String runUrl,
        String commit,
        FailureCategory category,
        String diagnosis,
        String evidence,
        String confidence,
        String proposedDiff,
        boolean patchAccepted,
        boolean patchTestPassed,
        String testSummary,
        List<String> changedFiles) {
}
