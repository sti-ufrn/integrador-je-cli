package br.ufrn.sti.je.application.query;

import br.ufrn.sti.je.application.model.BatchState;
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
            case PREPARING -> close(run, "A extração ficou incompleta e não pode ser retomada.");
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
        if (run.canContinueEnrollments()) {
            return "Após o prazo de espera informado pelo JE, retome somente as matrículas"
                    + " nunca tentadas. Os lotes incertos permanecem sem confirmação.\n\n"
                    + "    ./integrador-je resume --run-id "
                    + run.id();
        }
        if (run.fullHomologation()) {
            return "Homologação do MEC. Confira o relatório e pending.csv. Uma nova carga relê a"
                    + " origem sem alterar este histórico e pode repetir registros. Para retomar"
                    + " ou encerrar esta execução, concilie seus lotes incertos. Para validar"
                    + " uma nova seleção, execute:\n\n"
                    + "    ./integrador-je run --dry-run";
        }
        var uncertain =
                run.batches().stream()
                        .filter(
                                batch ->
                                        batch.state() == BatchState.UNCERTAIN
                                                || batch.state() == BatchState.IN_FLIGHT)
                        .toList();
        if (!uncertain.isEmpty()) {
            StringBuilder text =
                    new StringBuilder(
                            "Resultado incerto. Não reenvie. Confirme com o JE o resultado de cada"
                                + " lote.\n"
                                + "Só então preencha as aspas com a decisão (accepted para aceito"
                                + " ou not-applied para não aplicado), a referência do operador e a"
                                + " evidência, sem dados pessoais.\n");
            for (var batch : uncertain) {
                text.append("\n    ./integrador-je resolve --run-id ")
                        .append(run.id())
                        .append(" --batch-id ")
                        .append(batch.id())
                        .append(" --decision \"\" --operator \"\" --evidence \"\"");
            }
            return text.toString();
        }
        if (run.syncState() != null) {
            return "Há pendências incrementais. Confira as ocorrências e corrija a causa."
                    + " Se esta for a execução mais recente e o envio estiver autorizado,"
                    + " releia as pendências na origem.\n\n    ./integrador-je resume --run-id "
                    + run.id();
        }
        if (run.phase() == RunPhase.REJECTED || onlyRejectionsRemain(run)) {
            return close(
                    run,
                    "O JE rejeitou um lote. A retomada não relê correções na origem."
                            + " Uma nova carga pode reenviar registros já aceitos.");
        }
        return "O envio ficou pendente. Confira as ocorrências e corrija a causa."
                + " Com autorização, retome os lotes preparados, sem reler a origem"
                + " nem reenviar os aceitos.\n\n    ./integrador-je resume --run-id "
                + run.id();
    }

    private static boolean onlyRejectionsRemain(RunManifest run) {
        return run.batches().stream().anyMatch(batch -> batch.state() == BatchState.REJECTED)
                && run.batches().stream()
                        .allMatch(
                                batch ->
                                        batch.state() == BatchState.REJECTED
                                                || batch.state() == BatchState.ACCEPTED);
    }

    private static String close(RunManifest run, String cause) {
        return cause
                + " Para encerrar definitivamente, preencha o motivo sem dados pessoais."
                + "\n\n    ./integrador-je close --run-id "
                + run.id()
                + " --reason \"\"\n\n"
                + VALIDATE;
    }
}
