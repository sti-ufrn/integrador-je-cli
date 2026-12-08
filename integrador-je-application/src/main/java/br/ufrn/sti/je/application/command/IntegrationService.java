package br.ufrn.sti.je.application.command;

import br.ufrn.sti.je.application.model.BatchDescriptor;
import br.ufrn.sti.je.application.model.BatchState;
import br.ufrn.sti.je.application.model.ExecutionProgress;
import br.ufrn.sti.je.application.model.Notice;
import br.ufrn.sti.je.application.model.OperationException;
import br.ufrn.sti.je.application.model.Resolution;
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
 * persistido antes e depois da chamada ao JE; resultados incertos exigem reconciliação explícita.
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
            if (source.incremental()) {
                return new IncrementalPreparation(source, store, validator, clock, settings)
                        .prepare(dryRun, progress, this::send);
            }
            List<String> openRuns = checkHistory(dryRun);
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
                                        "HOMOLOGATION_OPEN_RUNS",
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
     * Retoma os lotes elegíveis; ciclos incrementais releem a origem.
     *
     * @param runId identificador da execução preparada
     * @return estado resultante da retomada
     */
    public RunManifest resume(String runId) {
        return resume(runId, ExecutionProgress.NONE);
    }

    /**
     * Retoma uma execução com eventos de progresso. Lotes incertos exigem conciliação; ciclos
     * antigos sem referências recuperáveis mantêm o comportamento anterior.
     *
     * @param runId identificador da execução preparada
     * @param progress observador de eventos sem dados dos registros
     * @return estado resultante da retomada
     */
    public RunManifest resume(String runId, ExecutionProgress progress) {
        try (var _ = store.lock()) {
            RunManifest run = recover(store.load(runId));
            requireContext(run);
            checkRetryAfter(run);
            if (run.syncState() != null) {
                if (run.phase() == RunPhase.COMPLETED || run.phase() == RunPhase.CLOSED) {
                    throw failure("NOT_RESUMABLE", "Execução encerrada sem pendências.", 3);
                }
                if (source == null) {
                    throw failure(
                            "SOURCE_CONFIG",
                            "A retomada incremental exige a origem e as consultas originais.",
                            2);
                }
                progress.stage(ExecutionProgress.Stage.RESUMING);
                return new IncrementalPreparation(source, store, validator, clock, settings)
                        .prepare(false, progress, this::send, runId);
            }
            if (run.canContinueEnrollments()) {
                progress.stage(ExecutionProgress.Stage.RESUMING);
                return new BatchDelivery(store, destination, clock, settings.delivery())
                        .continueEnrollments(run, progress);
            }
            requireResumable(run);
            progress.stage(ExecutionProgress.Stage.RESUMING);
            return send(run, progress);
        }
    }

    /**
     * Registra a conferência externa de um lote incerto, sem realizar envio.
     *
     * @param runId identificador da execução
     * @param batchId identificador do lote incerto
     * @param decision {@code accepted} ou {@code not-applied}, conforme a evidência disponível
     * @param operator referência do responsável pela conferência
     * @param evidence referência da evidência, sem dados pessoais ou credenciais
     * @return estado atualizado da execução
     */
    public RunManifest resolve(
            String runId, String batchId, String decision, String operator, String evidence) {
        requireReference(operator);
        requireReference(evidence);
        if (!decision.equals("accepted") && !decision.equals("not-applied")) {
            throw failure("RESOLUTION", "A decisão deve ser accepted ou not-applied.", 2);
        }
        try (var _ = store.lock()) {
            RunManifest run = recover(store.load(runId));
            requireContext(run);
            BatchDescriptor batch =
                    run.batches().stream()
                            .filter(item -> item.id().equals(batchId))
                            .findFirst()
                            .orElseThrow(
                                    () -> failure("BATCH_NOT_FOUND", "Lote não encontrado.", 2));
            if (batch.state() != BatchState.UNCERTAIN) {
                throw failure("NOT_UNCERTAIN", "Somente lote incerto admite reconciliação.", 2);
            }
            BatchState next =
                    decision.equals("accepted") ? BatchState.ACCEPTED : BatchState.PENDING;
            run = run.replace(batch.transition(next), RunPhase.PAUSED, clock.instant());
            if (run.batches().stream().anyMatch(item -> item.state() == BatchState.UNCERTAIN)) {
                run = run.update(RunPhase.UNCERTAIN, run.batches(), clock.instant());
            }
            run =
                    run.resolved(
                            new Resolution(
                                    batch.id(),
                                    batch.sha256(),
                                    decision,
                                    operator,
                                    evidence,
                                    clock.instant()),
                            clock.instant());
            return persist(run);
        }
    }

    /**
     * Encerra definitivamente um ciclo pendente, desde que não haja lotes incertos.
     *
     * @param runId identificador da execução
     * @param reason motivo do encerramento, sem dados pessoais ou credenciais
     * @return estado encerrado da execução
     */
    public RunManifest close(String runId, String reason) {
        requireReference(reason);
        try (var _ = store.lock()) {
            RunManifest run = recover(store.load(runId));
            requireContext(run);
            if (run.batches().stream().anyMatch(batch -> batch.state() == BatchState.UNCERTAIN)) {
                throw failure("UNCERTAIN", RecoveryGuidance.next(run), 5);
            }
            if (run.phase().terminal()) {
                throw failure("TERMINAL_RUN", "A execução já está encerrada.", 2);
            }
            run =
                    run.note(
                            new Notice(
                                    "execução",
                                    "CLOSED",
                                    "Encerramento explícito: " + reason,
                                    "Esta execução não pode ser retomada."),
                            clock.instant());
            return persist(run.update(RunPhase.CLOSED, run.batches(), clock.instant()));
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
        if (run.phase().terminal() || run.phase() == RunPhase.PREPARING) {
            throw failure(
                    "NOT_RESUMABLE", "Retomada não permitida. " + RecoveryGuidance.next(run), 3);
        }
        if (run.batches().stream().anyMatch(batch -> batch.state() == BatchState.UNCERTAIN)) {
            throw failure("UNCERTAIN", RecoveryGuidance.next(run), 5);
        }
        if (run.phase() == RunPhase.REJECTED) {
            throw failure("REJECTED", RecoveryGuidance.next(run), 3);
        }
    }

    private List<String> checkHistory(boolean dryRun) {
        if (dryRun && !settings.identity().mecHomologation()) {
            return List.of();
        }
        var open = new java.util.ArrayList<String>();
        for (RunManifest previous : store.list()) {
            if (previous.phase().terminal()) {
                continue;
            }
            if (sameHomologation(previous)) {
                if (!dryRun) {
                    checkRetryAfter(previous);
                }
                open.add(previous.id());
            } else {
                RunManifest pending = dryRun ? previous : recover(previous);
                throw failure(
                        "PENDING_RUN",
                        "Existe execução pendente. Consulte o relatório.\n\n"
                                + "    ./integrador-je report --run-id "
                                + pending.id()
                                + "\n\n"
                                + RecoveryGuidance.next(pending),
                        3);
            }
        }
        return open;
    }

    private boolean sameHomologation(RunManifest previous) {
        return previous.fullHomologation() && previous.identity().equals(settings.identity());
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

    private static void requireReference(String value) {
        if (value == null
                || value.isBlank()
                || value.length() > 200
                || value.chars().anyMatch(Character::isISOControl)) {
            throw failure(
                    "AUDIT_REFERENCE",
                    "Informe referência de auditoria não vazia, sem quebras de linha, com até 200"
                            + " caracteres.",
                    2);
        }
    }

    private static OperationException failure(String code, String message, int exit) {
        return new OperationException(code, message, exit);
    }
}
