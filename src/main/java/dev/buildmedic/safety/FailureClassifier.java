package dev.buildmedic.safety;

import dev.buildmedic.model.FailureCategory;
import dev.buildmedic.model.FailureEvidence;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;

public final class FailureClassifier {
    private static final Pattern COMPILATION = Pattern.compile(
            "(?i)(compilation failure|cannot find symbol|package .* does not exist|incompatible types|';' expected)");
    private static final Pattern TEST = Pattern.compile(
            "(?i)(tests run:.*failures?: [1-9]|there are test failures|assertionerror|assertionfailederror|failed to execute goal .*surefire)");
    private static final Pattern DEPENDENCY = Pattern.compile(
            "(?i)(could not resolve dependencies|could not find artifact|failed to collect dependencies|401 unauthorized.*maven|unknown host)");
    private static final Pattern CI = Pattern.compile(
            "(?i)(workflow validation failed|invalid workflow file|error parsing.*ya?ml|action .* not found)");
    private static final Pattern EVIDENCE = Pattern.compile(
            "(?i)(\\[error\\]|\\[warning\\]|error:|failed|failure|exception|cannot find symbol|assertion|could not resolve|BUILD FAILURE|tests run:)");

    public FailureEvidence classify(String sanitizedLog, int maxChars) {
        FailureCategory category;
        if (COMPILATION.matcher(sanitizedLog).find()) category = FailureCategory.COMPILATION;
        else if (TEST.matcher(sanitizedLog).find()) category = FailureCategory.TEST;
        else if (DEPENDENCY.matcher(sanitizedLog).find()) category = FailureCategory.DEPENDENCY;
        else if (CI.matcher(sanitizedLog).find()) category = FailureCategory.CI_CONFIGURATION;
        else category = FailureCategory.UNKNOWN;
        return new FailureEvidence(category, selectEvidence(sanitizedLog, maxChars));
    }

    private static String selectEvidence(String log, int maxChars) {
        String[] lines = log.split("\\R", -1);
        List<Integer> hits = new ArrayList<>();
        for (int index = 0; index < lines.length; index++) {
            if (EVIDENCE.matcher(lines[index]).find()) hits.add(index);
        }
        TreeSet<Integer> selected = new TreeSet<>();
        int firstRecentHit = Math.max(0, hits.size() - 30);
        for (int hitIndex = firstRecentHit; hitIndex < hits.size(); hitIndex++) {
            int hit = hits.get(hitIndex);
            for (int context = Math.max(0, hit - 2); context <= Math.min(lines.length - 1, hit + 2); context++) {
                selected.add(context);
            }
        }
        if (selected.isEmpty()) {
            for (int index = Math.max(0, lines.length - 80); index < lines.length; index++) selected.add(index);
        }
        List<String> excerpt = new ArrayList<>();
        int length = 0;
        for (int index : selected) {
            String line = lines[index];
            int addition = line.length() + 1;
            if (length + addition > maxChars) break;
            excerpt.add(line);
            length += addition;
            if (excerpt.size() >= 120) break;
        }
        return String.join(System.lineSeparator(), excerpt);
    }
}
