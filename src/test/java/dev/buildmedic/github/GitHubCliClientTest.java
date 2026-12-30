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
                  "pull_requests": [
                    {
                      "number": 17,
                      "head": {
                        "sha": "0123456789012345678901234567890123456789",
                        "repo": {"full_name": "owner/project"}
                      }
                    },
                    {
                      "number": 18,
                      "head": {
                        "sha": "bad-sha",
                        "repo": {"full_name": "fork/project"}
                      }
                    }
                  ]
                }
                """);

        assertEquals(List.of(new GitHubCliClient.PullRequest(
                17, "0123456789012345678901234567890123456789", "owner/project")),
                GitHubCliClient.parsePullRequests(root));
    }

    @Test
    void missingPullRequestAssociationsProduceAnEmptyList() throws Exception {
        assertEquals(List.of(), GitHubCliClient.parsePullRequests(mapper.readTree("{}")));
    }
}
