package dev.buildmedic.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.buildmedic.safety.ProcessRunner;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class GitHubCliClient {
    public record PullRequest(int number, String headSha, String headRepository) {}
    public record Run(String workflowName, String conclusion, String headSha, String url,
            List<PullRequest> pullRequests) {}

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
            List<PullRequest> pullRequests = getAssociatedPullRequests(repositoryPath, repository, runId);
            return new Run(json.path("name").asText("GitHub Actions"), conclusion, sha,
                    json.path("url").asText(""), pullRequests);
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw new IOException("GitHub CLI returned invalid run metadata.");
        }
    }

    private List<PullRequest> getAssociatedPullRequests(Path repositoryPath, String repository, long runId)
            throws IOException, InterruptedException {
        ProcessRunner.Result result = processes.run(repositoryPath, "gh", "api",
                "repos/" + repository + "/actions/runs/" + runId);
        requireSuccess(result, "Could not read pull request details for the Actions run.");
        try {
            JsonNode root = mapper.readTree(result.stdout());
            return parsePullRequests(root, repository);
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw new IOException("GitHub returned invalid Actions run association data.");
        }
    }

    static List<PullRequest> parsePullRequests(JsonNode root, String repository) {
        List<PullRequest> pullRequests = new ArrayList<>();
        long baseRepositoryId = root.path("repository").path("id").asLong(0);
        String baseRepository = root.path("repository").path("full_name").asText("");
        for (JsonNode pullRequest : root.path("pull_requests")) {
            int number = pullRequest.path("number").asInt(0);
            String sha = pullRequest.path("head").path("sha").asText("");
            JsonNode headRepo = pullRequest.path("head").path("repo");
            String headRepository = headRepo.path("full_name").asText("");
            if (headRepository.isBlank()
                    && baseRepositoryId > 0
                    && headRepo.path("id").asLong(0) == baseRepositoryId
                    && baseRepository.equalsIgnoreCase(repository)) {
                headRepository = repository;
            }
            if (number > 0 && sha.matches("[0-9a-fA-F]{40}") && !headRepository.isBlank()) {
                pullRequests.add(new PullRequest(number, sha, headRepository));
            }
        }
        return List.copyOf(pullRequests);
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
