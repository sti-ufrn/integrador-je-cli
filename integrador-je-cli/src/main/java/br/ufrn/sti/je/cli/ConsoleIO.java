package br.ufrn.sti.je.cli;

import br.ufrn.sti.je.application.model.ExecutionProgress;
import br.ufrn.sti.je.application.model.OperationException;
import java.io.PrintStream;

final class ConsoleIO {
    final PrintStream out;
    final PrintStream err;
    final boolean skipConnectionCheck;
    int exitCode;

    ConsoleIO(PrintStream out, PrintStream err, boolean skipConnectionCheck) {
        this.out = out;
        this.err = err;
        this.skipConnectionCheck = skipConnectionCheck;
    }

    ExecutionProgress progress(boolean verbose) {
        return verbose
                ? new VerboseProgress(err, java.time.Clock.systemDefaultZone())
                : ExecutionProgress.NONE;
    }

    void fail(OperationException exception) {
        exitCode = exception.exitCode();
        err.println("Falha [" + exception.code() + "]: " + exception.getMessage());
        if (exitCode == 3 || exitCode == 5) {
            return;
        }
        err.println(
                "Revise a configuração ou consulte help. Nenhuma conclusão de envio deve ser"
                        + " inferida desta falha.");
    }
}
