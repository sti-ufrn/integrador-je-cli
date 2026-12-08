package br.ufrn.sti.je.cli;

import br.ufrn.sti.je.adapter.out.state.FileExecutionStore;
import br.ufrn.sti.je.application.model.ExecutionProgress;
import br.ufrn.sti.je.application.model.OperationException;
import br.ufrn.sti.je.application.model.RunManifest;
import br.ufrn.sti.je.application.query.ReportRenderer;
import br.ufrn.sti.je.cli.config.ComponentFactory;
import java.util.Set;
import org.springframework.shell.core.command.annotation.Command;
import org.springframework.shell.core.command.annotation.Option;
import org.springframework.stereotype.Component;

/** Comandos do terminal para validação, envio, consulta e recuperação de execuções. */
@Component
public final class CliCommands {
    private final ComponentFactory factory;
    private final ConsoleIO io;

    CliCommands(ComponentFactory factory, ConsoleIO io) {
        this.factory = factory;
        this.io = io;
    }

    /**
     * Valida configuração e consultas, verificando conexões quando solicitado.
     *
     * @param connectSource verifica a conexão com o banco de origem
     * @param authenticate verifica a autenticação no JE
     * @param verbose apresenta o progresso no fluxo de diagnóstico
     */
    @Command(
            name = "validate",
            description = "Validar configuração e consultas; conexões somente quando solicitadas.",
            help = HelpText.TEXT)
    public void validate(
            @Option(longName = "connect-source", defaultValue = "false") boolean connectSource,
            @Option(longName = "authenticate", defaultValue = "false") boolean authenticate,
            @Option(longName = "verbose", defaultValue = "false") boolean verbose) {
        var progress = io.progress(verbose);
        factory.settings();
        progress.stage(ExecutionProgress.Stage.CONFIGURED);
        var source = factory.source();
        if (connectSource) {
            progress.stage(ExecutionProgress.Stage.SOURCE_CHECK);
            source.validateConnection();
            progress.stage(ExecutionProgress.Stage.SOURCE_READY);
        }
        if (authenticate) {
            try (var destination = factory.destination(progress)) {
                destination.authenticate();
            }
        }
        io.out.println(
                "Configuração e arquivos SQL válidos. Aliases e regras dos registros serão"
                        + " verificados na extração.");
        io.out.println(
                "Conexão da origem: "
                        + (connectSource ? "confirmada" : "não executada")
                        + ". Autenticação JE: "
                        + (authenticate ? "confirmada" : "não executada")
                        + ".");
    }

    /**
     * Prepara e executa um ciclo ou uma simulação.
     *
     * @param dryRun valida e prepara os lotes sem enviá-los
     * @param format formato do relatório apresentado
     * @param parallelism limite de lotes simultâneos
     * @param interval intervalo global entre envios
     * @param verbose apresenta o progresso no fluxo de diagnóstico
     */
    @Command(
            name = "run",
            description = "Executar extração, validação e envio, ou somente simular.",
            help = HelpText.TEXT)
    public void run(
            @Option(longName = "dry-run", defaultValue = "false") boolean dryRun,
            @Option(longName = "format", defaultValue = "text") String format,
            @Option(longName = "parallelism", defaultValue = "1") String parallelism,
            @Option(longName = "batch-interval") String interval,
            @Option(longName = "verbose", defaultValue = "false") boolean verbose) {
        validateFormat(format);
        var settings = factory.settings().withDelivery(parallelism, interval);
        var progress = io.progress(verbose);
        progress.stage(ExecutionProgress.Stage.CONFIGURED);
        var source = factory.source();
        try (var destination = dryRun ? null : factory.destination(progress)) {
            checkConnections(true, !dryRun);
            var store = factory.store();
            RunManifest run =
                    factory.service(source, destination, store, settings).run(dryRun, progress);
            print(run, store, format);
            io.exitCode = run.exitCode();
        }
    }

    /**
     * Retoma os lotes elegíveis de uma execução existente.
     *
     * @param runId identificador da execução
     * @param format formato do relatório apresentado
     * @param parallelism limite de lotes simultâneos
     * @param interval intervalo global entre envios
     * @param verbose apresenta o progresso no fluxo de diagnóstico
     */
    @Command(
            name = "resume",
            description = "Retomar uma execução; ciclos incrementais releem a origem.",
            help = HelpText.TEXT)
    public void resume(
            @Option(longName = "run-id", required = true) String runId,
            @Option(longName = "format", defaultValue = "text") String format,
            @Option(longName = "parallelism", defaultValue = "1") String parallelism,
            @Option(longName = "batch-interval") String interval,
            @Option(longName = "verbose", defaultValue = "false") boolean verbose) {
        validateFormat(format);
        var settings = factory.settings().withDelivery(parallelism, interval);
        var progress = io.progress(verbose);
        var identity = settings.identity();
        var store = factory.store();
        var previous = store.load(runId);
        if (!identity.contract().equals(previous.identity().contract())) {
            throw new OperationException(
                    "CONTRACT_MISMATCH",
                    "A execução usa outro contrato. Concilie as pendências antes de iniciar nova"
                            + " carga.\n"
                            + "./integrador-je report --run-id "
                            + previous.id(),
                    2);
        }
        progress.stage(ExecutionProgress.Stage.CONFIGURED);
        try (var destination = factory.destination(progress)) {
            var source = previous.syncState() == null ? null : factory.source();
            checkConnections(source != null, true);
            RunManifest run =
                    factory.service(source, destination, store, settings).resume(runId, progress);
            print(run, store, format);
            io.exitCode = run.exitCode();
        }
    }

    /**
     * Consulta uma execução e recompõe seus relatórios derivados.
     *
     * @param runId identificador da execução
     * @param format formato do relatório apresentado
     */
    @Command(
            name = "report",
            description = "Apresentar relatório persistido sem acessar origem ou JE.",
            help = HelpText.TEXT)
    public void report(
            @Option(longName = "run-id", required = true) String runId,
            @Option(longName = "format", defaultValue = "text") String format) {
        validateFormat(format);
        var store = factory.store();
        try (var _ = store.lock()) {
            RunManifest run = store.load(runId);
            store.refreshReports(run);
            print(run, store, format);
        }
    }

    /**
     * Registra uma decisão de reconciliação de lote incerto.
     *
     * @param runId identificador da execução
     * @param batchId identificador do lote
     * @param decision decisão baseada em conferência externa
     * @param operator referência de quem efetuou a conferência
     * @param evidence referência da evidência utilizada
     */
    @Command(
            name = "resolve",
            description = "Registrar reconciliação de lote incerto, sem transmitir.",
            help = HelpText.TEXT)
    public void resolve(
            @Option(longName = "run-id", required = true) String runId,
            @Option(longName = "batch-id", required = true) String batchId,
            @Option(longName = "decision", required = true) String decision,
            @Option(longName = "operator", required = true) String operator,
            @Option(longName = "evidence", required = true) String evidence) {
        factory.settings();
        var store = factory.store();
        RunManifest run =
                factory.service(null, null, store)
                        .resolve(runId, batchId, decision, operator, evidence);
        print(run, store, "text");
    }

    /**
     * Encerra uma execução pendente, sem resolver resultados incertos.
     *
     * @param runId identificador da execução
     * @param reason motivo sanitizado do encerramento
     */
    @Command(
            name = "close",
            description = "Encerrar execução, sem contornar resultados incertos.",
            help = HelpText.TEXT)
    public void close(
            @Option(longName = "run-id", required = true) String runId,
            @Option(longName = "reason", required = true) String reason) {
        factory.settings();
        var store = factory.store();
        RunManifest run = factory.service(null, null, store).close(runId, reason);
        print(run, store, "text");
    }

    private void checkConnections(boolean source, boolean destination) {
        if (io.skipConnectionCheck) {
            return;
        }
        int code = factory.checkConnections(source, destination, io.err);
        if (code != 0) {
            throw new OperationException(
                    "CONNECTION_CHECK",
                    "Operação interrompida na verificação de conexão. Para tentar mesmo assim, use"
                            + " --skip-conn-check.",
                    code);
        }
    }

    private void print(RunManifest run, FileExecutionStore store, String format) {
        String report =
                switch (format) {
                    case "json" -> store.reportJson(run);
                    case "markdown" -> new ReportRenderer(run).markdown();
                    default -> new ReportRenderer(run).text();
                };
        io.out.println(report);
        if (!format.equals("json")) {
            io.out.println("Relatório completo: " + store.reportPath(run.id()));
            io.out.println(
                    "Pendências (CSV): "
                            + store.reportPath(run.id()).resolveSibling("pending.csv"));
        }
    }

    private static void validateFormat(String format) {
        if (!Set.of("text", "markdown", "json").contains(format)) {
            throw new OperationException("FORMAT", "Formato deve ser text, markdown ou json.", 2);
        }
    }
}
