package br.ufrn.sti.je.application.model;

/**
 * Ocorrência sanitizada e orientação registrada na execução.
 *
 * @param reference referência do lote ou da operação
 * @param code código da ocorrência
 * @param message descrição sem valores sensíveis
 * @param action orientação para tratamento
 * @param fields campos apontados na validação, sem valores
 * @param retryAfter instante mínimo para retomada, se indicado pelo JE
 */
public record Notice(
        String reference,
        String code,
        String message,
        String action,
        java.util.List<String> fields,
        java.time.Instant retryAfter) {
    public Notice {
        fields = fields == null ? java.util.List.of() : java.util.List.copyOf(fields);
    }

    /** Ocorrência sem prazo de retomada informado pelo JE. */
    public Notice(
            String reference,
            String code,
            String message,
            String action,
            java.util.List<String> fields) {
        this(reference, code, message, action, fields, null);
    }

    /** Ocorrência sem indicação estruturada de campos. */
    public Notice(String reference, String code, String message, String action) {
        this(reference, code, message, action, java.util.List.of());
    }
}
