package br.ufrn.sti.je.application.model;

/** Fase de uma execução; fases terminais permitem iniciar outro ciclo. */
public enum RunPhase {
    /** Extração e preparação dos lotes em andamento. */
    PREPARING,
    /** Lotes preparados para o envio. */
    READY,
    /** Envio em andamento. */
    RUNNING,
    /** Envio pausado com trabalho pendente. */
    PAUSED,
    /** Resultado de envio exige reconciliação. */
    UNCERTAIN,
    /** Lote rejeitado pelo destino. */
    REJECTED,
    /** Envio concluído. */
    COMPLETED,
    /** Simulação concluída sem envio. */
    SIMULATED,
    /** Validação local encontrou registros inválidos. */
    INVALID,
    /** Extração interrompida por falha. */
    EXTRACTION_FAILED,
    /** Execução encerrada explicitamente. */
    CLOSED;

    /**
     * Indica se a fase libera a execução de um novo ciclo.
     *
     * @return se a fase permite iniciar um novo ciclo
     */
    public boolean terminal() {
        return this == COMPLETED
                || this == SIMULATED
                || this == INVALID
                || this == EXTRACTION_FAILED
                || this == CLOSED;
    }
}
