package dev.buildmedic.safety;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PatchValidator {
    private static final Pattern FILE_HEADER = Pattern.compile("^(?:---|\\+\\+\\+) (?:[ab]/)?(.+)$");
    public static final String NO_EFFECTIVE_CHANGE = "Patch makes no effective source change.";
    public static final String COMMENT_ONLY_CHANGE = "Patch only changes comments or blank lines; it cannot fix executable behavior.";

    public record Validation(boolean accepted, String reason, List<String> files) {}

    public Validation validate(String patch, Path allowedScope) {
        if (patch == null || patch.isBlank()) return new Validation(false, "Model did not propose a patch.", List.of());
        if (patch.contains("GIT binary patch") || patch.contains("Binary files ")) {
            return new Validation(false, "Binary patches are not accepted.", List.of());
        }
        List<String> files = new ArrayList<>();
        List<String> removedLines = new ArrayList<>();
        List<String> addedLines = new ArrayList<>();
        for (String line : patch.lines().toList()) {
            Matcher matcher = FILE_HEADER.matcher(line);
            if (matcher.matches()) {
                if (matcher.group(1).equals("/dev/null")) continue;
                String filename = matcher.group(1);
                if (filename.indexOf('\0') >= 0 || filename.startsWith("/") || filename.matches("^[A-Za-z]:.*")) {
                    return new Validation(false, "Patch contains an absolute or invalid path.", List.of());
                }
                Path normalized;
                try {
                    normalized = Path.of(filename).normalize();
                } catch (RuntimeException exception) {
                    return new Validation(false, "Patch contains an invalid path.", List.of());
                }
                if (normalized.isAbsolute() || normalized.startsWith("..") || filename.contains("\\")) {
                    return new Validation(false, "Patch attempts to escape the repository.", List.of());
                }
                String safeName = normalized.toString().replace('\\', '/');
                if (safeName.equals(".git") || safeName.startsWith(".git/")
                        || safeName.startsWith(".github/workflows/")
                        || safeName.equals(".env") || safeName.startsWith(".env.")
                        || safeName.endsWith(".pem") || safeName.endsWith(".key")
                        || safeName.endsWith("mvnw") || safeName.endsWith("mvnw.cmd")
                        || safeName.endsWith(".sh") || safeName.endsWith(".cmd")
                        || safeName.endsWith(".bat") || safeName.endsWith(".ps1")
                        || safeName.endsWith(".xml")) {
                    return new Validation(false, "Patch targets a protected configuration or credential file.", List.of());
                }
                if (!safeName.endsWith(".java")) {
                    return new Validation(false, "Only Java source and test files may be patched by this prototype.", List.of());
                }
                if (!allowedScope.normalize().toString().isBlank()
                        && !allowedScope.normalize().toString().equals(".")
                        && !normalized.startsWith(allowedScope.normalize())) {
                    return new Validation(false, "Patch changes files outside the selected test scope.", List.of());
                }
                if (!files.contains(safeName)) files.add(safeName);
                continue;
            }
            if (line.startsWith("--- ") || line.startsWith("+++ ")) continue;
            if (line.startsWith("-")) removedLines.add(line.substring(1).strip());
            if (line.startsWith("+")) addedLines.add(line.substring(1).strip());
        }
        if (files.isEmpty() || !patch.contains("@@")) {
            return new Validation(false, "Response does not contain a valid unified diff.", List.of());
        }
        if (!patch.lines().anyMatch(line -> line.startsWith("--- "))
                || !patch.lines().anyMatch(line -> line.startsWith("+++ "))) {
            return new Validation(false, "Unified diff is missing file headers.", List.of());
        }
        if (addedLines.isEmpty() && removedLines.isEmpty()) {
            return new Validation(false, NO_EFFECTIVE_CHANGE, List.of());
        }
        if (addedLines.size() == removedLines.size()
                && normalizeLines(addedLines).equals(normalizeLines(removedLines))) {
            return new Validation(false, NO_EFFECTIVE_CHANGE, List.of());
        }
        if (java.util.stream.Stream.concat(addedLines.stream(), removedLines.stream())
                .allMatch(PatchValidator::isCommentOrBlank)) {
            return new Validation(false, COMMENT_ONLY_CHANGE, List.of());
        }
        return new Validation(true, "Patch paths and format accepted.", List.copyOf(files));
    }

    private static List<String> normalizeLines(List<String> lines) {
        return lines.stream().map(String::strip).toList();
    }

    private static boolean isCommentOrBlank(String line) {
        String content = line.strip();
        return content.isEmpty() || content.startsWith("//") || content.startsWith("/*")
                || content.startsWith("*") || content.startsWith("*/");
    }

    public String cleanModelDiff(String modelOutput) throws IOException {
        String trimmed = modelOutput.trim();
        int start = trimmed.indexOf("diff --git ");
        if (start < 0) start = trimmed.indexOf("--- ");
        if (start < 0) throw new IOException("Model response did not contain a unified diff.");
        String diff = trimmed.substring(start);
        int end = diff.indexOf("\n```");
        if (end >= 0) diff = diff.substring(0, end);
        return diff.strip() + System.lineSeparator();
    }
}
