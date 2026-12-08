package br.ufrn.sti.je.application.model;

import br.ufrn.sti.je.domain.model.Endpoint;

/** Progresso operacional sem payloads, credenciais ou corpos de respostas. */
public interface ExecutionProgress {
    /** Observador que não produz saída. */
    ExecutionProgress NONE = new ExecutionProgress() {};

    /** Etapas gerais informadas durante a execução dos comandos. */
    enum Stage {
        /** Configuração carregada. */
        CONFIGURED,
        /** Verificação da origem iniciada. */
        SOURCE_CHECK,
        /** Origem disponível. */
        SOURCE_READY,
        /** Extração em andamento. */
        EXTRACTING,
        /** Extração interrompida por falha. */
        EXTRACTION_FAILED,
        /** Validação local encontrou registros inválidos. */
        INVALID,
        /** Simulação concluída. */
        SIMULATED,
        /** Retomada em andamento. */
        RESUMING,
        /** Execução concluída. */
        COMPLETED
    }

    /**
     * Informa a mudança de uma etapa geral.
     *
     * @param stage etapa iniciada, concluída ou interrompida
     */
    default void stage(Stage stage) {}

    /**
     * Informa as contagens apuradas na extração.
     *
     * @param endpoint destino dos registros extraídos
     * @param read quantidade lida
     * @param rejected quantidade rejeitada localmente
     */
    default void extracted(Endpoint endpoint, long read, long rejected) {}

    /** Informa que uma autenticação será tentada. */
    default void authenticating() {}

    /**
     * Informa o resultado sanitizado de uma autenticação.
     *
     * @param status status HTTP, ou zero se não houve resposta
     * @param accepted se foi obtido um token válido
     * @param elapsedMillis duração observada em milissegundos
     */
    default void authenticated(int status, boolean accepted, long elapsedMillis) {}

    /**
     * Informa o início do envio de um lote.
     *
     * @param batch lote cujo envio será iniciado
     */
    default void sending(BatchDescriptor batch) {}

    /**
     * Informa o resultado após a persistência do novo estado do lote.
     *
     * @param batch descritor do lote enviado
     * @param state classificação do resultado
     * @param status status HTTP, ou zero se não houve resposta
     * @param elapsedMillis duração observada em milissegundos
     */
    default void received(
            BatchDescriptor batch, BatchState state, int status, long elapsedMillis) {}
}
