package br.ufrn.sti.je.application.command;

import br.ufrn.sti.je.application.model.BatchDescriptor;
import br.ufrn.sti.je.application.model.BatchState;
import br.ufrn.sti.je.application.model.DeliveryOptions;
import br.ufrn.sti.je.application.model.DeliveryResult;
import br.ufrn.sti.je.application.model.ExecutionProgress;
import br.ufrn.sti.je.application.model.Notice;
import br.ufrn.sti.je.application.model.OperationException;
import br.ufrn.sti.je.application.model.Receipt;
import br.ufrn.sti.je.application.model.RunManifest;
import br.ufrn.sti.je.application.model.RunPhase;
import br.ufrn.sti.je.application.port.out.ExecutionStore;
import br.ufrn.sti.je.application.port.out.JeDestination;
import br.ufrn.sti.je.domain.model.AcademicRecord;
import br.ufrn.sti.je.domain.model.Endpoint;
import java.time.Clock;
import java.time.Instant;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Envia apenas lotes pendentes e preserva o resultado de cada tentativa. */
final class BatchDelivery {
    private final ExecutionStore store;
    private final JeDestination destination;
    private final Clock clock;

    private final DeliveryOptions options;
    private final AtomicBoolean stopped = new AtomicBoolean();
    private volatile long next = System.nanoTime();

    BatchDelivery(
            ExecutionStore store, JeDestination destination, Clock clock, DeliveryOptions options) {
        this.store = store;
        this.destination = destination;
        this.clock = clock;
        this.options = options;
    }

    RunManifest send(RunManifest initial, ExecutionProgress progress) {
        return execute(initial, progress, false);
    }

    RunManifest resume(RunManifest initial, ExecutionProgress progress) {
        if (initial.hasUnconfirmed()) {
            scheduleNext();
        }
        return execute(initial, progress, initial.hasUnconfirmed());
    }

    private RunManifest execute(
            RunManifest initial, ExecutionProgress progress, boolean untouched) {
        var run =
                initial.note(
                        new Notice(
                                "execução",
                                "DELIVERY_OPTIONS",
                                "Limite simultâneo "
                                        + options.parallelism()
                                        + ". Intervalo global "
                                        + options.intervalMillis()
                                        + " ms.",
                                ""),
                        clock.instant());
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var replies = new ExecutorCompletionService<Outcome>(workers);
            return phases(run, progress, untouched, replies);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new OperationException(
                    "INTERRUPTED", "Envio interrompido. Confira o histórico.", 4);
        } catch (ExecutionException exception) {
            if (exception.getCause() instanceof Error error) {
                throw error;
            }
            throw new OperationException("DELIVERY", "Falha ao concluir o envio.", 4);
        }
    }

    private RunManifest phases(
            RunManifest run,
            ExecutionProgress progress,
            boolean untouched,
            CompletionService<Outcome> replies)
            throws InterruptedException, ExecutionException {
        for (Endpoint endpoint : Endpoint.values()) {
            if (endpoint == Endpoint.ENROLLMENTS) {
                run = selectEnrollments(run);
            }
            var batches =
                    run.batches().stream()
                            .filter(
                                    b ->
                                            b.endpoint() == endpoint
                                                    && b.state() == BatchState.PENDING)
                            .filter(b -> !untouched || b.attempts() == 0)
                            .iterator();
            run = phase(run, batches, progress, replies);
            if (stopped.get()) {
                return persist(run.update(pause(run), run.batches(), clock.instant()));
            }
        }
        return finishSending(run, progress);
    }

    // Somente esta thread modifica o manifesto. Drenar todas as respostas antes de mudar de fase.
    private RunManifest phase(
            RunManifest run,
            Iterator<BatchDescriptor> batches,
            ExecutionProgress progress,
            CompletionService<Outcome> replies)
            throws InterruptedException, ExecutionException {
        int active = 0;
        while (active > 0 || (batches.hasNext() && !stopped.get())) {
            boolean room = active < options.parallelism() && batches.hasNext() && !stopped.get();
            var reply =
                    room
                            ? replies.poll(
                                    Math.max(0, next - System.nanoTime()), TimeUnit.NANOSECONDS)
                            : replies.take();
            if (reply != null) {
                run = received(run, reply.get(), progress);
                active--;
                if (options.parallelism() == 1) {
                    scheduleNext();
                }
            } else if (!stopped.get()) {
                var task = batches.next();
                run = launch(run, task, progress, replies);
                if (run.phase() == RunPhase.RUNNING) {
                    active++;
                }
            }
        }
        return run;
    }

    private void scheduleNext() {
        next = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(options.intervalMillis());
    }

    private RunManifest selectEnrollments(RunManifest run) {
        var batches = new EnrollmentSelection(store, run).select();
        return batches.equals(run.batches())
                ? run
                : persist(run.update(RunPhase.RUNNING, batches, clock.instant()));
    }

    private RunManifest launch(
            RunManifest run,
            BatchDescriptor batch,
            ExecutionProgress progress,
            CompletionService<Outcome> replies) {
        List<AcademicRecord> payload;
        try {
            payload = store.payload(run.id(), batch);
            destination.authenticate();
        } catch (OperationException exception) {
            run =
                    run.note(
                            new Notice(
                                    batch.id(),
                                    exception.code(),
                                    exception.getMessage(),
                                    "Verificar a causa antes de retomar."),
                            clock.instant());
            stopped.set(true);
            return run.update(pause(run), run.batches(), clock.instant());
        }
        if (stopped.get()) {
            return run.update(pause(run), run.batches(), clock.instant());
        }
        BatchDescriptor inFlight = batch.transition(BatchState.IN_FLIGHT);
        run = persist(run.replace(inFlight, RunPhase.RUNNING, clock.instant()));
        if (stopped.get()) {
            return persist(run.replace(batch, pause(run), clock.instant()));
        }
        progress.sending(batch);
        replies.submit(() -> transmit(inFlight, payload));
        scheduleNext();
        return run;
    }

    private record Outcome(
            BatchDescriptor batch, DeliveryResult result, long millis, Instant received) {}

    private Outcome transmit(BatchDescriptor batch, List<AcademicRecord> payload) {
        long started = System.nanoTime();
        DeliveryResult result;
        try {
            result = destination.send(batch.endpoint(), payload);
        } catch (OperationException exception) {
            result =
                    new DeliveryResult(
                            BatchState.UNCERTAIN,
                            0,
                            List.of(
                                    new Notice(
                                            batch.id(),
                                            "TRANSPORT_UNCERTAIN",
                                            "Não foi possível confirmar o resultado do envio.",
                                            "Anexar o relatório ao chamado e conferir o recebimento"
                                                    + " com o JE.")));
        }
        if (!canContinue(result.state(), result.httpStatus())) {
            stopped.set(true);
        }
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        return new Outcome(batch, result, elapsedMillis, clock.instant());
    }

    private RunManifest received(RunManifest run, Outcome outcome, ExecutionProgress progress) {
        var result = outcome.result();
        var batch = outcome.batch();
        var state = result.state() == BatchState.IN_FLIGHT ? BatchState.UNCERTAIN : result.state();
        String evidence =
                result.errorBody() == null
                        ? null
                        : store.errorResponse(
                                run.id(), batch, result.httpStatus(), result.errorBody());
        var receipt =
                new Receipt(
                        batch.attempts(),
                        outcome.received(),
                        outcome.millis(),
                        result.httpStatus(),
                        result.errors(),
                        evidence);
        run =
                run.replace(
                        batch.transition(state).received(receipt),
                        RunPhase.RUNNING,
                        clock.instant());
        for (Notice notice : result.notices()) {
            run =
                    run.note(
                            new Notice(
                                    batch.id(),
                                    notice.code(),
                                    notice.message(),
                                    notice.action(),
                                    notice.fields(),
                                    notice.retryAfter()),
                            clock.instant());
        }
        run = persist(run);
        discardAccepted(run, batch, state);
        progress.received(batch, state, result.httpStatus(), outcome.millis());
        return run;
    }

    private void discardAccepted(RunManifest run, BatchDescriptor inFlight, BatchState state) {
        if (state == BatchState.ACCEPTED && run.syncState() != null) {
            store.discardPayload(run.id(), inFlight.transition(state));
        }
    }

    private RunManifest finishSending(RunManifest run, ExecutionProgress progress) {
        if (pause(run) == RunPhase.UNCERTAIN) {
            return persist(run.update(RunPhase.UNCERTAIN, run.batches(), clock.instant()));
        }
        boolean rejected =
                run.batches().stream().anyMatch(batch -> batch.state() == BatchState.REJECTED)
                        || (run.syncState() != null
                                && run.syncState().pending().values().stream()
                                        .anyMatch(ids -> !ids.isEmpty()));
        run =
                persist(
                        run.update(
                                rejected ? RunPhase.REJECTED : RunPhase.COMPLETED,
                                run.batches(),
                                clock.instant()));
        if (!rejected) {
            progress.stage(ExecutionProgress.Stage.COMPLETED);
        }
        return run;
    }

    private static boolean canContinue(BatchState state, int status) {
        return state == BatchState.ACCEPTED
                || state == BatchState.REJECTED
                || (state == BatchState.UNCERTAIN && (status == 400 || status == 422));
    }

    private static RunPhase pause(RunManifest run) {
        return run.batches().stream().anyMatch(batch -> batch.state() == BatchState.UNCERTAIN)
                ? RunPhase.UNCERTAIN
                : RunPhase.PAUSED;
    }

    private RunManifest persist(RunManifest run) {
        store.save(run);
        return run;
    }
}
