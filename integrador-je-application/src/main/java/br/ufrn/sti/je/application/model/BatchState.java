package br.ufrn.sti.je.application.model;

/** Estado persistido de um lote ao longo do envio. */
public enum BatchState {
    /** Preparado e aguardando envio. */
    PENDING,
    /** Matrículas sem aceite do estudante na execução, ainda sem envio. */
    BLOCKED,
    /** Envio iniciado, ainda sem resultado persistido. */
    IN_FLIGHT,
    /** Aceitação confirmada pela resposta interpretada do JE. */
    ACCEPTED,
    /** Rejeição de validação atribuída ao lote. */
    REJECTED,
    /** Resultado inconclusivo, exigindo conferência externa. */
    UNCERTAIN
}
