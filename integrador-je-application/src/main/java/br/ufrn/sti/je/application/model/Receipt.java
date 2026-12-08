package br.ufrn.sti.je.application.model;

import java.time.Instant;
import java.util.List;

/** Resultado de uma tentativa, sem corpo bruto nem cabeçalhos. */
public record Receipt(
        int attempt,
        Instant received,
        long millis,
        int httpStatus,
        List<FieldError> errors,
        String evidence) {
    public Receipt {
        errors = List.copyOf(errors);
    }
}
