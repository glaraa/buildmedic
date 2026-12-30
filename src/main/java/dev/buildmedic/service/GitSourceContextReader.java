package dev.buildmedic.service;

import dev.buildmedic.safety.ProcessRunner;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class GitSourceContextReader {
    private static final Pattern JAVA_REFERENCE = Pattern.compile("([A-Za-z0-9_$-]+\\.java)(?::\\d+)?");
    private static final int MAX_FILES = 8;
    private static final int MAX_CHARS = 20_000;

    private final ProcessRunner processes;

    public GitSourceContextReader(ProcessRunner processes) {
        this.processes = processes;
    }

    public String read(Path repository, String commit, Path testScope, String evidence)
            throws IOException, InterruptedException {
        String scope = testScope.normalize().toString().replace('\\', '/');
        List<String> command = new ArrayList<>(List.of("git", "ls-tree", "-r", "-z", "--name-only", commit));
        if (!scope.isBlank() && !scope.equals(".")) {
            command.add("--");
            command.add(scope);
        }
        ProcessRunner.Result tree = processes.run(repository, command.toArray(String[]::new));
        if (tree.exitCode() != 0) {
            ProcessRunner.Result fetch = processes.run(repository, "git", "fetch", "--no-tags", "origin", commit);
            if (fetch.exitCode() != 0) throw new IOException("Could not fetch the failed commit to inspect its Java source.");
            tree = processes.run(repository, command.toArray(String[]::new));
            if (tree.exitCode() != 0) throw new IOException("Could not inspect Java source at the failed commit.");
        }
        if (tree.truncated()) throw new IOException("Failed-commit file list exceeded the source inspection limit.");

        List<String> javaFiles = tree.stdout().lines()
                .flatMap(line -> java.util.Arrays.stream(line.split("\u0000")))
                .filter(name -> name.endsWith(".java"))
                .toList();
        if (javaFiles.isEmpty()) return "";

        java.util.Set<String> referencedNames = new java.util.LinkedHashSet<>();
        Matcher matcher = JAVA_REFERENCE.matcher(evidence);
        while (matcher.find()) referencedNames.add(matcher.group(1));
        List<String> selected = new ArrayList<>();
        for (String file : javaFiles) {
            String basename = file.substring(file.lastIndexOf('/') + 1);
            if (referencedNames.contains(basename) && selected.size() < MAX_FILES) selected.add(file);
        }
        if (selected.isEmpty()) return "";
        List<String> testFiles = List.copyOf(selected);
        for (String file : testFiles) {
            String basename = file.substring(file.lastIndexOf('/') + 1);
            if (!basename.endsWith("Test.java")) continue;
            String productionName = basename.substring(0, basename.length() - "Test.java".length()) + ".java";
            for (String candidate : javaFiles) {
                if (candidate.endsWith("/" + productionName) && !selected.contains(candidate)) {
                    selected.add(candidate);
                    break;
                }
            }
            if (selected.size() >= MAX_FILES) break;
        }

        StringBuilder context = new StringBuilder();
        for (String file : selected) {
            if (context.length() >= MAX_CHARS) break;
            ProcessRunner.Result source = processes.run(repository, "git", "show", commit + ":" + file);
            if (source.exitCode() != 0) continue;
            context.append("\n--- ").append(file).append(" ---\n");
            int remaining = MAX_CHARS - context.length();
            if (source.stdout().length() > remaining) {
                context.append(source.stdout(), 0, remaining);
                break;
            }
            context.append(source.stdout());
        }
        return context.toString();
    }
}
