package dev.buildmedic.github;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
