package br.ufrn.sti.je.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufrn.sti.je.application.model.BatchState;
import br.ufrn.sti.je.application.model.OperationException;
import br.ufrn.sti.je.application.model.RunIdentity;
import br.ufrn.sti.je.application.model.RunPhase;
import br.ufrn.sti.je.application.model.RunSettings;
import br.ufrn.sti.je.application.model.SourceWindow;
import br.ufrn.sti.je.application.model.SyncState;
import br.ufrn.sti.je.application.port.out.AcademicSource;
import br.ufrn.sti.je.application.query.RecoveryGuidance;
import br.ufrn.sti.je.domain.model.AcademicRecord;
import br.ufrn.sti.je.domain.model.Endpoint;
import br.ufrn.sti.je.domain.validation.RecordValidator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class IncrementalIntegrationTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-10-29T12:00:00Z"), ZoneOffset.UTC);
    private final IntegrationServiceTest.MemoryStore store =
            new IntegrationServiceTest.MemoryStore();
    private final IntegrationServiceTest.FakeDestination destination =
            new IntegrationServiceTest.FakeDestination(store);
    private final FakeSource source = new FakeSource();
    private final RunSettings settings =
            new RunSettings(
                    new RunIdentity("UFRN", "homologation", "https://example.test", "v2"),
                    1,
                    "test");
    private final IntegrationService service =
            new IntegrationService(
                    source, destination, store, new RecordValidator(clock), clock, settings);

    @Test
    void newCycleReadsCorrectionsAndKeepsTheOriginalHistory() {
        source.rows.add(
                new AcademicRecord(
                        Endpoint.STUDENTS, IntegrationServiceTest.student().values(), "student-1"));
        for (int index = 1; index <= 5; index++) {
            var values = new HashMap<>(IntegrationServiceTest.enrollment().values());
            values.put("identificadorMatricula", "E-" + index);
            source.rows.add(
                    new AcademicRecord(Endpoint.ENROLLMENTS, values, "enrollment-" + index));
        }
        destination.outcomes.put(3, BatchState.REJECTED);
        destination.outcomes.put(5, BatchState.REJECTED);
        var first = service.run(false);
        assertThat(first.phase()).isEqualTo(RunPhase.REJECTED);
        assertThat(first.batches())
                .extracting(batch -> batch.state())
                .containsExactly(
                        BatchState.ACCEPTED,
                        BatchState.ACCEPTED,
                        BatchState.REJECTED,
                        BatchState.ACCEPTED,
                        BatchState.REJECTED,
                        BatchState.ACCEPTED);
        assertThat(RecoveryGuidance.next(first))
                .contains("run --dry-run")
                .doesNotContain("./integrador-je close");
        var firstCutoff = first.syncState().cutoffs();
        var updated = new HashMap<>(source.rows.get(2).values());
        updated.put("turno", 3);
        source.rows.set(2, new AcademicRecord(Endpoint.ENROLLMENTS, updated, "enrollment-2"));
        destination.outcomes.clear();
        destination.sent.clear();
        source.rows.removeIf(
                row ->
                        row.endpoint() == Endpoint.ENROLLMENTS
                                && !List.of("enrollment-2", "enrollment-4")
                                        .contains(row.sourceReference()));

        var resumed = service.run(false);

        assertThat(resumed.phase()).isEqualTo(RunPhase.COMPLETED);
        assertThat(resumed.syncState().cutoffs()).isEqualTo(firstCutoff);
        assertThat(destination.sent)
                .containsExactly(Endpoint.STUDENTS, Endpoint.ENROLLMENTS, Endpoint.ENROLLMENTS);
        assertThat(store.payload(resumed.id(), resumed.batches().get(1)).getFirst().values())
                .containsEntry("turno", 3);
        assertThat(resumed.syncState().previousExecutionId()).isEqualTo(first.id());
    }

    @Test
    void anUncertainReferenceIsHeldAcrossCyclesWhileIndependentRecordsProceed() {
        source.rows.add(
                new AcademicRecord(
                        Endpoint.STUDENTS, IntegrationServiceTest.student().values(), "student-1"));
        destination.next = BatchState.UNCERTAIN;
        var first = service.run(false);
        assertThat(first.phase()).isEqualTo(RunPhase.UNCERTAIN);
        var independent = new HashMap<>(IntegrationServiceTest.student().values());
        independent.put("cpfEstudante", "12345678909");
        source.rows.add(new AcademicRecord(Endpoint.STUDENTS, independent, "student-2"));
        source.rows.add(
                new AcademicRecord(
                        Endpoint.ENROLLMENTS,
                        IntegrationServiceTest.enrollment().values(),
                        "enrollment-1"));
        destination.next = BatchState.ACCEPTED;
        for (int i = 0; i < 2; i++) {
            var next = service.run(false);
            assertThat(next.notices())
                    .anyMatch(
                            n ->
                                    n.code().equals("PREVIOUS_UNCONFIRMED")
                                            && n.message().contains(first.id()));
            assertThat(next.notices())
                    .filteredOn(n -> n.code().equals("PREVIOUS_UNCONFIRMED"))
                    .hasSize(2);
            assertThat(RecoveryGuidance.next(next)).contains("chamado");
            assertThat(br.ufrn.sti.je.application.query.ExecutionReport.from(next).outcome())
                    .contains("registros retidos");
            assertThat(next.batches()).hasSize(1);
            assertThat(
                            store.payload(next.id(), next.batches().getFirst())
                                    .getFirst()
                                    .sourceReference())
                    .isEqualTo("student-2");
        }
        assertThat(destination.sent).hasSize(3);
    }

    @Test
    void resumesPreparedIncrementalSnapshotAfterAuthenticationInterruption() {
        source.rows.add(
                new AcademicRecord(
                        Endpoint.STUDENTS, IntegrationServiceTest.student().values(), "student-1"));
        source.rows.add(
                new AcademicRecord(
                        Endpoint.ENROLLMENTS,
                        IntegrationServiceTest.enrollment().values(),
                        "enrollment-1"));
        destination.failAuthentication = true;
        var first = service.run(false);
        source.rows.clear();
        destination.failAuthentication = false;
        var resumed = service.resume(first.id());
        assertThat(resumed.id()).isEqualTo(first.id());
        assertThat(resumed.phase()).isEqualTo(RunPhase.COMPLETED);
        assertThat(destination.sent).containsExactly(Endpoint.STUDENTS, Endpoint.ENROLLMENTS);
    }

    @Test
    void holdsAnUncertainEnrollmentByItsStableReferenceEvenWhenTheBusinessKeyChanges() {
        source.rows.add(
                new AcademicRecord(
                        Endpoint.STUDENTS, IntegrationServiceTest.student().values(), "s"));
        source.rows.add(
                new AcademicRecord(
                        Endpoint.ENROLLMENTS, IntegrationServiceTest.enrollment().values(), "e"));
        destination.outcomes.put(2, BatchState.UNCERTAIN);
        var first = service.run(false);
        var changed = new HashMap<>(IntegrationServiceTest.enrollment().values());
        changed.put("identificadorMatricula", "corrigida");
        source.rows.set(1, new AcademicRecord(Endpoint.ENROLLMENTS, changed, "e"));
        var fresh = service.run(false);
        assertThat(fresh.batches()).hasSize(1);
        assertThat(fresh.notices())
                .anyMatch(n -> n.message().contains(first.id() + "/matriculas-2"));
    }

    @Test
    void localInvalidRecordRemainsPendingWhileValidRecordsAreSent() {
        var invalid = new HashMap<>(IntegrationServiceTest.student().values());
        invalid.put("nomeCivilEstudante", "Inválido");
        var valid = new HashMap<>(IntegrationServiceTest.student().values());
        valid.put("cpfEstudante", "12345678909");
        source.rows.add(new AcademicRecord(Endpoint.STUDENTS, invalid, "student-invalid"));
        source.rows.add(new AcademicRecord(Endpoint.STUDENTS, valid, "student-valid"));
        assertThat(RecoveryGuidance.next(service.run(true)))
                .endsWith("./integrador-je run --dry-run");
        var first = service.run(false);
        assertThat(first.phase()).isEqualTo(RunPhase.REJECTED);
        assertThat(first.syncState().pending().get(Endpoint.STUDENTS))
                .containsExactly("student-invalid");
        assertThat(destination.sent).containsExactly(Endpoint.STUDENTS);

        source.rows.set(
                0,
                new AcademicRecord(
                        Endpoint.STUDENTS,
                        IntegrationServiceTest.student().values(),
                        "student-invalid"));
        destination.sent.clear();
        source.rows.remove(1);
        var resumed = service.run(false);
        assertThat(resumed.phase()).isEqualTo(RunPhase.COMPLETED);
        assertThat(destination.sent).containsExactly(Endpoint.STUDENTS);
    }

    @Test
    void interruptedPostIsHeldEvenWhenReturnedAgain() {
        source.rows.add(
                new AcademicRecord(
                        Endpoint.STUDENTS, IntegrationServiceTest.student().values(), "student-1"));
        destination.crash = true;
        assertThatThrownBy(() -> service.run(false))
                .isInstanceOf(IntegrationServiceTest.SimulatedCrash.class);
        assertThat(service.run(false).batches()).isEmpty();
        assertThat(destination.sent).hasSize(1);
    }

    @Test
    void missingPendingIdRemainsPendingAndIsReported() {
        source.rows.add(
                new AcademicRecord(
                        Endpoint.STUDENTS, IntegrationServiceTest.student().values(), "student-1"));
        destination.next = BatchState.REJECTED;
        var first = service.run(false);
        source.rows.clear();
        destination.next = BatchState.ACCEPTED;
        var resumed = service.run(false);
        assertThat(resumed.phase()).isEqualTo(RunPhase.REJECTED);
        assertThat(resumed.syncState().pending().get(Endpoint.STUDENTS))
                .containsExactly("student-1");
        assertThat(resumed.notices())
                .anyMatch(notice -> notice.code().equals("SOURCE_NOT_RETURNED"));
    }

    @Test
    void missingOrDuplicateReferencesStopExtractionBeforeAnyPost() {
        source.rows.add(IntegrationServiceTest.student());
        var missing = service.run(false);
        assertThat(missing.phase()).isEqualTo(RunPhase.EXTRACTION_FAILED);
        assertThat(destination.sent).isEmpty();
        source.rows.clear();
        var row =
                new AcademicRecord(
                        Endpoint.STUDENTS, IntegrationServiceTest.student().values(), "same-id");
        source.rows.add(row);
        source.rows.add(row);
        var duplicate = service.run(false);
        assertThat(duplicate.phase()).isEqualTo(RunPhase.EXTRACTION_FAILED);
        assertThat(destination.sent).isEmpty();
    }

    @Test
    void dryRunDoesNotAdvanceTheIncrementalChain() {
        source.rows.add(
                new AcademicRecord(
                        Endpoint.STUDENTS, IntegrationServiceTest.student().values(), "student-1"));
        var simulated = service.run(true);
        assertThat(simulated.phase()).isEqualTo(RunPhase.SIMULATED);
        assertThat(destination.sent).isEmpty();
        var actual = service.run(false);
        assertThat(actual.syncState().previousExecutionId()).isNull();
        assertThat(destination.sent).containsExactly(Endpoint.STUDENTS);
    }

    @Test
    void sourceOrQueryChangesCannotReuseTheCheckpoint() {
        source.rows.add(
                new AcademicRecord(
                        Endpoint.STUDENTS, IntegrationServiceTest.student().values(), "student-1"));
        service.run(false);
        source.sourceId = "other";
        assertThatThrownBy(() -> service.run(false))
                .isInstanceOf(OperationException.class)
                .hasMessageContaining("diferem");
        source.sourceId = "fixture";
        source.queryVersion = "changed";
        assertThatThrownBy(() -> service.run(false))
                .isInstanceOf(OperationException.class)
                .hasMessageContaining("diferem");
    }

    @Test
    void supersededRunCannotBeResumed() {
        source.rows.add(
                new AcademicRecord(
                        Endpoint.STUDENTS, IntegrationServiceTest.student().values(), "student-1"));
        destination.next = BatchState.REJECTED;
        var first = service.run(false);
        service.run(false);
        assertThatThrownBy(() -> service.resume(first.id()))
                .isInstanceOf(OperationException.class)
                .hasMessageContaining("mais recente");
    }

    @Test
    void clockMovingBackwardCannotAdvanceTheCheckpoint() {
        source.rows.add(
                new AcademicRecord(
                        Endpoint.STUDENTS, IntegrationServiceTest.student().values(), "student-1"));
        service.run(false);
        source.now = source.now.minusSeconds(1);
        assertThatThrownBy(() -> service.run(false))
                .isInstanceOf(OperationException.class)
                .hasMessageContaining("relógio");
    }

    @Test
    void detectsMissingAndCyclicHistory() {
        source.rows.add(
                new AcademicRecord(
                        Endpoint.STUDENTS, IntegrationServiceTest.student().values(), "student-1"));
        var first = service.run(false);
        var state = first.syncState();
        var missing =
                new SyncState(
                        1,
                        state.identity(),
                        state.sourceFingerprint(),
                        state.queryHashes(),
                        state.cutoffs(),
                        state.pending(),
                        first.id(),
                        "missing-parent");
        store.save(first.synchronizedWith(missing));
        assertThatThrownBy(() -> service.run(false))
                .isInstanceOf(OperationException.class)
                .hasMessageContaining("incompleto");
        var cyclic =
                new SyncState(
                        1,
                        state.identity(),
                        state.sourceFingerprint(),
                        state.queryHashes(),
                        state.cutoffs(),
                        state.pending(),
                        first.id(),
                        first.id());
        store.save(first.synchronizedWith(cyclic));
        assertThatThrownBy(() -> service.run(false))
                .isInstanceOf(OperationException.class)
                .hasMessageContaining("inconsistente");
    }

    @Test
    void legacyPendingRunAllowsNewSelectionAndIncrementalRecoveryChecksSource() {
        source.rows.add(
                new AcademicRecord(
                        Endpoint.STUDENTS, IntegrationServiceTest.student().values(), "student-1"));
        destination.next = BatchState.REJECTED;
        var first = service.run(false);
        var withoutSource =
                new IntegrationService(
                        null, destination, store, new RecordValidator(clock), clock, settings);
        assertThatThrownBy(() -> withoutSource.resume(first.id()))
                .isInstanceOf(OperationException.class)
                .hasMessageContaining("origem");
        store.save(
                first.synchronizedWith(null)
                        .update(RunPhase.PAUSED, first.batches(), clock.instant()));
        assertThat(service.run(false).syncState().previousExecutionId()).isNull();
    }

    private static final class FakeSource implements AcademicSource {
        final List<AcademicRecord> rows = new ArrayList<>();
        String sourceId = "fixture";
        String queryVersion = "s";
        Instant now = Instant.parse("2026-10-29T12:00:00Z");

        public boolean incremental() {
            return true;
        }

        public String identity() {
            return sourceId;
        }

        public Instant currentTime() {
            return now;
        }

        public Map<Endpoint, String> fingerprints() {
            return Map.of(Endpoint.STUDENTS, queryVersion, Endpoint.ENROLLMENTS, "e");
        }

        public void extract(Consumer<AcademicRecord> sink) {
            rows.forEach(sink);
        }

        public void extract(SourceWindow window, Consumer<AcademicRecord> sink) {
            rows.forEach(sink);
        }
    }
}
