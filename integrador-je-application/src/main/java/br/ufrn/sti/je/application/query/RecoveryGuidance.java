package br.ufrn.sti.je.application.query;

import br.ufrn.sti.je.application.model.RunManifest;
import br.ufrn.sti.je.application.model.RunPhase;

/** Orienta o operador sem executar comandos nem presumir decisões de conciliação. */
public final class RecoveryGuidance {
    private static final String VALIDATE =
            "Confira as ocorrências, corrija a origem e repita a validação.\n\n"
                    + "    ./integrador-je run --dry-run";

    private RecoveryGuidance() {}

    /**
     * Indica a próxima ação de acordo com a fase e o resultado dos lotes.
     *
     * @param run execução consultada
     * @return orientação para o terminal e o relatório Markdown
     */
    public static String next(RunManifest run) {
        if (run.finishedWithHeldRecords()) {
            return "Confira os registros retidos em pending.csv e o relatório do lote indicado. "
                    + "Acompanhe a confirmação no chamado institucional.";
        }
        return switch (run.phase()) {
            case COMPLETED ->
                    run.partialHomologation()
                            ? "Envio da parte válida concluído. Confira pending.csv e corrija a"
                                    + " origem."
                            : "Envio concluído. Nenhuma recuperação necessária.";
            case CLOSED ->
                    "Execução encerrada. Antes de outro envio, confira os lotes já aceitos"
                            + " e valide a nova seleção.\n\n    ./integrador-je run --dry-run";
            case INVALID, EXTRACTION_FAILED -> "Nenhum registro foi enviado. " + VALIDATE;
            case SIMULATED -> simulation(run);
            case PREPARING -> "A extração ficou incompleta. " + VALIDATE;
            default -> pending(run);
        };
    }

    private static String simulation(RunManifest run) {
        String result = "Simulação concluída. Nenhum registro foi enviado. ";
        if (run.syncState() != null
                && run.syncState().pending().values().stream().anyMatch(ids -> !ids.isEmpty())) {
            return result + VALIDATE;
        }
        if (run.partialHomologation()) {
            result += "Apenas a parte válida está apta ao envio. Confira pending.csv. ";
        }
        return result
                + "Confira o relatório e o destino. Somente com autorização, releia"
                + " a origem e envie.\n\n    ./integrador-je run";
    }

    private static String pending(RunManifest run) {
        String uncertain =
                run.hasUnconfirmed()
                        ? "Resultado incerto. Anexe o relatório ao chamado e confirme o recebimento"
                                + " com o JE. "
                        : "";
        if (run.phase() != RunPhase.REJECTED && run.hasPendingWork()) {
            return uncertain
                    + "Após regularizar o acesso e respeitar o prazo do JE, retome os lotes"
                    + " elegíveis. Lotes incertos permanecem sem confirmação.\n\n"
                    + "    ./integrador-je resume --run-id "
                    + run.id();
        }
        return uncertain
                + "Consulte pending.csv. Para enviar correções, prepare uma nova seleção. "
                + "Uma carga completa pode repetir registros já aceitos.\n\n"
                + VALIDATE;
    }
}
