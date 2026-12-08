package br.ufrn.sti.je.application.command;

import br.ufrn.sti.je.application.model.BatchDescriptor;
import br.ufrn.sti.je.application.model.BatchState;
import br.ufrn.sti.je.application.model.ExecutionProgress;
import br.ufrn.sti.je.application.model.Notice;
import br.ufrn.sti.je.application.model.OperationException;
import br.ufrn.sti.je.application.model.RunManifest;
import br.ufrn.sti.je.application.model.RunPhase;
import br.ufrn.sti.je.application.model.RunSettings;
import br.ufrn.sti.je.application.port.out.AcademicSource;
import br.ufrn.sti.je.application.port.out.ExecutionStore;
import br.ufrn.sti.je.application.port.out.JeDestination;
import br.ufrn.sti.je.application.query.RecoveryGuidance;
import br.ufrn.sti.je.domain.model.Endpoint;
import br.ufrn.sti.je.domain.validation.RecordValidator;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Orquestra a preparação, o envio e a recuperação de execuções.
 *
 * <p>Uma execução lê e valida o snapshot antes do primeiro envio. O estado de cada lote é
 * persistido antes e depois da chamada ao JE; lotes incertos permanecem disponíveis para
 * conferência externa.
 */
public final class IntegrationService {
    private final AcademicSource source;
    private final JeDestination destination;
    private final ExecutionStore store;
    private final RecordValidator validator;
    private final Clock clock;
    private final RunSettings settings;

    /**
     * Compõe os serviços utilizados nas operações solicitadas.
     *
     * @param source origem necessária em {@link #run(boolean)}
     * @param destination destino necessário para envios e retomadas
     * @param store persistência e exclusão mútua do estado
     * @param validator regras de validação local
     * @param clock relógio usado nos registros da execução
     * @param settings identidade e limites da execução
     */
    public IntegrationService(
            AcademicSource source,
            JeDestination destination,
            ExecutionStore store,
            RecordValidator validator,
            Clock clock,
            RunSettings settings) {
        this.source = source;
        this.destination = destination;
        this.store = store;
        this.validator = validator;
        this.clock = clock;
        this.settings = settings;
    }

    /**
     * Prepara uma nova execução sem emitir eventos de progresso.
     *
     * @param dryRun quando verdadeiro, valida e prepara sem enviar ao JE
     * @return estado final ou interrompido da execução
     */
    public RunManifest run(boolean dryRun) {
        return run(dryRun, ExecutionProgress.NONE);
    }

    /**
     * Prepara uma execução e informa seu progresso ao observador fornecido.
     *
     * @param dryRun quando verdadeiro, valida e prepara sem enviar ao JE
     * @param progress observador de eventos sem dados dos registros
     * @return estado final ou interrompido da execução
     */
    public RunManifest run(boolean dryRun, ExecutionProgress progress) {
        try (var _ = store.lock()) {
            var history = store.list();
            var openRuns = checkHistory(history, dryRun);
            if (source.incremental()) {
                return new IncrementalPreparation(source, store, validator, clock, settings)
                        .prepare(dryRun, progress, this::send, history);
            }
            String id = UUID.randomUUID().toString();
            RunManifest run =
                    new RunManifest(
                            id,
                            settings.identity(),
                            settings.cliVersion(),
                            dryRun,
                            clock.instant(),
                            clock.instant(),
                            RunPhase.PREPARING,
                            List.of(),
                            Map.of(),
                            Map.of(),
                            source.fingerprints(),
                            List.of(),
                            List.of());
            persist(run);
            Preparation preparation = new Preparation(store, validator, id, settings.batchSize());
            progress.stage(ExecutionProgress.Stage.EXTRACTING);
            try {
                source.extract(preparation::accept);
                preparation.finish();
            } catch (OperationException exception) {
                progress.stage(ExecutionProgress.Stage.EXTRACTION_FAILED);
                run = preparation.apply(run, clock.instant());
                run =
                        run.note(
                                new Notice(
                                        "origem",
                                        exception.code(),
                                        exception.getMessage(),
                                        "Verificar a origem e iniciar nova execução."),
                                clock.instant());
                return persist(
                        run.update(RunPhase.EXTRACTION_FAILED, run.batches(), clock.instant()));
            }
            run = preparation.apply(run, clock.instant());
            reportExtraction(run, progress);
            if (!openRuns.isEmpty()) {
                run =
                        run.note(
                                new Notice(
                                        "execução",
                                        "PREVIOUS_OPEN_RUNS",
                                        "Execuções anteriores preservadas em aberto: "
                                                + String.join(", ", openRuns)
                                                + ".",
                                        "A nova seleção pode repetir registros já recebidos pelo"
                                                + " JE."),
                                clock.instant());
            }
            if (!run.localRejected().isEmpty() && !run.partialHomologation()) {
                progress.stage(ExecutionProgress.Stage.INVALID);
                return persist(run.update(RunPhase.INVALID, run.batches(), clock.instant()));
            }
            if (dryRun) {
                progress.stage(ExecutionProgress.Stage.SIMULATED);
                return persist(run.update(RunPhase.SIMULATED, run.batches(), clock.instant()));
            }
            run = persist(run.update(RunPhase.READY, run.batches(), clock.instant()));
            return send(run, progress);
        }
    }

    /**
     * Retoma os lotes preparados elegíveis após uma interrupção.
     *
     * @param runId identificador da execução preparada
     * @return estado resultante da retomada
     */
    public RunManifest resume(String runId) {
        return resume(runId, ExecutionProgress.NONE);
    }

    /**
     * Retoma uma execução com eventos de progresso e preserva o resultado dos lotes incertos.
     *
     * @param runId identificador da execução preparada
     * @param progress observador de eventos sem dados dos registros
     * @return estado resultante da retomada
     */
    public RunManifest resume(String runId, ExecutionProgress progress) {
        try (var _ = store.lock()) {
            RunManifest run = store.load(runId);
            requireContext(run);
            if (run.dryRun() || run.phase().terminal() || run.phase() == RunPhase.PREPARING) {
                throw failure(
                        "NOT_RESUMABLE",
                        "Retomada não permitida. " + RecoveryGuidance.next(run),
                        3);
            }
            var history = store.list();
            checkHistory(history, false);
            if (run.syncState() != null) {
                if (source == null) {
                    throw failure(
                            "SOURCE_CONFIG", "Confira a origem e as consultas incrementais.", 2);
                }
                new IncrementalPreparation(source, store, validator, clock, settings)
                        .requireLatest(run, history);
            }
            run = recover(run);
            requireResumable(run);
            progress.stage(ExecutionProgress.Stage.RESUMING);
            return new BatchDelivery(store, destination, clock, settings.delivery())
                    .resume(run, progress);
        }
    }

    private static void reportExtraction(RunManifest run, ExecutionProgress progress) {
        for (Endpoint endpoint : Endpoint.values()) {
            progress.extracted(
                    endpoint,
                    run.read().getOrDefault(endpoint, 0L),
                    run.localRejected().getOrDefault(endpoint, 0L));
        }
    }

    private RunManifest send(RunManifest run, ExecutionProgress progress) {
        return new BatchDelivery(store, destination, clock, settings.delivery())
                .send(run, progress);
    }

    private RunManifest recover(RunManifest run) {
        if (run.batches().stream().noneMatch(batch -> batch.state() == BatchState.IN_FLIGHT)) {
            return run;
        }
        List<BatchDescriptor> batches =
                run.batches().stream()
                        .map(
                                batch ->
                                        batch.state() == BatchState.IN_FLIGHT
                                                ? batch.transition(BatchState.UNCERTAIN)
                                                : batch)
                        .toList();
        return persist(run.update(RunPhase.UNCERTAIN, batches, clock.instant()));
    }

    private void checkRetryAfter(RunManifest run) {
        for (var notice : run.notices()) {
            if (notice.retryAfter() != null && clock.instant().isBefore(notice.retryAfter())) {
                throw failure(
                        "JE_RATE_LIMIT",
                        "O JE pediu para aguardar até " + notice.retryAfter() + ".",
                        4);
            }
        }
    }

    private void requireResumable(RunManifest run) {
        if (run.hasUnconfirmed() && !run.hasPendingWork()) {
            throw failure("UNCERTAIN", RecoveryGuidance.next(run), 5);
        }
        if (run.phase() == RunPhase.REJECTED) {
            throw failure("REJECTED", RecoveryGuidance.next(run), 3);
        }
    }

    private List<String> checkHistory(List<RunManifest> history, boolean dryRun) {
        var open = new java.util.ArrayList<String>();
        for (RunManifest previous : history) {
            if (previous.dryRun() || previous.phase().terminal()) {
                continue;
            }
            requireContext(previous);
            if (!dryRun) {
                checkRetryAfter(previous);
            }
            open.add(previous.id());
        }
        return open;
    }

    private void requireContext(RunManifest run) {
        if (!run.identity().equals(settings.identity())) {
            throw failure(
                    "CONTEXT_MISMATCH",
                    "Instituição, ambiente, destino ou contrato divergem da execução original.",
                    2);
        }
    }

    private RunManifest persist(RunManifest run) {
        store.save(run);
        return run;
    }

    private static OperationException failure(String code, String message, int exit) {
        return new OperationException(code, message, exit);
    }
}
