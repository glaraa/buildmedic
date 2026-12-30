package dev.buildmedic.report;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import dev.buildmedic.model.TriageReport;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;

public final class ReportWriter {
    public void write(TriageReport report, String format, Path output, PrintWriter console) throws IOException {
        String rendered = format.equalsIgnoreCase("json") ? json(report) : console(report);
        if (output == null) {
            console.println(rendered);
            return;
        }
        Path parent = output.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        Files.writeString(output, rendered + System.lineSeparator());
        console.println("BuildMedic report written to " + output);
    }

    private static String json(TriageReport report) throws IOException {
        return new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT).writeValueAsString(report);
    }

    private static String console(TriageReport report) {
        StringBuilder text = new StringBuilder();
        text.append("BuildMedic | ").append(report.workflowName()).append('\n');
        if (report.runUrl() != null && !report.runUrl().isBlank()) text.append("Run: ").append(report.runUrl()).append('\n');
        text.append("Commit: ").append(report.commit()).append('\n');
        text.append("Failure category: ").append(report.category()).append('\n');
        text.append("Diagnosis: ").append(report.diagnosis()).append('\n');
        text.append("Evidence: ").append(report.evidence()).append('\n');
        text.append("Confidence: ").append(report.confidence()).append('\n');
        text.append("Patch accepted: ").append(report.patchAccepted()).append('\n');
        text.append("Patch test passed: ").append(report.patchTestPassed()).append('\n');
        text.append("Test result: ").append(report.testSummary()).append('\n');
        if (!report.changedFiles().isEmpty()) text.append("Changed files: ").append(String.join(", ", report.changedFiles())).append('\n');
        if (!report.proposedDiff().isBlank()) text.append("\nProposed diff:\n").append(report.proposedDiff());
        return text.toString().stripTrailing();
    }
}
