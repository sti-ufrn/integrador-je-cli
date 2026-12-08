package br.ufrn.sti.je.application.command;

import br.ufrn.sti.je.application.model.RunIdentity;
import br.ufrn.sti.je.application.model.RunManifest;
import br.ufrn.sti.je.application.port.out.ExecutionStore;
import br.ufrn.sti.je.domain.model.AcademicRecord;
import br.ufrn.sti.je.domain.model.Endpoint;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Localiza tentativas sem confirmação para não repeti-las ao reler a origem incremental. */
final class UnconfirmedRecords {
    private final Map<Endpoint, Map<String, String>> references = new EnumMap<>(Endpoint.class);
    private final Map<String, String> students = new HashMap<>();
    private final Map<String, String> legacyEnrollments = new HashMap<>();

    UnconfirmedRecords(ExecutionStore store, List<RunManifest> history, RunIdentity identity) {
        for (var endpoint : Endpoint.values()) {
            references.put(endpoint, new HashMap<>());
        }
        for (var run : history) {
            if (!run.dryRun() && run.identity().equals(identity)) {
                run.batches().stream()
                        .filter(batch -> batch.unconfirmed())
                        .forEach(
                                batch -> {
                                    String origin = run.id() + "/" + batch.id();
                                    store.payload(run.id(), batch)
                                            .forEach(row -> remember(row, origin));
                                });
            }
        }
    }

    private void remember(AcademicRecord row, String origin) {
        if (row.sourceReference() != null) {
            references.get(row.endpoint()).put(row.sourceReference(), origin);
        }
        if (row.endpoint() == Endpoint.STUDENTS) {
            students.put(row.studentKey(), origin);
        } else if (row.sourceReference() == null) {
            legacyEnrollments.put(enrollmentKey(row), origin);
        }
    }

    String batchFor(AcademicRecord row) {
        String batch = references.get(row.endpoint()).get(row.sourceReference());
        if (batch == null) {
            batch = students.get(row.studentKey());
        }
        if (batch == null && row.endpoint() == Endpoint.ENROLLMENTS) {
            batch = legacyEnrollments.get(enrollmentKey(row));
        }
        return batch;
    }

    private static String enrollmentKey(AcademicRecord row) {
        return row.studentKey() + "/" + row.values().get("identificadorMatricula");
    }
}
