package br.ufrn.sti.je.application.model;

import br.ufrn.sti.je.domain.model.Endpoint;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Corte e pendências persistentes de uma origem e destino.
 *
 * @param formatVersion versão do formato persistido
 * @param identity instituição, ambiente e destino
 * @param sourceFingerprint identificação não reversível da fonte
 * @param queryHashes impressões das consultas configuradas
 * @param cutoffs limites confirmados por endpoint
 * @param pending referências de origem ainda não aceitas
 * @param executionId execução associada à atualização mais recente
 * @param previousExecutionId execução incremental que antecedeu esta, se houver
 */
public record SyncState(
        int formatVersion,
        RunIdentity identity,
        String sourceFingerprint,
        Map<Endpoint, String> queryHashes,
        Map<Endpoint, Instant> cutoffs,
        Map<Endpoint, List<String>> pending,
        String executionId,
        String previousExecutionId) {
    public SyncState {
        if (formatVersion != 1 || identity == null || sourceFingerprint == null) {
            throw new IllegalArgumentException("Estado de sincronização inválido.");
        }
        queryHashes = Map.copyOf(queryHashes);
        cutoffs = Map.copyOf(cutoffs);
        Map<Endpoint, List<String>> copy = new EnumMap<>(Endpoint.class);
        pending.forEach((endpoint, values) -> copy.put(endpoint, List.copyOf(values)));
        pending = Map.copyOf(copy);
    }

    /**
     * Constrói estado inicial sem execução incremental anterior.
     *
     * @param formatVersion versão do formato
     * @param identity contexto institucional
     * @param sourceFingerprint impressão da fonte
     * @param queryHashes impressões das consultas
     * @param cutoffs cortes por endpoint
     * @param pending referências pendentes
     * @param executionId execução associada
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public SyncState(
            int formatVersion,
            RunIdentity identity,
            String sourceFingerprint,
            Map<Endpoint, String> queryHashes,
            Map<Endpoint, Instant> cutoffs,
            Map<Endpoint, List<String>> pending,
            String executionId) {
        this(
                formatVersion,
                identity,
                sourceFingerprint,
                queryHashes,
                cutoffs,
                pending,
                executionId,
                null);
    }
}
