package dev.buildmedic.safety;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

public final class ProcessRunner {
    public record Result(int exitCode, String stdout, boolean truncated) {}

    private final Duration timeout;
    private final int maxOutputBytes;

    public ProcessRunner(Duration timeout, int maxOutputBytes) {
        if (timeout.isNegative() || timeout.isZero() || maxOutputBytes < 1) {
            throw new IllegalArgumentException("Process timeout and output limit must be positive.");
        }
        this.timeout = timeout;
        this.maxOutputBytes = maxOutputBytes;
    }

    public Result run(Path directory, String... command) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(List.of(command));
        builder.directory(directory.toFile());
        builder.redirectErrorStream(true);
        builder.environment().put("NO_COLOR", "1");
        Process process = builder.start();
        byte[] tail = new byte[maxOutputBytes];
        long totalBytes = 0;
        try (InputStream stream = process.getInputStream()) {
            byte[] buffer = new byte[8192];
            long deadline = System.nanoTime() + timeout.toNanos();
            while (true) {
                if (System.nanoTime() > deadline) {
                    throw new IOException("Command timed out: " + command[0]);
                }
                if (stream.available() == 0 && !process.isAlive()) break;
                if (stream.available() == 0) {
                    TimeUnit.MILLISECONDS.sleep(25);
                    continue;
                }
                int count = stream.read(buffer);
                if (count < 0) break;
                for (int index = 0; index < count; index++) {
                    tail[(int) (totalBytes % maxOutputBytes)] = buffer[index];
                    totalBytes++;
                }
            }
        } catch (IOException | InterruptedException exception) {
            process.destroyForcibly();
            throw exception;
        }
        if (!process.waitFor(Math.max(1, timeout.toMillis()), TimeUnit.MILLISECONDS)) {
            process.destroyForcibly();
            throw new IOException("Command timed out: " + command[0]);
        }
        int retained = (int) Math.min(totalBytes, maxOutputBytes);
        byte[] ordered = new byte[retained];
        long firstByte = Math.max(0, totalBytes - maxOutputBytes);
        for (int index = 0; index < retained; index++) {
            ordered[index] = tail[(int) ((firstByte + index) % maxOutputBytes)];
        }
        return new Result(process.exitValue(), new String(ordered, StandardCharsets.UTF_8),
                totalBytes > maxOutputBytes);
    }
}
