package br.ufrn.sti.je.application.command;

import br.ufrn.sti.je.application.model.BatchDescriptor;
import br.ufrn.sti.je.application.model.BatchState;
import br.ufrn.sti.je.application.model.ExecutionProgress;
import br.ufrn.sti.je.application.model.Notice;
import br.ufrn.sti.je.application.model.OperationException;
import br.ufrn.sti.je.application.model.RunManifest;
import br.ufrn.sti.je.application.model.RunPhase;
import br.ufrn.sti.je.application.model.RunSettings;
import br.ufrn.sti.je.application.model.SourceWindow;
import br.ufrn.sti.je.application.model.SyncState;
import br.ufrn.sti.je.application.port.out.AcademicSource;
import br.ufrn.sti.je.application.port.out.ExecutionStore;
import br.ufrn.sti.je.application.query.RecoveryGuidance;
import br.ufrn.sti.je.domain.model.AcademicRecord;
import br.ufrn.sti.je.domain.model.Endpoint;
import br.ufrn.sti.je.domain.validation.RecordValidator;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;

/** Prepara um ciclo incremental usando o manifesto como estado recuperável. */
final class IncrementalPreparation {
    private final AcademicSource source;
    private final ExecutionStore store;
    private final RecordValidator validator;
    private final Clock clock;
    private final RunSettings settings;

    IncrementalPreparation(
            AcademicSource source,
            ExecutionStore store,
            RecordValidator validator,
            Clock clock,
            RunSettings settings) {
        this.source = source;
        this.store = store;
        this.validator = validator;
        this.clock = clock;
        this.settings = settings;
    }

    RunManifest prepare(
            boolean dryRun,
            ExecutionProgress progress,
            BiFunction<RunManifest, ExecutionProgress, RunManifest> sender) {
        return prepare(dryRun, progress, sender, null);
    }

    RunManifest prepare(
            boolean dryRun,
            ExecutionProgress progress,
            BiFunction<RunManifest, ExecutionProgress, RunManifest> sender,
            String resumeId) {
        RunManifest previous = previous();
        validateResume(previous, resumeId);
        Map<Endpoint, List<String>> pending = pending(previous);
        var window = window(previous, pending, resumeId);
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
        store.save(run);
        var preparation = new Preparation(store, validator, id, settings.batchSize(), true);
        progress.stage(ExecutionProgress.Stage.EXTRACTING);
        try {
            if (resumeId == null) {
                source.extract(window, preparation::accept);
            } else {
                extractPending(window, pending, preparation);
            }
            preparation.finish();
        } catch (OperationException exception) {
            run = preparation.apply(run, clock.instant());
            run =
                    run.note(
                            new Notice(
                                    "origem",
                                    exception.code(),
                                    exception.getMessage(),
                                    "Corrigir a origem antes de nova execução."),
                            clock.instant());
            run = run.update(RunPhase.EXTRACTION_FAILED, run.batches(), clock.instant());
            store.save(run);
            progress.stage(ExecutionProgress.Stage.EXTRACTION_FAILED);
            return run;
        }
        run = preparation.apply(run, clock.instant());
        Map<Endpoint, List<String>> remaining = missingAndInvalid(pending, preparation);
        run = reportMissing(run, remaining, preparation, progress);
        var state =
                new SyncState(
                        1,
                        settings.identity(),
                        source.identity(),
                        source.fingerprints(),
                        Map.of(
                                Endpoint.STUDENTS,
                                window.currentCutoff(),
                                Endpoint.ENROLLMENTS,
                                window.currentCutoff()),
                        remaining,
                        id,
                        previous == null ? null : previous.id());
        run = run.synchronizedWith(state);
        run =
                run.update(
                        dryRun ? RunPhase.SIMULATED : RunPhase.READY,
                        run.batches(),
                        clock.instant());
        store.save(run);
        if (dryRun) {
            progress.stage(ExecutionProgress.Stage.SIMULATED);
            return run;
        }
        return sender.apply(run, progress);
    }

    private static void validateResume(RunManifest previous, String resumeId) {
        if (resumeId != null && (previous == null || !previous.id().equals(resumeId))) {
            throw new OperationException(
                    "NOT_RESUMABLE",
                    "Somente a execução incremental mais recente pode ser retomada.",
                    3);
        }
    }

    private SourceWindow window(
            RunManifest previous, Map<Endpoint, List<String>> pending, String resumeId) {
        Instant cutoff =
                resumeId == null
                        ? source.currentTime()
                        : previous.syncState().cutoffs().get(Endpoint.STUDENTS);
        Map<Endpoint, Instant> since = previous == null ? Map.of() : previous.syncState().cutoffs();
        if (since.values().stream().anyMatch(cutoff::isBefore)) {
            throw new OperationException(
                    "SOURCE_CLOCK", "O relógio da origem está anterior ao corte registrado.", 4);
        }
        return new SourceWindow(
                since.get(Endpoint.STUDENTS),
                since.get(Endpoint.ENROLLMENTS),
                cutoff,
                pending.getOrDefault(Endpoint.STUDENTS, List.of()),
                pending.getOrDefault(Endpoint.ENROLLMENTS, List.of()));
    }

    private RunManifest reportMissing(
            RunManifest run,
            Map<Endpoint, List<String>> remaining,
            Preparation preparation,
            ExecutionProgress progress) {
        for (Endpoint endpoint : Endpoint.values()) {
            progress.extracted(
                    endpoint,
                    run.read().getOrDefault(endpoint, 0L),
                    run.localRejected().getOrDefault(endpoint, 0L));
            for (String ref : remaining.getOrDefault(endpoint, List.of())) {
                if (!preparation.seenReferences().get(endpoint).contains(ref)) {
                    run =
                            run.note(
                                    new Notice(
                                            endpoint.path() + "/referencia-" + ref,
                                            "SOURCE_NOT_RETURNED",
                                            "Referência pendente não retornada pela consulta.",
                                            "Verificar a origem e o recorte configurado."),
                                    clock.instant());
                }
            }
        }
        return run;
    }

    private void extractPending(
            SourceWindow window, Map<Endpoint, List<String>> pending, Preparation preparation) {
        Set<String> studentIds =
                new java.util.HashSet<>(pending.getOrDefault(Endpoint.STUDENTS, List.of()));
        Set<String> enrollmentIds =
                new java.util.HashSet<>(pending.getOrDefault(Endpoint.ENROLLMENTS, List.of()));
        Set<String> studentKeys = new java.util.HashSet<>();
        List<AcademicRecord> enrollments = new ArrayList<>();
        source.extractEnrollmentsFirst(
                window,
                record -> {
                    if (record.endpoint() == Endpoint.ENROLLMENTS
                            && enrollmentIds.contains(record.sourceReference())) {
                        enrollments.add(record);
                        studentKeys.add(record.studentKey());
                    } else if (record.endpoint() == Endpoint.STUDENTS
                            && (studentIds.contains(record.sourceReference())
                                    || studentKeys.contains(record.studentKey()))) {
                        preparation.accept(record);
                    }
                });
        enrollments.forEach(preparation::accept);
    }

    private RunManifest previous() {
        List<RunManifest> runs = store.list();
        for (RunManifest run : runs) {
            checkPrevious(run);
        }
        Set<String> parents = new java.util.HashSet<>();
        runs.stream()
                .filter(run -> !run.dryRun() && run.syncState() != null)
                .map(run -> run.syncState().previousExecutionId())
                .filter(java.util.Objects::nonNull)
                .forEach(parents::add);
        Set<String> known = new java.util.HashSet<>();
        runs.stream()
                .filter(run -> !run.dryRun() && run.syncState() != null)
                .map(RunManifest::id)
                .forEach(known::add);
        if (!known.containsAll(parents)) {
            throw new OperationException(
                    "STATE_HISTORY", "O histórico incremental está incompleto.", 4);
        }
        List<RunManifest> leaves =
                runs.stream()
                        .filter(
                                run ->
                                        !run.dryRun()
                                                && run.syncState() != null
                                                && !parents.contains(run.id()))
                        .toList();
        if (leaves.size() > 1) {
            throw new OperationException(
                    "STATE_FORK", "O estado incremental contém ciclos divergentes.", 4);
        }
        RunManifest latest = leaves.isEmpty() ? null : leaves.getFirst();
        checkChain(latest, runs, known);
        checkContext(latest);
        return latest;
    }

    private static void checkChain(RunManifest latest, List<RunManifest> runs, Set<String> known) {
        Map<String, RunManifest> indexed = new java.util.HashMap<>();
        runs.stream()
                .filter(run -> !run.dryRun() && run.syncState() != null)
                .forEach(run -> indexed.put(run.id(), run));
        Set<String> visited = new java.util.HashSet<>();
        RunManifest current = latest;
        while (current != null) {
            if (!visited.add(current.id())) {
                throw new OperationException(
                        "STATE_FORK", "O histórico incremental contém ciclo.", 4);
            }
            current = indexed.get(current.syncState().previousExecutionId());
        }
        if (!visited.equals(known)) {
            throw new OperationException(
                    "STATE_FORK", "O histórico incremental está inconsistente.", 4);
        }
    }

    private static void checkPrevious(RunManifest run) {
        if (run.dryRun()) {
            return;
        }
        if (run.batches().stream()
                .anyMatch(
                        batch ->
                                batch.state() == BatchState.IN_FLIGHT
                                        || batch.state() == BatchState.UNCERTAIN)) {
            throw new OperationException("UNCERTAIN", RecoveryGuidance.next(run), 5);
        }
        if (run.syncState() == null
                && !run.phase().terminal()
                && !(run.phase() == RunPhase.PREPARING && run.batches().isEmpty())) {
            throw new OperationException(
                    "PENDING_RUN",
                    "Existe execução anterior sem estado incremental. "
                            + RecoveryGuidance.next(run),
                    3);
        }
    }

    private void checkContext(RunManifest latest) {
        if (latest != null
                && (!latest.identity().equals(settings.identity())
                        || !latest.syncState().sourceFingerprint().equals(source.identity())
                        || !latest.queryHashes().equals(source.fingerprints()))) {
            throw new OperationException(
                    "CONTEXT_MISMATCH",
                    "Origem, consultas ou destino diferem do estado incremental.",
                    2);
        }
    }

    private Map<Endpoint, List<String>> pending(RunManifest previous) {
        Map<Endpoint, Set<String>> refs = new EnumMap<>(Endpoint.class);
        for (Endpoint endpoint : Endpoint.values()) {
            refs.put(endpoint, new LinkedHashSet<>());
        }
        if (previous != null) {
            previous.syncState()
                    .pending()
                    .forEach((endpoint, ids) -> refs.get(endpoint).addAll(ids));
            for (BatchDescriptor batch : previous.batches()) {
                if (batch.state() != BatchState.ACCEPTED) {
                    addPendingBatch(previous, batch, refs.get(batch.endpoint()));
                }
            }
        }
        Map<Endpoint, List<String>> result = new EnumMap<>(Endpoint.class);
        refs.forEach((endpoint, ids) -> result.put(endpoint, List.copyOf(ids)));
        return result;
    }

    private void addPendingBatch(RunManifest run, BatchDescriptor batch, Set<String> refs) {
        for (AcademicRecord row : store.payload(run.id(), batch)) {
            if (row.sourceReference() == null) {
                throw new OperationException(
                        "SOURCE_REFERENCE", "Lote pendente sem referência recuperável.", 3);
            }
            refs.add(row.sourceReference());
        }
    }

    private static Map<Endpoint, List<String>> missingAndInvalid(
            Map<Endpoint, List<String>> pending, Preparation preparation) {
        Map<Endpoint, List<String>> result = new EnumMap<>(Endpoint.class);
        for (Endpoint endpoint : Endpoint.values()) {
            Set<String> refs = new LinkedHashSet<>(pending.getOrDefault(endpoint, List.of()));
            refs.removeAll(preparation.seenReferences().get(endpoint));
            refs.addAll(preparation.invalidReferences().get(endpoint));
            result.put(endpoint, new ArrayList<>(refs));
        }
        return result;
    }
}
