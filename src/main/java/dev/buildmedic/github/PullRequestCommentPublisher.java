package dev.buildmedic.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.buildmedic.model.TriageReport;
import dev.buildmedic.safety.ProcessRunner;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PullRequestCommentPublisher {
    public record Result(int pullRequestNumber, boolean inline, String message) {}

    private static final Pattern HUNK = Pattern.compile("^@@ -\\d+(?:,\\d+)? \\+(\\d+)(?:,\\d+)? @@.*$");
    private final ProcessRunner processes;
    private final ObjectMapper mapper = new ObjectMapper();

    public PullRequestCommentPublisher(ProcessRunner processes) {
        this.processes = processes;
    }

    public Result publish(Path repositoryPath, String repository, GitHubCliClient.Run run, TriageReport report)
            throws IOException, InterruptedException {
        GitHubCliClient.PullRequest pullRequest = run.pullRequests().stream()
                .filter(pr -> pr.headRepository().equalsIgnoreCase(repository))
                .findFirst()
                .orElse(null);
        if (pullRequest == null) {
            throw new IOException("No same-repository pull request is associated with this run; no comment was posted.");
        }

        String currentHead = currentHead(repositoryPath, repository, pullRequest.number());
        String body = renderComment(run, report);
        String fallbackReason = "No usable patch was available.";
        if (report.patchAccepted() && !report.proposedDiff().isBlank()) {
            if (!currentHead.equalsIgnoreCase(pullRequest.headSha())) {
                fallbackReason = "The pull request head changed after the failed run.";
            } else {
                InlineLocation location = findInlineLocation(repositoryPath, repository, pullRequest.number(),
                        report.proposedDiff());
                if (location == null) {
                    fallbackReason = "The proposed change did not match a PR-added line.";
                } else {
                    String inlineBody = renderComment(run, report, location.suggestion() == null);
                    if (location.suggestion() != null) {
                        inlineBody += "\n\nApply this suggested replacement:\n" + location.suggestion();
                    }
                    ProcessRunner.Result inline = processes.run(repositoryPath,
                            "gh", "api", "repos/" + repository + "/pulls/" + pullRequest.number() + "/comments",
                            "--method", "POST",
                            "-f", "body=" + inlineBody,
                            "-f", "commit_id=" + currentHead,
                            "-f", "path=" + location.path(),
                            "-F", "line=" + location.line(),
                            "-f", "side=RIGHT");
                    if (inline.exitCode() == 0) {
                        String message = location.suggestion() == null
                                ? "Inline PR review comment posted."
                                : "Inline PR review comment with an Apply suggestion block posted.";
                        return new Result(pullRequest.number(), true, message);
                    }
                    fallbackReason = "GitHub rejected the inline review-comment request (exit code "
                            + inline.exitCode() + ").";
                }
            }
        }

        ProcessRunner.Result overall = processes.run(repositoryPath,
                "gh", "pr", "comment", Integer.toString(pullRequest.number()),
                "--repo", repository, "--body", body);
        if (overall.exitCode() != 0) {
            throw new IOException("Could not post a PR comment. Verify the workflow token has issues and pull-requests write permissions.");
        }
        return new Result(pullRequest.number(), false, fallbackReason + " Overall PR comment posted.");
    }

    private String currentHead(Path repositoryPath, String repository, int pullRequestNumber)
            throws IOException, InterruptedException {
        ProcessRunner.Result result = processes.run(repositoryPath, "gh", "api",
                "repos/" + repository + "/pulls/" + pullRequestNumber);
        if (result.exitCode() != 0) throw new IOException("Could not read the current pull request head.");
        try {
            JsonNode root = mapper.readTree(result.stdout());
            String headRepository = root.path("head").path("repo").path("full_name").asText("");
            String headSha = root.path("head").path("sha").asText("");
            if (!headRepository.equalsIgnoreCase(repository) || !headSha.matches("[0-9a-fA-F]{40}")) {
                throw new IOException("Pull request is from an unsupported repository or has an invalid head commit.");
            }
            return headSha;
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw new IOException("GitHub returned invalid pull request metadata.");
        }
    }

    private InlineLocation findInlineLocation(
            Path repositoryPath, String repository, int pullRequestNumber, String proposedDiff)
            throws IOException, InterruptedException {
        ProcessRunner.Result files = processes.run(repositoryPath, "gh", "api", "--paginate", "--slurp",
                "repos/" + repository + "/pulls/" + pullRequestNumber + "/files?per_page=100");
        if (files.exitCode() != 0 || files.truncated()) return null;
        JsonNode pages;
        try {
            pages = mapper.readTree(files.stdout());
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            return null;
        }

        Map<String, Map<Integer, String>> pullRequestAddedLines = new LinkedHashMap<>();
        collectFiles(pages, pullRequestAddedLines);
        return mapInlineLocation(proposedDiff, pullRequestAddedLines);
    }

    static InlineLocation mapInlineLocation(
            String proposedDiff, Map<String, Map<Integer, String>> pullRequestAddedLines) {
        SingleLineReplacement replacement = parseSingleLineReplacement(proposedDiff);
        if (replacement != null) {
            Map<Integer, String> prLines = pullRequestAddedLines.get(replacement.path());
            if (prLines == null) return null;
            Integer matchingLine = uniqueLineWithContent(prLines, replacement.oldLine());
            if (matchingLine == null) return null;
            String suggestion = clickableSuggestion(proposedDiff, replacement.path(), replacement.oldLine());
            return new InlineLocation(replacement.path(), matchingLine, suggestion);
        }

        Map<String, Set<Integer>> proposedLines = parseAddedLines(proposedDiff);
        for (Map.Entry<String, Set<Integer>> proposed : proposedLines.entrySet()) {
            Map<Integer, String> prLines = pullRequestAddedLines.get(proposed.getKey());
            if (prLines == null) continue;
            for (int line : proposed.getValue()) {
                if (prLines.containsKey(line)) {
                    return new InlineLocation(proposed.getKey(), line, null);
                }
            }
        }
        return null;
    }

    private static Integer uniqueLineWithContent(Map<Integer, String> lines, String content) {
        Integer matchingLine = null;
        for (Map.Entry<Integer, String> line : lines.entrySet()) {
            if (line.getValue().equals(content)) {
                if (matchingLine != null) return null;
                matchingLine = line.getKey();
            }
        }
        return matchingLine;
    }

    private void collectFiles(JsonNode node, Map<String, Map<Integer, String>> output) {
        if (node.isArray()) {
            for (JsonNode child : node) collectFiles(child, output);
            return;
        }
        if (!node.isObject() || !node.has("filename")) return;
        String filename = node.path("filename").asText("");
        String patch = node.path("patch").asText("");
        if (!filename.isBlank() && !patch.isBlank()) {
            output.computeIfAbsent(filename, ignored -> new LinkedHashMap<>())
                    .putAll(parseAddedLineContent(patch));
        }
    }

    static String clickableSuggestion(String proposedDiff, String path, String currentPrLine) {
        SingleLineReplacement replacement = parseSingleLineReplacement(proposedDiff);
        if (replacement == null || !replacement.path().equals(path)
                || !replacement.oldLine().equals(currentPrLine)
                || replacement.newLine().contains("```")
                || replacement.newLine().chars().anyMatch(Character::isISOControl)) {
            return null;
        }
        return "```suggestion\n" + replacement.newLine() + "\n```";
    }

    static SingleLineReplacement parseSingleLineReplacement(String diff) {
        String path = null;
        String oldLine = null;
        String newLine = null;
        int fileCount = 0;
        int hunkCount = 0;
        int removedCount = 0;
        int addedCount = 0;
        boolean inHunk = false;
        for (String line : diff.split("\\R", -1)) {
            if (line.startsWith("diff --git ")) {
                fileCount++;
                inHunk = false;
                continue;
            }
            if (line.startsWith("+++ b/") && !inHunk) {
                path = line.substring("+++ b/".length());
                continue;
            }
            if (HUNK.matcher(line).matches()) {
                hunkCount++;
                inHunk = true;
                continue;
            }
            if (!inHunk || line.isEmpty()) continue;
            if (line.startsWith("+")) {
                addedCount++;
                newLine = line.substring(1);
            } else if (line.startsWith("-")) {
                removedCount++;
                oldLine = line.substring(1);
            } else if (!line.startsWith(" ") && !line.startsWith("\\")) {
                return null;
            }
        }
        if (fileCount != 1 || hunkCount != 1 || removedCount != 1 || addedCount != 1
                || path == null || oldLine == null || newLine == null) {
            return null;
        }
        return new SingleLineReplacement(path, oldLine, newLine);
    }

    private static Map<Integer, String> parseAddedLineContent(String patch) {
        Map<Integer, String> lines = new LinkedHashMap<>();
        int nextLine = -1;
        for (String line : patch.split("\\R", -1)) {
            Matcher hunk = HUNK.matcher(line);
            if (hunk.matches()) {
                nextLine = Integer.parseInt(hunk.group(1));
                continue;
            }
            if (nextLine < 0 || line.isEmpty()) continue;
            if (line.startsWith("+")) {
                lines.put(nextLine++, line.substring(1));
            } else if (line.startsWith(" ")) {
                nextLine++;
            }
        }
        return lines;
    }

    static Map<String, Set<Integer>> parseAddedLines(String diff) {
        Map<String, Set<Integer>> lines = new LinkedHashMap<>();
        String path = null;
        int nextLine = -1;
        for (String line : diff.split("\\R", -1)) {
            if (line.startsWith("+++ b/")) {
                path = line.substring("+++ b/".length());
                nextLine = -1;
                continue;
            }
            Matcher hunk = HUNK.matcher(line);
            if (hunk.matches()) {
                nextLine = Integer.parseInt(hunk.group(1));
                continue;
            }
            if (path == null || nextLine < 0 || line.isEmpty()) continue;
            if (line.startsWith("+++")) continue;
            if (line.startsWith("+")) {
                lines.computeIfAbsent(path, ignored -> new LinkedHashSet<>()).add(nextLine++);
            } else if (line.startsWith("-")) {
                if (line.startsWith("---")) continue;
            } else if (line.startsWith(" ")) {
                nextLine++;
            }
        }
        return lines;
    }

    private static String renderComment(GitHubCliClient.Run run, TriageReport report) {
        return renderComment(run, report, true);
    }

    private static String renderComment(GitHubCliClient.Run run, TriageReport report, boolean includeDiff) {
        StringBuilder body = new StringBuilder();
        body.append("BuildMedic automated triage (suggestion only; no patch was applied or deployed).\n\n");
        body.append("Failure category: ").append(report.category()).append('\n');
        body.append("Diagnosis: ").append(safeText(report.diagnosis(), 700)).append('\n');
        if (!report.evidence().isBlank()) {
            body.append("Evidence: ").append(safeText(report.evidence(), 500)).append('\n');
        }
        body.append("Confidence: ").append(safeText(report.confidence(), 80)).append('\n');
        body.append("Patch status: ").append(report.patchAccepted() ? "proposal passed path/content checks" : "no usable patch").append('\n');
        if (includeDiff && report.patchAccepted() && !report.proposedDiff().isBlank()) {
            body.append("\nSuggested change (review before applying):\n");
            body.append(safeDiff(report.proposedDiff(), 12_000)).append('\n');
        }
        body.append("Run: ").append(run.url());
        return body.toString();
    }

    private static String safeDiff(String diff, int limit) {
        String safe = diff.replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", "")
                .replace("@", "@\u200B");
        if (safe.length() > limit) safe = safe.substring(0, limit) + "\n... diff truncated ...";
        StringBuilder indented = new StringBuilder();
        for (String line : safe.split("\n", -1)) {
            if (indented.length() > 0) indented.append('\n');
            indented.append("    ").append(line);
        }
        return indented.toString();
    }

    private static String safeText(String value, int limit) {
        String safe = value == null ? "" : value.replaceAll("[\\p{Cntrl}]+", " ")
                .replace("@", "@\u200B")
                .replace("`", "'")
                .replace("[", "(").replace("]", ")")
                .replace("<", "").replace(">", "")
                .replaceAll("\\s+", " ").trim();
        return safe.length() > limit ? safe.substring(0, limit) + "..." : safe;
    }

    record SingleLineReplacement(String path, String oldLine, String newLine) {}
    record InlineLocation(String path, int line, String suggestion) {}
}
