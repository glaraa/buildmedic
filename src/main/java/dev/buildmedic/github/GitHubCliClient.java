package dev.buildmedic.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.buildmedic.safety.ProcessRunner;
import java.io.IOException;
import java.nio.file.Path;

public final class GitHubCliClient {
    public record Run(String workflowName, String conclusion, String headSha, String url) {}

    private final ProcessRunner processes;
    private final ObjectMapper mapper = new ObjectMapper();

    public GitHubCliClient(ProcessRunner processes) {
        this.processes = processes;
    }

    public Run getRun(Path repositoryPath, String repository, long runId) throws IOException, InterruptedException {
        ProcessRunner.Result result = processes.run(repositoryPath, "gh", "run", "view", Long.toString(runId),
                "--repo", repository, "--json", "name,conclusion,headSha,url");
        requireSuccess(result, "Could not read the GitHub Actions run. Check `gh auth status` and repository access.");
        try {
            JsonNode json = mapper.readTree(result.stdout());
            String conclusion = json.path("conclusion").asText("");
            if (!conclusion.equalsIgnoreCase("failure")) {
                throw new IOException("Selected Actions run is not failed (conclusion: "
                        + (conclusion.isBlank() ? "unknown" : conclusion) + ").");
            }
            String sha = json.path("headSha").asText("");
            if (!sha.matches("[0-9a-fA-F]{40}")) {
                throw new IOException("GitHub run did not provide a valid commit SHA.");
            }
            return new Run(json.path("name").asText("GitHub Actions"), conclusion, sha,
                    json.path("url").asText(""));
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw new IOException("GitHub CLI returned invalid run metadata.");
        }
    }

    public String getLogs(Path repositoryPath, String repository, long runId) throws IOException, InterruptedException {
        ProcessRunner.Result result = processes.run(repositoryPath, "gh", "run", "view", Long.toString(runId),
                "--repo", repository, "--log");
        requireSuccess(result, "Could not fetch workflow logs. Verify Actions read access and that logs are available.");
        if (result.truncated()) {
            throw new IOException("Workflow logs exceeded the 8 MB output safety limit; no diagnosis was attempted.");
        }
        return result.stdout();
    }

    private static void requireSuccess(ProcessRunner.Result result, String message) throws IOException {
        if (result.exitCode() != 0) throw new IOException(message);
    }
}
