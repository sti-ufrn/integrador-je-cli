package br.ufrn.sti.je.application.model;

/** Diagnóstico do MEC. Posições começam em 1. Uma lista compacta não identifica o registro. */
public record FieldError(
        Integer position, String field, String reason, String reference, String location) {
    public FieldError(Integer position, String field, String reason, String reference) {
        this(
                position,
                field,
                reason,
                reference,
                position == null ? "posição não informada" : "posição " + position);
    }
}
