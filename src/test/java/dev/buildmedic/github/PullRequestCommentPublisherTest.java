package dev.buildmedic.github;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PullRequestCommentPublisherTest {
    @Test
    void mapsAddedLinesAcrossHunksAndFiles() {
        String diff = """
                diff --git a/src/main/First.java b/src/main/First.java
                --- a/src/main/First.java
                +++ b/src/main/First.java
                @@ -1,3 +1,4 @@
                 context
                -old
                +replacement
                +inserted
                 context
                @@ -10 +11,2 @@
                +tail
                +last
                diff --git a/src/main/Second.java b/src/main/Second.java
                --- a/src/main/Second.java
                +++ b/src/main/Second.java
                @@ -0,0 +1 @@
                +new file
                """;

        assertEquals(Map.of(
                "src/main/First.java", Set.of(2, 3, 11, 12),
                "src/main/Second.java", Set.of(1)),
                PullRequestCommentPublisher.parseAddedLines(diff));
    }

    @Test
    void createsClickableSuggestionWhenProposedOldLineMatchesPrAddedLine() {
        String diff = """
                diff --git a/src/main/Calculator.java b/src/main/Calculator.java
                --- a/src/main/Calculator.java
                +++ b/src/main/Calculator.java
                @@ -5 +5 @@
                -        return left + right + 1;
                +        return left + right;
                """;

        assertEquals("```suggestion\n        return left + right;\n```",
                PullRequestCommentPublisher.clickableSuggestion(
                        diff, "src/main/Calculator.java", 5, "        return left + right + 1;"));
    }

    @Test
    void declinesClickableSuggestionWhenPrLineDoesNotMatchProposedOldLine() {
        String diff = """
                diff --git a/src/main/Calculator.java b/src/main/Calculator.java
                --- a/src/main/Calculator.java
                +++ b/src/main/Calculator.java
                @@ -5 +5 @@
                -        return left + right + 1;
                +        return left + right;
                """;

        assertNull(PullRequestCommentPublisher.clickableSuggestion(
                diff, "src/main/Calculator.java", 5, "        return left + right;"));
    }

    @Test
    void declinesClickableSuggestionForMultiLinePatch() {
        String diff = """
                diff --git a/src/main/Calculator.java b/src/main/Calculator.java
                --- a/src/main/Calculator.java
                +++ b/src/main/Calculator.java
                @@ -5,2 +5,2 @@
                -        return left + right + 1;
                -    }
                +        return left + right;
                +    }
                """;

        assertNull(PullRequestCommentPublisher.clickableSuggestion(
                diff, "src/main/Calculator.java", 5, "        return left + right + 1;"));
    }
}
