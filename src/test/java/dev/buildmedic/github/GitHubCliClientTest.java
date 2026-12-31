package dev.buildmedic.github;

import static org.junit.jupiter.api.Assertions.assertEquals;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

class GitHubCliClientTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void extractsOnlyValidPullRequestAssociations() throws Exception {
        var root = mapper.readTree("""
                {
          "repository": {
            "id": 1517997576,
            "full_name": "owner/project"
          },
          "pull_requests": [
            {
              "number": 17,
              "head": {
                "sha": "0123456789012345678901234567890123456789",
                "repo": {"id": 1517997576, "name": "project"}
              }
            },
            {
              "number": 18,
              "head": {
                "sha": "bad-sha",
                "repo": {"id": 999999, "name": "project"}
              }
            }
          ]
                }
                """);

        assertEquals(List.of(new GitHubCliClient.PullRequest(
                17, "0123456789012345678901234567890123456789", "owner/project")),
                GitHubCliClient.parsePullRequests(root, "owner/project"));
    }

    @Test
    void missingPullRequestAssociationsProduceAnEmptyList() throws Exception {
        assertEquals(List.of(), GitHubCliClient.parsePullRequests(mapper.readTree("{}"), "owner/project"));
    }

    @Test
    void doesNotAssumeForkIsSameRepositoryWhenHeadFullNameIsMissing() throws Exception {
        var root = mapper.readTree("""
                {
                  "repository": {
                    "id": 1517997576,
                    "full_name": "owner/project"
                  },
                  "pull_requests": [
                    {
                      "number": 19,
                      "head": {
                        "sha": "0123456789012345678901234567890123456789",
                        "repo": {"id": 999999, "name": "project"}
                      }
                    }
                  ]
                }
                """);

        assertEquals(List.of(), GitHubCliClient.parsePullRequests(root, "owner/project"));
    }
}
