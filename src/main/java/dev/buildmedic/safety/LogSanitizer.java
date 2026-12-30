package dev.buildmedic.safety;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class LogSanitizer {
    private static final String REDACTED = "[REDACTED]";
    private static final List<Pattern> PATTERNS = List.of(
            Pattern.compile("(?i)\\b(gh[pousr]_[A-Za-z0-9_]{20,}|github_pat_[A-Za-z0-9_]{20,})\\b"),
            Pattern.compile("\\bAKIA[0-9A-Z]{16}\\b"),
            Pattern.compile("(?i)(\\b(?:authorization\\s*:\\s*(?:bearer|basic)|bearer)\\s+)([^\\s,;]+)"),
            Pattern.compile("(?i)(\\b(?:password|passwd|secret|token|access[_-]?key|api[_-]?key|client[_-]?secret)\\b\\s*[:=]\\s*)(\"[^\"\\r\\n]*\"|'[^'\\r\\n]*'|[^\\s,;]+)"));

    public String sanitize(String input) {
        String sanitized = input.replaceAll("\\u001B\\[[;\\d]*m", "");
        for (Pattern pattern : PATTERNS) {
            Matcher matcher = pattern.matcher(sanitized);
            StringBuffer output = new StringBuffer();
            while (matcher.find()) {
                String replacement = matcher.groupCount() >= 2
                        ? matcher.group(1) + REDACTED : REDACTED;
                matcher.appendReplacement(output, Matcher.quoteReplacement(replacement));
            }
            matcher.appendTail(output);
            sanitized = output.toString();
        }
        return sanitized;
    }

    public String scrubKnownValues(String output, String original) {
        String result = output;
        for (Pattern pattern : PATTERNS) {
            Matcher matcher = pattern.matcher(original);
            while (matcher.find()) {
                String secret = matcher.groupCount() >= 2 ? matcher.group(2).trim() : matcher.group();
                if (secret.length() >= 2 && ((secret.startsWith("\"") && secret.endsWith("\""))
                        || (secret.startsWith("'") && secret.endsWith("'")))) {
                    secret = secret.substring(1, secret.length() - 1);
                }
                if (secret != null && !secret.isBlank()) result = result.replace(secret, REDACTED);
            }
        }
        return sanitize(result);
    }

    public List<String> findLikelyCredentialAssignments(String input) {
        List<String> names = new ArrayList<>();
        Matcher matcher = Pattern.compile("(?i)\\b(password|passwd|secret|token|access[_-]?key|api[_-]?key|client[_-]?secret)\\b\\s*[:=]")
                .matcher(input);
        while (matcher.find()) names.add(matcher.group(1).toLowerCase(java.util.Locale.ROOT));
        return List.copyOf(names);
    }
}
