package br.ufrn.sti.je.application.command;

import br.ufrn.sti.je.application.model.BatchDescriptor;
import br.ufrn.sti.je.application.model.BatchState;
import br.ufrn.sti.je.application.model.OperationException;
import br.ufrn.sti.je.application.model.RunManifest;
import br.ufrn.sti.je.application.port.out.ExecutionStore;
import br.ufrn.sti.je.domain.model.AcademicRecord;
import br.ufrn.sti.je.domain.model.Endpoint;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Separa vínculos após os estudantes, sem modificar arquivos ou lotes já transmitidos. */
final class EnrollmentSelection {
    private final ExecutionStore store;
    private final RunManifest run;
    private final Set<String> blocked = new HashSet<>();
    private int index;

    EnrollmentSelection(ExecutionStore store, RunManifest run) {
        this.store = store;
        this.run = run;
    }

    List<BatchDescriptor> select() {
        // A preparação já exigiu um estudante válido no snapshot de cada matrícula.
        for (var batch : run.batches()) {
            index =
                    Math.max(
                            index,
                            Integer.parseInt(
                                    batch.id().substring(batch.id().lastIndexOf('-') + 1)));
            if (batch.endpoint() == Endpoint.STUDENTS && batch.state() != BatchState.ACCEPTED) {
                store.payload(run.id(), batch).forEach(row -> blocked.add(row.studentKey()));
            }
        }
        var result = new ArrayList<BatchDescriptor>();
        for (var batch : run.batches()) {
            if (batch.endpoint() == Endpoint.ENROLLMENTS
                    && (batch.state() == BatchState.PENDING
                            || batch.state() == BatchState.BLOCKED)) {
                partition(batch, result);
            } else {
                result.add(batch);
            }
        }
        return result;
    }

    private void partition(BatchDescriptor batch, List<BatchDescriptor> result) {
        if (blocked.isEmpty()) {
            result.add(batch.transition(BatchState.PENDING));
            return;
        }
        var eligible = new ArrayList<AcademicRecord>();
        var waiting = new ArrayList<AcademicRecord>();
        for (var row : store.payload(run.id(), batch)) {
            (blocked.contains(row.studentKey()) ? waiting : eligible).add(row);
        }
        if (waiting.isEmpty()) {
            result.add(batch.transition(BatchState.PENDING));
        } else if (batch.attempts() != 0) {
            throw new OperationException(
                    "BATCH_DEPENDENCY",
                    "Lote já tentado com estudante sem aceite. Confira o histórico.",
                    4);
        } else if (eligible.isEmpty()) {
            result.add(batch.transition(BatchState.BLOCKED));
        } else {
            result.add(prepare(eligible));
            result.add(prepare(waiting).transition(BatchState.BLOCKED));
        }
    }

    private BatchDescriptor prepare(List<AcademicRecord> rows) {
        // Uma interrupção antes da troca atômica do manifesto pode deixar arquivos órfãos.
        do {
            index++;
        } while (store.batchExists(run.id(), Endpoint.ENROLLMENTS, index));
        return store.prepare(run.id(), Endpoint.ENROLLMENTS, index, rows);
    }
}
