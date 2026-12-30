package dev.buildmedic.cli;

import java.util.concurrent.Callable;
import picocli.CommandLine.Command;

@Command(name = "buildmedic", description = "Human-gated CI failure triage with a local LLM.",
        mixinStandardHelpOptions = true, subcommands = TriageCommand.class)
public final class BuildMedicCommand implements Callable<Integer> {
    @Override
    public Integer call() {
        return 0;
    }
}
