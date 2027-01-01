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
                        diff, "src/main/Calculator.java", "        return left + right + 1;"));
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
                diff, "src/main/Calculator.java", "        return left + right;"));
    }

    @Test
    void mapsReplacementToPrAddedLineWhenModelHunkLineNumberIsWrong() {
        String diff = """
                diff --git a/examples/ci-fixture/src/main/java/dev/buildmedic/fixture/Calculator.java b/examples/ci-fixture/src/main/java/dev/buildmedic/fixture/Calculator.java
                --- a/examples/ci-fixture/src/main/java/dev/buildmedic/fixture/Calculator.java
                +++ b/examples/ci-fixture/src/main/java/dev/buildmedic/fixture/Calculator.java
                @@ -6,7 +6,7 @@ public final class Calculator {
                     public int add(int left, int right) {
                         // Removed +1 to match the test expectation
                -        return left + right + 1;
                +        return left + right;
                     }
                 }
                """;
        String path = "examples/ci-fixture/src/main/java/dev/buildmedic/fixture/Calculator.java";
        String oldLine = "        return left + right + 1;";

        PullRequestCommentPublisher.InlineLocation location = PullRequestCommentPublisher.mapInlineLocation(
                diff, Map.of(path, Map.of(5, oldLine)));

        assertEquals(5, location.line());
        assertEquals("```suggestion\n        return left + right;\n```", location.suggestion());
    }

    @Test
    void declinesReplacementWhenMatchingPrAddedLineIsAmbiguous() {
        String diff = """
                diff --git a/src/main/Calculator.java b/src/main/Calculator.java
                --- a/src/main/Calculator.java
                +++ b/src/main/Calculator.java
                @@ -5 +5 @@
                -        return left + right + 1;
                +        return left + right;
                """;
        String oldLine = "        return left + right + 1;";

        assertNull(PullRequestCommentPublisher.mapInlineLocation(diff, Map.of(
                "src/main/Calculator.java", Map.of(5, oldLine, 12, oldLine))));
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
                diff, "src/main/Calculator.java", "        return left + right + 1;"));
    }
}
