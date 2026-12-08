package br.ufrn.sti.je.application.model;

import java.util.List;

/**
 * Resultado interpretado de uma tentativa de entrega.
 *
 * @param state classificação do lote
 * @param httpStatus status recebido, ou zero quando não houve resposta HTTP
 * @param notices ocorrências sanitizadas para diagnóstico
 * @param errors detalhes de validação reconhecidos
 * @param errorBody texto exclusivo da evidência privada, sem segredos, ou nulo
 */
public record DeliveryResult(
        BatchState state,
        int httpStatus,
        List<Notice> notices,
        List<FieldError> errors,
        String errorBody) {
    public DeliveryResult(BatchState state, int httpStatus, List<Notice> notices) {
        this(state, httpStatus, notices, List.of(), null);
    }

    @Override
    public String toString() {
        return "DeliveryResult[" + state + ", HTTP " + httpStatus + "]";
    }

    public DeliveryResult {
        notices = List.copyOf(notices);
        errors = List.copyOf(errors);
    }
}
