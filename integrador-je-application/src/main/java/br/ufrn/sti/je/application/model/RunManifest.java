package br.ufrn.sti.je.application.model;

import br.ufrn.sti.je.domain.model.Endpoint;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Estado persistido de uma execução e referências aos lotes preparados.
 *
 * <p>As coleções são copiadas na construção. Alterações produzem um novo manifesto e dependem da
 * persistência pelo chamador para sobreviver a uma interrupção.
 *
 * @param id identificador da execução
 * @param identity contexto institucional e de destino
 * @param cliVersion versão do CLI utilizada
 * @param dryRun indica uma execução sem envio
 * @param started início da execução
 * @param updated última atualização do manifesto
 * @param phase fase atual
 * @param batches descritores dos lotes preparados
 * @param read quantidade lida por endpoint
 * @param localRejected quantidade rejeitada localmente por endpoint
 * @param queryHashes impressões das consultas por endpoint
 * @param notices ocorrências sanitizadas
 * @param resolutions decisões de reconciliação registradas
 * @param validation resumo da validação local, ausente em históricos anteriores à v5
 * @param syncState estado incremental associado à execução, quando configurado
 */
public record RunManifest(
        String id,
        RunIdentity identity,
        String cliVersion,
        boolean dryRun,
        Instant started,
        Instant updated,
        RunPhase phase,
        List<BatchDescriptor> batches,
        Map<Endpoint, Long> read,
        Map<Endpoint, Long> localRejected,
        Map<Endpoint, String> queryHashes,
        List<Notice> notices,
        List<Resolution> resolutions,
        ValidationSummary validation,
        SyncState syncState) {
    public RunManifest {
        batches = List.copyOf(batches);
        read = Map.copyOf(read);
        localRejected = Map.copyOf(localRejected);
        queryHashes = Map.copyOf(queryHashes);
        notices = List.copyOf(notices);
        resolutions = List.copyOf(resolutions);
    }

    /**
     * Constrói manifesto compatível com execuções anteriores ao controle incremental.
     *
     * @param id identificador da execução
     * @param identity contexto institucional e de destino
     * @param cliVersion versão utilizada
     * @param dryRun indica execução sem envio
     * @param started início da execução
     * @param updated última atualização
     * @param phase fase atual
     * @param batches lotes preparados
     * @param read quantidades lidas
     * @param localRejected quantidades rejeitadas localmente
     * @param queryHashes impressões das consultas
     * @param notices ocorrências
     * @param resolutions decisões de conciliação
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public RunManifest(
            String id,
            RunIdentity identity,
            String cliVersion,
            boolean dryRun,
            Instant started,
            Instant updated,
            RunPhase phase,
            List<BatchDescriptor> batches,
            Map<Endpoint, Long> read,
            Map<Endpoint, Long> localRejected,
            Map<Endpoint, String> queryHashes,
            List<Notice> notices,
            List<Resolution> resolutions) {
        this(
                id,
                identity,
                cliVersion,
                dryRun,
                started,
                updated,
                phase,
                batches,
                read,
                localRejected,
                queryHashes,
                notices,
                resolutions,
                null,
                null);
    }

    /**
     * Associa o estado incremental a esta execução.
     *
     * @param state estado incremental
     * @return manifesto atualizado
     */
    public RunManifest synchronizedWith(SyncState state) {
        return new RunManifest(
                id,
                identity,
                cliVersion,
                dryRun,
                started,
                updated,
                phase,
                batches,
                read,
                localRejected,
                queryHashes,
                notices,
                resolutions,
                validation,
                state);
    }

    /**
     * Produz uma atualização da fase e dos lotes.
     *
     * @param next nova fase
     * @param nextBatches descritores atualizados
     * @param now instante da atualização
     * @return novo manifesto
     */
    public RunManifest update(RunPhase next, List<BatchDescriptor> nextBatches, Instant now) {
        return new RunManifest(
                id,
                identity,
                cliVersion,
                dryRun,
                started,
                now,
                next,
                nextBatches,
                read,
                localRejected,
                queryHashes,
                notices,
                resolutions,
                validation,
                syncState);
    }

    /** Atualiza um lote preservando sua posição no manifesto. */
    public RunManifest replace(BatchDescriptor replacement, RunPhase next, Instant now) {
        var updatedBatches = new java.util.ArrayList<>(batches);
        for (int i = 0; i < updatedBatches.size(); i++) {
            if (updatedBatches.get(i).id().equals(replacement.id())) {
                updatedBatches.set(i, replacement);
                return update(next, updatedBatches, now);
            }
        }
        throw new IllegalArgumentException("Lote ausente no manifesto.");
    }

    /**
     * Adiciona ao manifesto o resultado da preparação do snapshot.
     *
     * @param prepared lotes preparados
     * @param counts contagens de registros lidos
     * @param rejected contagens de rejeições locais
     * @param summary contagens de validação local
     * @param issues ocorrências da preparação
     * @param now instante da atualização
     * @return novo manifesto
     */
    public RunManifest preparation(
            List<BatchDescriptor> prepared,
            Map<Endpoint, Long> counts,
            Map<Endpoint, Long> rejected,
            List<Notice> issues,
            ValidationSummary summary,
            Instant now) {
        return new RunManifest(
                id,
                identity,
                cliVersion,
                dryRun,
                started,
                now,
                phase,
                prepared,
                counts,
                rejected,
                queryHashes,
                issues,
                resolutions,
                summary,
                syncState);
    }

    /**
     * Acrescenta uma ocorrência ao histórico da execução.
     *
     * @param notice ocorrência a registrar
     * @param now instante da atualização
     * @return novo manifesto com a ocorrência
     */
    public RunManifest note(Notice notice, Instant now) {
        var next = new java.util.ArrayList<>(notices);
        next.add(notice);
        return new RunManifest(
                id,
                identity,
                cliVersion,
                dryRun,
                started,
                now,
                phase,
                batches,
                read,
                localRejected,
                queryHashes,
                next,
                resolutions,
                validation,
                syncState);
    }

    /**
     * Registra uma decisão de reconciliação.
     *
     * @param resolution decisão de reconciliação
     * @param now instante da atualização
     * @return novo manifesto com a decisão
     */
    public RunManifest resolved(Resolution resolution, Instant now) {
        var next = new java.util.ArrayList<>(resolutions);
        next.add(resolution);
        return new RunManifest(
                id,
                identity,
                cliVersion,
                dryRun,
                started,
                now,
                phase,
                batches,
                read,
                localRejected,
                queryHashes,
                notices,
                next,
                validation,
                syncState);
    }

    /** Identifica a carga completa na homologação do MEC. */
    public boolean fullHomologation() {
        return syncState == null && identity.mecHomologation();
    }

    /** Permite seguir apenas com matrículas sem tentativa, preservando lotes incertos. */
    public boolean canContinueEnrollments() {
        if (dryRun
                || !fullHomologation()
                || (phase != RunPhase.UNCERTAIN && phase != RunPhase.RUNNING)) {
            return false;
        }
        var students = batches.stream().filter(b -> b.endpoint() == Endpoint.STUDENTS).toList();
        return !students.isEmpty()
                && students.stream().allMatch(b -> b.state() == BatchState.ACCEPTED)
                && batches.stream().anyMatch(b -> b.state() == BatchState.UNCERTAIN)
                && batches.stream().anyMatch(BatchDescriptor::untouchedEnrollment);
    }

    /** Indica que a seleção contém ocorrências locais e lotes válidos para homologação. */
    public boolean partialHomologation() {
        return fullHomologation() && !batches.isEmpty() && !localRejected.isEmpty();
    }

    /**
     * Determina o código de saída a partir do estado da execução.
     *
     * @return código de saída correspondente à fase e ao estado dos lotes
     */
    public int exitCode() {
        return switch (phase) {
            case COMPLETED, SIMULATED, CLOSED -> 0;
            case INVALID, REJECTED -> 3;
            case UNCERTAIN -> 5;
            case RUNNING ->
                    batches.stream()
                                    .anyMatch(
                                            batch ->
                                                    batch.state() == BatchState.IN_FLIGHT
                                                            || batch.state()
                                                                    == BatchState.UNCERTAIN)
                            ? 5
                            : 4;
            default -> 4;
        };
    }
}
