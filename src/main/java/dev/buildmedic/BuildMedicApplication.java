package dev.buildmedic;

import dev.buildmedic.cli.BuildMedicCommand;
import picocli.CommandLine;

public final class BuildMedicApplication {
    private BuildMedicApplication() {}

    public static void main(String[] args) {
        CommandLine cli = new CommandLine(new BuildMedicCommand());
        cli.setExecutionExceptionHandler((exception, command, parseResult) -> {
            command.getErr().println("BuildMedic: " + exception.getMessage());
            return 2;
        });
        System.exit(cli.execute(args));
    }
}
