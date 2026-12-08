package br.ufrn.sti.je.application.port.out;

import br.ufrn.sti.je.application.model.BatchDescriptor;
import br.ufrn.sti.je.application.model.RunManifest;
import br.ufrn.sti.je.domain.model.AcademicRecord;
import br.ufrn.sti.je.domain.model.Endpoint;
import java.util.List;

/**
 * Persistência das execuções e dos lotes preparados.
 *
 * <p>O chamador deve manter a exclusão mútua durante operações relacionadas à mesma execução.
 */
public interface ExecutionStore {
    /** Posse da exclusão mútua; deve ser liberada pelo chamador. */
    interface Lease extends AutoCloseable {
        /** Libera os recursos associados ao lock. */
        @Override
        void close();
    }

    /**
     * Obtém exclusividade para operar o estado.
     *
     * @return posse exclusiva que deve ser fechada ao final da operação
     */
    Lease lock();

    /**
     * Lista as execuções disponíveis.
     *
     * @return manifestos de execução disponíveis
     */
    List<RunManifest> list();

    /**
     * Obtém o manifesto de uma execução.
     *
     * @param runId identificador da execução
     * @return manifesto persistido
     */
    RunManifest load(String runId);

    /**
     * Persiste o manifesto da execução.
     *
     * @param manifest estado da execução a persistir
     */
    void save(RunManifest manifest);

    /**
     * Persiste um lote preparado e retorna sua referência com impressão de integridade.
     *
     * @param runId identificador da execução
     * @param endpoint destino de todos os registros
     * @param index índice positivo do lote na execução
     * @param records registros do lote, entre 1 e 100
     * @return descritor do lote ainda pendente
     */
    BatchDescriptor prepare(
            String runId, Endpoint endpoint, int index, List<AcademicRecord> records);

    /** Grava evidência imutável de uma tentativa antes de confirmar o estado no manifesto. */
    default String errorResponse(String runId, BatchDescriptor batch, int status, String body) {
        throw new UnsupportedOperationException("Armazenamento sem suporte a evidências.");
    }

    /** Consulta a existência de um arquivo de lote, inclusive após interrupção da preparação. */
    default boolean batchExists(String runId, Endpoint endpoint, int index) {
        return false;
    }

    /**
     * Recupera os registros preparados e confere sua integridade.
     *
     * @param runId identificador da execução
     * @param batch descritor do lote
     * @return registros associados ao descritor
     */
    List<AcademicRecord> payload(String runId, BatchDescriptor batch);

    /**
     * Remove o conteúdo de lote já aceito e registrado de forma durável.
     *
     * @param runId execução à qual pertence o lote
     * @param batch lote aceito
     */
    default void discardPayload(String runId, BatchDescriptor batch) {}
}
