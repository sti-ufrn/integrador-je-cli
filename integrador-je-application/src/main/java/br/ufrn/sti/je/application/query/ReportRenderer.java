package br.ufrn.sti.je.application.query;

import br.ufrn.sti.je.application.model.BatchDescriptor;
import br.ufrn.sti.je.application.model.Notice;
import br.ufrn.sti.je.application.model.RunManifest;
import br.ufrn.sti.je.domain.model.Endpoint;

/** Formata uma visão de execução para leitura humana. */
public final class ReportRenderer {
    private final ExecutionReport report;
    private final String nextAction;

    /**
     * Prepara as contagens e orientações do mesmo estado da execução.
     *
     * @param run manifesto da execução
     */
    public ReportRenderer(RunManifest run) {
        report = ExecutionReport.from(run);
        nextAction = RecoveryGuidance.next(run);
    }

    /**
     * @return visão estruturada para o relatório JSON
     */
    public ExecutionReport report() {
        return report;
    }

    /**
     * Renderiza o relatório em Markdown.
     *
     * @return relatório formatado em Markdown
     */
    public String markdown() {
        StringBuilder text = new StringBuilder("# Relatório de execução — Integrador JE\n\n");
        text.append("Formato: ")
                .append(report.formatVersion())
                .append(" | Execução: ")
                .append(report.runId())
                .append(" | CLI: ")
                .append(report.cliVersion())
                .append("\n\n");
        text.append("Instituição: ")
                .append(report.identity().institution())
                .append(" | Ambiente: ")
                .append(report.identity().environment())
                .append("\n\n");
        text.append("Modo: ")
                .append(report.mode())
                .append(" | Resultado: ")
                .append(report.outcome())
                .append(" | Código de saída: ")
                .append(report.exitCode())
                .append("\n\n");
        text.append("Início (UTC): ")
                .append(report.started())
                .append(" | Fim/última atualização (UTC): ")
                .append(report.updated())
                .append(" | Duração observada: ")
                .append(report.durationSeconds())
                .append(" s\n\n");
        text.append(
                        "| Endpoint | Lidos | Aceitos JE | Rej. local | Rej. JE | Pendentes |"
                                + " Incertos | Tentativas de lote |\n")
                .append("| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |\n");
        for (Endpoint endpoint : Endpoint.values()) {
            var counts = report.counts().get(endpoint);
            text.append("| ")
                    .append(endpoint == Endpoint.STUDENTS ? "Estudantes" : "Matrículas")
                    .append(" | ")
                    .append(counts.read())
                    .append(" | ")
                    .append(counts.accepted())
                    .append(" | ")
                    .append(counts.rejectedLocal())
                    .append(" | ")
                    .append(counts.rejectedJe())
                    .append(" | ")
                    .append(counts.pending())
                    .append(" | ")
                    .append(counts.uncertain())
                    .append(" | ")
                    .append(counts.attempts())
                    .append(" |\n");
        }
        dependencies(text);
        validation(text);
        diagnostics(text);
        text.append("\n## Ocorrências\n\n");
        if (report.notices().isEmpty()) {
            text.append("Nenhuma ocorrência registrada.\n");
        }
        for (Notice notice : report.notices()) {
            text.append("- ")
                    .append(notice.reference())
                    .append(" [")
                    .append(notice.code())
                    .append("]: ")
                    .append(notice.message())
                    .append(" ")
                    .append(notice.action())
                    .append('\n');
        }
        text.append("\n## Próxima ação\n\n").append(nextAction).append("\n\n## Evidências\n\n");
        report.cutoffs()
                .forEach(
                        (endpoint, cutoff) ->
                                text.append("- Corte ")
                                        .append(endpoint.path())
                                        .append(" (UTC): ")
                                        .append(cutoff)
                                        .append('\n'));
        for (Endpoint endpoint : Endpoint.values()) {
            text.append("- Consulta ")
                    .append(endpoint.path())
                    .append(" SHA-256: ")
                    .append(report.queryHashes().getOrDefault(endpoint, "não disponível"))
                    .append('\n');
        }
        for (BatchDescriptor batch : report.batches()) {
            text.append("- Lote ")
                    .append(batch.id())
                    .append(": ")
                    .append(batch.state())
                    .append("; registros: ")
                    .append(batch.count())
                    .append("; SHA-256: ")
                    .append(batch.sha256())
                    .append('\n');
        }
        return text.toString();
    }

    private void diagnostics(StringBuilder text) {
        for (var batch : report.batches()) {
            for (var receipt : batch.receipts()) {
                if (receipt.evidence() != null) {
                    text.append("\n- ")
                            .append(batch.id())
                            .append(" · tentativa ")
                            .append(receipt.attempt())
                            .append(" · HTTP ")
                            .append(receipt.httpStatus())
                            .append(" · ")
                            .append(receipt.received())
                            .append(" · ")
                            .append(receipt.millis())
                            .append(" ms · arquivo privado ")
                            .append(receipt.evidence())
                            .append('\n');
                }
                for (var error : receipt.errors()) {
                    text.append("  - ")
                            .append(error.location())
                            .append(" · ")
                            .append(error.field())
                            .append(" · ")
                            .append(literal(error.reason()));
                    if (error.reference() != null) {
                        text.append(" · referência ").append(literal(error.reference()));
                    }
                    text.append('\n');
                }
            }
        }
    }

    private static String literal(String value) {
        return value.replaceAll("[\\p{Cc}\\p{Cf}]", " ")
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("[", "\\[")
                .replace("]", "\\]");
    }

    private void dependencies(StringBuilder text) {
        long blocked =
                report.batches().stream()
                        .filter(
                                batch ->
                                        batch.state()
                                                == br.ufrn.sti.je.application.model.BatchState
                                                        .BLOCKED)
                        .mapToLong(BatchDescriptor::count)
                        .sum();
        if (blocked > 0) {
            text.append("\nMatrículas pendentes aguardando aceite do estudante: ")
                    .append(blocked)
                    .append(".\n");
        }
    }

    private void validation(StringBuilder text) {
        var summary = report.validation();
        if (summary == null || summary.errorsByField().isEmpty()) {
            return;
        }
        text.append("\nEstudantes distintos com erro no cadastro (CPF válido): ")
                .append(summary.distinctStudents())
                .append(". Com erro em sexo e dataAtualizacaoCadastro: ")
                .append(summary.sexAndUpdate())
                .append(". Registros sem CPF válido para agrupar: ")
                .append(summary.unidentifiedStudents())
                .append(".\n\nErros locais por campo:\n\n");
        new java.util.TreeMap<>(summary.errorsByField())
                .forEach(
                        (field, count) ->
                                text.append("- ")
                                        .append(field)
                                        .append(": ")
                                        .append(count)
                                        .append('\n'));
    }

    /**
     * Renderiza o relatório em texto legível.
     *
     * @return relatório em texto para o terminal
     */
    public String text() {
        StringBuilder text = new StringBuilder("Relatório de execução — Integrador JE\n");
        text.append("Execução: ")
                .append(report.runId())
                .append(" | CLI: ")
                .append(report.cliVersion())
                .append('\n');
        text.append("Instituição: ")
                .append(report.identity().institution())
                .append(" | Ambiente: ")
                .append(report.identity().environment())
                .append('\n');
        text.append("Modo: ")
                .append(report.mode())
                .append(" | Resultado: ")
                .append(report.outcome())
                .append(" | Saída: ")
                .append(report.exitCode())
                .append('\n');
        text.append("Início (UTC): ")
                .append(report.started())
                .append(" | Atualização (UTC): ")
                .append(report.updated())
                .append('\n');
        if (report.incremental()) {
            text.append("Cortes de origem (UTC): ").append(report.cutoffs()).append('\n');
        }
        for (Endpoint endpoint : Endpoint.values()) {
            var counts = report.counts().get(endpoint);
            text.append('\n')
                    .append(endpoint == Endpoint.STUDENTS ? "Estudantes" : "Matrículas")
                    .append(": ")
                    .append(counts.read())
                    .append(" lidos, ")
                    .append(counts.accepted())
                    .append(" aceitos, ")
                    .append(counts.rejectedLocal())
                    .append(" rejeitados localmente, ")
                    .append(counts.rejectedJe())
                    .append(" rejeitados pelo JE, ")
                    .append(counts.pending())
                    .append(" pendentes, ")
                    .append(counts.uncertain())
                    .append(" incertos.\n");
        }
        dependencies(text);
        validation(text);
        diagnostics(text);
        text.append("\nOcorrências:\n");
        if (report.notices().isEmpty()) {
            text.append("- Nenhuma.\n");
        }
        for (Notice notice : report.notices()) {
            text.append("- ")
                    .append(notice.reference())
                    .append(" [")
                    .append(notice.code())
                    .append("]: ")
                    .append(notice.message())
                    .append(" ")
                    .append(notice.action())
                    .append('\n');
        }
        return text.append("\nPróxima ação: ").append(nextAction).append('\n').toString();
    }
}
