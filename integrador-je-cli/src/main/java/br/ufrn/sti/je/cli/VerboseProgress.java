package br.ufrn.sti.je.cli;

import br.ufrn.sti.je.application.model.BatchDescriptor;
import br.ufrn.sti.je.application.model.BatchState;
import br.ufrn.sti.je.application.model.ExecutionProgress;
import br.ufrn.sti.je.domain.model.Endpoint;
import java.io.PrintStream;
import java.time.Clock;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

final class VerboseProgress implements ExecutionProgress {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final Map<Stage, String> STAGES =
            Map.of(
                    Stage.CONFIGURED, "Configuração validada.",
                    Stage.SOURCE_CHECK, "Conexão da origem: verificando acesso de leitura.",
                    Stage.SOURCE_READY, "Conexão da origem confirmada.",
                    Stage.EXTRACTING, "Extração e validação dos registros iniciadas.",
                    Stage.EXTRACTION_FAILED, "Extração interrompida; nenhum lote enviado.",
                    Stage.INVALID, "Validação local rejeitou registros; nenhum lote enviado.",
                    Stage.SIMULATED, "Simulação concluída; nenhum registro enviado ao JE.",
                    Stage.RESUMING, "Retomada dos lotes pendentes a partir do snapshot.",
                    Stage.COMPLETED, "Envio concluído; estado e relatórios gravados.");
    private final PrintStream err;
    private final Clock clock;

    VerboseProgress(PrintStream err, Clock clock) {
        this.err = err;
        this.clock = clock;
    }

    @Override
    public void stage(Stage stage) {
        write(STAGES.get(stage));
    }

    @Override
    public void extracted(Endpoint endpoint, long read, long rejected) {
        write(
                "Extração "
                        + endpoint.path()
                        + ": "
                        + read
                        + " lidos, "
                        + rejected
                        + " rejeitados localmente.");
    }

    @Override
    public void authenticating() {
        write("Autenticação JE: POST /api/recebimento/auth/login.");
    }

    @Override
    public void authenticated(int status, boolean accepted, long elapsedMillis) {
        write(
                "Autenticação JE: "
                        + http(status)
                        + ", "
                        + (accepted ? "confirmada" : "não confirmada")
                        + ", "
                        + elapsedMillis
                        + " ms.");
    }

    @Override
    public void sending(BatchDescriptor batch) {
        write(
                "Enviando lote "
                        + batch.id()
                        + ": POST /api/v1/recebimento/"
                        + batch.endpoint().path()
                        + ", "
                        + batch.count()
                        + " registros.");
    }

    @Override
    public void received(BatchDescriptor batch, BatchState state, int status, long elapsedMillis) {
        String result =
                switch (state) {
                    case ACCEPTED -> "aceito";
                    case REJECTED -> "rejeitado";
                    case PENDING -> "pendente";
                    case BLOCKED -> "aguardando aceite do estudante";
                    case IN_FLIGHT, UNCERTAIN -> "resultado incerto";
                };
        write(
                "Lote "
                        + batch.id()
                        + ": "
                        + http(status)
                        + ", "
                        + result
                        + ", "
                        + batch.count()
                        + " registros, "
                        + elapsedMillis
                        + " ms.");
    }

    private static String http(int status) {
        return status == 0 ? "sem resposta HTTP" : "HTTP " + status;
    }

    private void write(String message) {
        err.println("[" + LocalTime.now(clock).format(TIME) + "] [progresso] " + message);
        err.flush();
    }
}
