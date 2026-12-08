package br.ufrn.sti.je.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufrn.sti.je.application.model.BatchDescriptor;
import br.ufrn.sti.je.application.model.BatchState;
import br.ufrn.sti.je.application.model.DeliveryResult;
import br.ufrn.sti.je.application.model.Notice;
import br.ufrn.sti.je.application.model.OperationException;
import br.ufrn.sti.je.application.model.RunIdentity;
import br.ufrn.sti.je.application.model.RunManifest;
import br.ufrn.sti.je.application.model.RunPhase;
import br.ufrn.sti.je.application.model.RunSettings;
import br.ufrn.sti.je.application.port.out.AcademicSource;
import br.ufrn.sti.je.application.port.out.ExecutionStore;
import br.ufrn.sti.je.application.port.out.JeDestination;
import br.ufrn.sti.je.application.query.ExecutionReport;
import br.ufrn.sti.je.application.query.ReportRenderer;
import br.ufrn.sti.je.domain.model.AcademicRecord;
import br.ufrn.sti.je.domain.model.Endpoint;
import br.ufrn.sti.je.domain.validation.RecordValidator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class IntegrationServiceTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-10-29T12:00:00Z"), ZoneOffset.UTC);
    private final MemoryStore store = new MemoryStore();
    private final FakeDestination destination = new FakeDestination(store);
    private final List<AcademicRecord> input = new ArrayList<>(List.of(student(), enrollment()));
    private final AcademicSource source =
            new AcademicSource() {
                public Map<Endpoint, String> fingerprints() {
                    return Map.of(Endpoint.STUDENTS, "a", Endpoint.ENROLLMENTS, "b");
                }

                public void extract(Consumer<AcademicRecord> sink) {
                    input.forEach(sink);
                }
            };
    private final RunSettings settings =
            new RunSettings(
                    new RunIdentity(
                            "UFRN", "homologation", "https://example.test", "mec-v1-doc-v5"),
                    1,
                    "0.1.0");
    private final IntegrationService service =
            new IntegrationService(
                    source, destination, store, new RecordValidator(clock), clock, settings);

    static AcademicRecord student() {
        return new AcademicRecord(
                Endpoint.STUDENTS,
                Map.of(
                        "cpfEstudante",
                        "52998224725",
                        "nomeCivilEstudante",
                        "Pessoa Fictícia",
                        "racaCor",
                        0,
                        "sexo",
                        1,
                        "tiposDeficiencia",
                        List.of(0),
                        "dataAtualizacaoCadastro",
                        "2026-10-29T12:00:00Z",
                        "dataNascimentoEstudante",
                        "2000-01-01"));
    }

    static AcademicRecord enrollment() {
        return new AcademicRecord(
                Endpoint.ENROLLMENTS,
                Map.ofEntries(
                        Map.entry("cpfEstudante", "52998224725"),
                        Map.entry("identificadorCurso", "123"),
                        Map.entry("identificadorMatricula", "TEST-001"),
                        Map.entry("turno", 1),
                        Map.entry("situacaoVinculo", 2),
                        Map.entry("resultadoBiopsicossocial", 0),
                        Map.entry("dataMatricula", "2020-01-01"),
                        Map.entry("dataSituacaoVinculo", "2026-01-01")));
    }

    @Test
    void parallelIntervalAlsoSpacesTheTwoEndpoints() {
        var starts = new ArrayList<Long>();
        var progress =
                new br.ufrn.sti.je.application.model.ExecutionProgress() {
                    @Override
                    public void sending(BatchDescriptor batch) {
                        starts.add(System.nanoTime());
                    }
                };
        var run =
                new IntegrationService(
                                source,
                                destination,
                                store,
                                new RecordValidator(clock),
                                clock,
                                settings.withDelivery("10", "30ms"))
                        .run(false, progress);
        assertThat(run.phase()).isEqualTo(RunPhase.COMPLETED);
        assertThat(starts).hasSize(2);
        assertThat(starts.getLast() - starts.getFirst()).isGreaterThanOrEqualTo(30_000_000L);
    }

    @Test
    void persistsInFlightAndSendsStudentsBeforeEnrollments() {
        RunManifest run = service.run(false);
        assertThat(run.phase()).isEqualTo(RunPhase.COMPLETED);
        assertThat(destination.sent).containsExactly(Endpoint.STUDENTS, Endpoint.ENROLLMENTS);
        assertThat(run.batches())
                .allMatch(batch -> batch.state() == BatchState.ACCEPTED && batch.attempts() == 1);
    }

    @Test
    void dryRunPreparesWithoutAuthenticatingOrSending() {
        RunManifest run = service.run(true);
        assertThat(run.phase()).isEqualTo(RunPhase.SIMULATED);
        assertThat(run.batches()).hasSize(2).allMatch(batch -> batch.state() == BatchState.PENDING);
        assertThat(destination.authentications).isZero();
        assertThat(destination.sent).isEmpty();
    }

    private static final String MEC_TEST = "https://hmg-jornadadoestudante.mec.gov.br";

    private IntegrationService configured(String environment, String target) {
        var identity = new RunIdentity("UFRN", environment, target, settings.identity().contract());
        return new IntegrationService(
                source,
                destination,
                store,
                new RecordValidator(clock),
                clock,
                new RunSettings(identity, 1, "test"));
    }

    @Test
    void homologationSkipsInvalidRowsAndLeavesAllOpenRunsUntouched() {
        var hmg = configured("homologation", MEC_TEST);
        destination.next = BatchState.UNCERTAIN;
        var uncertain = hmg.run(false);
        destination.next = BatchState.REJECTED;
        var rejected = hmg.run(false);
        assertThat(uncertain.exitCode()).isEqualTo(5);
        assertThat(rejected.exitCode()).isEqualTo(3);
        assertThat(new ReportRenderer(uncertain).text()).contains("sem alterar este histórico");
        assertThatThrownBy(() -> hmg.resume(uncertain.id())).isInstanceOf(OperationException.class);
        assertThatThrownBy(() -> hmg.close(uncertain.id(), "review"))
                .isInstanceOf(OperationException.class);
        var invalid = new HashMap<>(student().values());
        invalid.put("cpfEstudante", "11144477735");
        invalid.remove("sexo");
        input.add(1, new AcademicRecord(Endpoint.STUDENTS, invalid, "person-2"));
        var dependent = new HashMap<>(enrollment().values());
        dependent.put("cpfEstudante", "11144477735");
        input.add(new AcademicRecord(Endpoint.ENROLLMENTS, dependent, "enrollment-2"));
        destination.next = BatchState.ACCEPTED;
        var dry = hmg.run(true);
        assertThat(dry.exitCode()).isZero();
        assertThat(new ReportRenderer(dry).text())
                .contains(
                        "simulação com pendências locais",
                        "pending.csv",
                        uncertain.id(),
                        rejected.id());
        assertThat(destination.sent).hasSize(2);
        var actual = hmg.run(false);
        assertThat(actual.exitCode()).isZero();
        assertThat(new ReportRenderer(actual).text()).contains("concluída com pendências locais");
        assertThat(actual.batches()).hasSize(2).allMatch(b -> b.state() == BatchState.ACCEPTED);
        assertThat(actual.localRejected())
                .containsEntry(Endpoint.STUDENTS, 1L)
                .containsEntry(Endpoint.ENROLLMENTS, 1L);
        assertThat(store.payload(actual.id(), actual.batches().getFirst()))
                .containsExactly(student());
        assertThat(store.payload(actual.id(), actual.batches().getLast()))
                .containsExactly(enrollment());
        assertThat(store.load(uncertain.id())).isEqualTo(uncertain);
        assertThat(store.load(rejected.id())).isEqualTo(rejected);
    }

    @Test
    void productionOrAnotherHostRemainsStrictEvenWithMixedValidAndInvalidRows() {
        input.add(1, new AcademicRecord(Endpoint.STUDENTS, Map.of()));
        for (var strict :
                List.of(
                        configured("production", MEC_TEST),
                        configured("homologation", MEC_TEST + ".example.test"))) {
            assertThat(strict.run(true).exitCode()).isEqualTo(3);
            assertThat(strict.run(false).exitCode()).isEqualTo(3);
        }
        assertThat(destination.sent).isEmpty();
        input.remove(1);
        destination.next = BatchState.UNCERTAIN;
        var production = configured("production", MEC_TEST);
        var previous = production.run(false);
        assertThatThrownBy(() -> production.run(false)).isInstanceOf(OperationException.class);
        var hmg = configured("homologation", MEC_TEST);
        assertThatThrownBy(() -> hmg.run(false)).isInstanceOf(OperationException.class);
        assertThat(store.load(previous.id())).isEqualTo(previous);
        assertThat(destination.sent).hasSize(1);
    }

    @Test
    void homologationPreservesInterruptedManifestAndRefusesAnEntirelyInvalidSelection() {
        var hmg = configured("homologation", MEC_TEST + ":443");
        destination.crash = true;
        assertThatThrownBy(() -> hmg.run(false)).isInstanceOf(SimulatedCrash.class);
        var interrupted = store.list().getFirst();
        assertThat(interrupted.batches().getFirst().state()).isEqualTo(BatchState.IN_FLIGHT);
        destination.crash = false;
        input.removeFirst();
        assertThat(hmg.run(false).phase()).isEqualTo(RunPhase.INVALID);
        assertThat(store.load(interrupted.id())).isEqualTo(interrupted);
        assertThat(destination.sent).hasSize(1);
    }

    @Test
    void rateLimitedHomologationResumesUntouchedEnrollmentsOnly() {
        for (int i = 0; i < 4; i++) {
            var v = new HashMap<>(enrollment().values());
            v.put("identificadorMatricula", "test-" + i);
            input.add(new AcademicRecord(Endpoint.ENROLLMENTS, v));
        }
        var hmg = configured("homologation", MEC_TEST);
        destination.outcomes.put(3, BatchState.REJECTED);
        destination.rateLimitAt = 4;
        var stopped = hmg.run(false);
        assertThat(stopped.exitCode()).isEqualTo(5);
        assertThat(stopped.notices().getLast().retryAfter()).isEqualTo(Instant.EPOCH);
        assertThat(new ReportRenderer(stopped).text())
                .contains("nunca tentadas", "resume --run-id");
        store.save(
                stopped.note(
                        new Notice(
                                "lote",
                                "JE_RATE_LIMIT",
                                "limite",
                                "aguarde",
                                List.of(),
                                clock.instant().plusSeconds(5)),
                        clock.instant()));
        assertThatThrownBy(() -> hmg.resume(stopped.id())).hasMessageContaining("aguardar");
        assertThatThrownBy(() -> hmg.run(false)).hasMessageContaining("aguardar");
        assertThat(destination.sent).hasSize(4);
        var tried =
                stopped.batches()
                        .get(4)
                        .transition(BatchState.IN_FLIGHT)
                        .transition(BatchState.PENDING);
        var before = stopped.replace(tried, RunPhase.UNCERTAIN, clock.instant());
        store.save(before);
        long start = System.nanoTime();
        var after = hmg.resume(before.id());
        assertThat(System.nanoTime() - start).isGreaterThanOrEqualTo(1_000_000_000L);
        assertThat(destination.sent).hasSize(5);
        assertThat(after.batches().subList(0, 5)).isEqualTo(before.batches().subList(0, 5));
        assertThat(after.batches().getLast().state()).isEqualTo(BatchState.ACCEPTED);
        assertThat(after.exitCode()).isEqualTo(5);
        assertThatThrownBy(() -> hmg.resume(after.id())).isInstanceOf(OperationException.class);
    }

    @Test
    void productionCannotResumeAroundARateLimitedBatch() {
        var fields = new HashMap<>(enrollment().values());
        fields.put("identificadorMatricula", "next");
        input.add(new AcademicRecord(Endpoint.ENROLLMENTS, fields));
        destination.rateLimitAt = 2;
        var production = configured("production", MEC_TEST);
        var paused = production.run(false);
        assertThatThrownBy(() -> production.resume(paused.id()))
                .isInstanceOf(OperationException.class);
        assertThat(destination.sent).hasSize(2);
    }

    @Test
    void invalidStudentPreventsAllRemoteSideEffects() {
        input.set(0, new AcademicRecord(Endpoint.STUDENTS, Map.of("cpfEstudante", "invalid")));
        RunManifest run = service.run(false);
        assertThat(run.phase()).isEqualTo(RunPhase.INVALID);
        assertThat(run.localRejected())
                .containsEntry(Endpoint.STUDENTS, 1L)
                .containsEntry(Endpoint.ENROLLMENTS, 1L);
        assertThat(destination.sent).isEmpty();
        assertThat(destination.authentications).isZero();
    }

    @Test
    void invalidRecordsKeepReadableSourceReferencesWithoutTruncation() {
        input.clear();
        for (int i = 0; i < 102; i++) {
            input.add(
                    new AcademicRecord(
                            Endpoint.STUDENTS,
                            Map.of("cpfEstudante", "invalid"),
                            "opaque-hash-" + i));
        }
        RunManifest run = service.run(true);
        assertThat(run.localRejected()).containsEntry(Endpoint.STUDENTS, 102L);
        assertThat(run.validation().unidentifiedStudents()).isEqualTo(102);
        assertThat(run.validation().distinctStudents()).isZero();
        assertThat(run.notices()).hasSizeGreaterThanOrEqualTo(102);
        assertThat(run.notices().getFirst().reference())
                .isEqualTo("estudantes/referencia-opaque-hash-0");
        assertThat(run.notices())
                .anyMatch(
                        notice ->
                                notice.reference().equals("estudantes/referencia-opaque-hash-101"));
        assertThat(destination.sent).isEmpty();
    }

    @Test
    void groupsIssuesAcrossRowsWithTheSameValidStudentKey() {
        input.clear();
        for (String missing : List.of("sexo", "dataAtualizacaoCadastro")) {
            var values = new HashMap<>(student().values());
            values.remove(missing);
            input.add(new AcademicRecord(Endpoint.STUDENTS, values));
        }
        var run = service.run(true);
        assertThat(run.localRejected()).containsEntry(Endpoint.STUDENTS, 2L);
        assertThat(run.validation().distinctStudents()).isOne();
        assertThat(run.validation().sexAndUpdate()).isOne();
    }

    @Test
    void uncertainStudentBlocksEnrollmentResumeAndNewCycles() {
        destination.next = BatchState.UNCERTAIN;
        RunManifest run = service.run(false);
        assertThat(run.phase()).isEqualTo(RunPhase.UNCERTAIN);
        assertThat(destination.sent).containsExactly(Endpoint.STUDENTS);
        assertThatThrownBy(() -> service.run(false)).isInstanceOf(OperationException.class);
        assertThatThrownBy(() -> service.resume(run.id())).isInstanceOf(OperationException.class);
        assertThat(service.run(true).phase()).isEqualTo(RunPhase.SIMULATED);
        assertThat(store.load(run.id())).isEqualTo(run);
        assertThatThrownBy(() -> service.close(run.id(), "cancelamento"))
                .isInstanceOf(OperationException.class);
        assertThat(destination.sent).hasSize(1);
    }

    @Test
    void reconciliationDoesNotSendAndResumeSkipsConfirmedBatch() {
        destination.next = BatchState.UNCERTAIN;
        RunManifest run = service.run(false);
        RunManifest resolved =
                service.resolve(
                        run.id(),
                        run.batches().getFirst().id(),
                        "accepted",
                        "operador",
                        "protocolo-123");
        assertThat(destination.sent).hasSize(1);
        assertThat(resolved.resolutions()).hasSize(1);
        destination.next = BatchState.ACCEPTED;
        input.clear();
        RunManifest resumed = service.resume(run.id());
        assertThat(resumed.phase()).isEqualTo(RunPhase.COMPLETED);
        assertThat(destination.sent).containsExactly(Endpoint.STUDENTS, Endpoint.ENROLLMENTS);
    }

    @Test
    void contextMismatchPreventsMovingPendingBatchesToAnotherTarget() {
        destination.failAuthentication = true;
        RunManifest run = service.run(false);
        var other =
                new IntegrationService(
                        source,
                        destination,
                        store,
                        new RecordValidator(clock),
                        clock,
                        new RunSettings(
                                new RunIdentity(
                                        "UFRN",
                                        "production",
                                        "https://other.test",
                                        "mec-v1-doc-v5"),
                                1,
                                "0.1.0"));
        assertThatThrownBy(() -> other.resume(run.id())).isInstanceOf(OperationException.class);
        assertThat(destination.sent).isEmpty();
    }

    @Test
    void closingAndResolvingEnforceContextAndAuditReferences() {
        destination.next = BatchState.UNCERTAIN;
        var run = service.run(false);
        var other =
                new IntegrationService(
                        source,
                        destination,
                        store,
                        new RecordValidator(clock),
                        clock,
                        new RunSettings(
                                new RunIdentity(
                                        "other",
                                        "homologation",
                                        "https://example.test",
                                        "mec-v1-doc-v5"),
                                1,
                                "0.1.0"));
        String batch = run.batches().getFirst().id();
        assertThatThrownBy(() -> other.close(run.id(), "reason")).hasMessageContaining("divergem");
        assertThatThrownBy(() -> other.resolve(run.id(), batch, "accepted", "operator", "ref"))
                .hasMessageContaining("divergem");
        assertThatThrownBy(() -> service.close(run.id(), " ")).hasMessageContaining("auditoria");
        assertThatThrownBy(() -> service.resolve(run.id(), batch, "accepted", "operator", " "))
                .hasMessageContaining("auditoria");
        service.resolve(run.id(), batch, "not-applied", "x".repeat(200), "ref");
        destination.next = BatchState.ACCEPTED;
        assertThat(service.resume(run.id()).phase()).isEqualTo(RunPhase.COMPLETED);
    }

    @Test
    void rejectedBatchIsNotRetriedAndCloseIsIrreversible() {
        destination.next = BatchState.REJECTED;
        RunManifest run = service.run(false);
        assertThat(run.phase()).isEqualTo(RunPhase.REJECTED);
        assertThatThrownBy(() -> service.resume(run.id())).isInstanceOf(OperationException.class);
        assertThat(service.close(run.id(), "corrigir na origem").phase())
                .isEqualTo(RunPhase.CLOSED);
        assertThatThrownBy(() -> service.resume(run.id())).isInstanceOf(OperationException.class);
    }

    @Test
    void confirmedRejectionsDoNotStopTheRemainingBatches() {
        for (int index = 1; index < 5; index++) {
            var fields = new HashMap<>(enrollment().values());
            fields.put("identificadorMatricula", "TEST-" + index);
            input.add(new AcademicRecord(Endpoint.ENROLLMENTS, fields));
        }
        destination.outcomes.put(3, BatchState.REJECTED);
        destination.outcomes.put(5, BatchState.REJECTED);

        RunManifest run = service.run(false);

        assertThat(destination.sent)
                .containsExactly(
                        Endpoint.STUDENTS,
                        Endpoint.ENROLLMENTS,
                        Endpoint.ENROLLMENTS,
                        Endpoint.ENROLLMENTS,
                        Endpoint.ENROLLMENTS,
                        Endpoint.ENROLLMENTS);
        assertThat(run.phase()).isEqualTo(RunPhase.REJECTED);
        assertThat(run.batches())
                .extracting(BatchDescriptor::state)
                .containsExactly(
                        BatchState.ACCEPTED,
                        BatchState.ACCEPTED,
                        BatchState.REJECTED,
                        BatchState.ACCEPTED,
                        BatchState.REJECTED,
                        BatchState.ACCEPTED);
    }

    @Test
    void mixedRejectionsAndUncertaintyKeepDistinctStatesAfterResume() {
        var other = new HashMap<>(student().values());
        other.put("cpfEstudante", "11144477735");
        input.add(1, new AcademicRecord(Endpoint.STUDENTS, other));
        destination.outcomes.put(1, BatchState.UNCERTAIN);
        destination.outcomes.put(2, BatchState.REJECTED);
        var run = service.run(false);
        assertThat(run.exitCode()).isEqualTo(5);
        assertThat(run.batches())
                .extracting(BatchDescriptor::state)
                .containsExactly(BatchState.UNCERTAIN, BatchState.REJECTED, BatchState.BLOCKED);
        service.resolve(run.id(), run.batches().getFirst().id(), "accepted", "op", "protocol");
        var resumed = service.resume(run.id());
        assertThat(resumed.exitCode()).isEqualTo(3);
        assertThat(resumed.batches())
                .extracting(BatchDescriptor::state)
                .containsExactly(BatchState.ACCEPTED, BatchState.REJECTED, BatchState.ACCEPTED);
        assertThat(destination.sent)
                .containsExactly(Endpoint.STUDENTS, Endpoint.STUDENTS, Endpoint.ENROLLMENTS);
    }

    @Test
    void fullModeRejectsDuplicateInternalReferencesBeforeAnySubmission() {
        input.set(0, new AcademicRecord(Endpoint.STUDENTS, student().values(), "ref"));
        var other = new HashMap<>(student().values());
        other.put("cpfEstudante", "11144477735");
        input.add(1, new AcademicRecord(Endpoint.STUDENTS, other, "ref"));
        assertThat(service.run(false).phase()).isEqualTo(RunPhase.EXTRACTION_FAILED);
        assertThat(destination.sent).isEmpty();
    }

    @Test
    void crashAfterInFlightIsRecoveredAsUncertainWithoutSendingAgain() {
        destination.crash = true;
        assertThatThrownBy(() -> service.run(false)).isInstanceOf(SimulatedCrash.class);
        var run = store.list().getFirst();
        assertThat(run.batches().getFirst().state()).isEqualTo(BatchState.IN_FLIGHT);
        assertThatThrownBy(() -> service.resume(run.id())).isInstanceOf(OperationException.class);
        assertThat(store.load(run.id()).phase()).isEqualTo(RunPhase.UNCERTAIN);
        assertThat(destination.sent).hasSize(1);
    }

    @Test
    void incompleteExtractionCannotSendOrResume() {
        AcademicSource broken =
                new AcademicSource() {
                    public Map<Endpoint, String> fingerprints() {
                        return Map.of();
                    }

                    public void extract(Consumer<AcademicRecord> sink) {
                        sink.accept(student());
                        throw new OperationException("SOURCE", "Falha na origem.", 4);
                    }
                };
        var run =
                new IntegrationService(
                                broken,
                                destination,
                                store,
                                new RecordValidator(clock),
                                clock,
                                settings)
                        .run(false);
        assertThat(run.phase()).isEqualTo(RunPhase.EXTRACTION_FAILED);
        assertThat(destination.sent).isEmpty();
        assertThatThrownBy(() -> service.resume(run.id())).isInstanceOf(OperationException.class);
    }

    @Test
    void interruptionBetweenConfirmedBatchesIsResumableRatherThanUncertain() {
        RunManifest completed = service.run(false);
        var batches = new ArrayList<>(completed.batches());
        var enrollment = batches.getLast();
        batches.set(
                batches.size() - 1,
                new BatchDescriptor(
                        enrollment.id(),
                        enrollment.endpoint(),
                        enrollment.count(),
                        enrollment.sha256(),
                        BatchState.PENDING,
                        0));
        RunManifest interrupted = completed.update(RunPhase.RUNNING, batches, clock.instant());
        store.save(interrupted);
        assertThat(interrupted.exitCode()).isEqualTo(4);
        var report = ExecutionReport.from(interrupted);
        assertThat(report.counts().get(Endpoint.ENROLLMENTS).uncertain()).isZero();
        assertThat(new ReportRenderer(interrupted).text())
                .contains("./integrador-je resume --run-id " + interrupted.id())
                .doesNotContain("./integrador-je resolve");
        assertThat(service.resume(interrupted.id()).phase()).isEqualTo(RunPhase.COMPLETED);
    }

    static final class SimulatedCrash extends Error {
        private static final long serialVersionUID = 1L;
    }

    static final class FakeDestination implements JeDestination {
        final MemoryStore store;
        final List<Endpoint> sent = new ArrayList<>();
        final Map<Integer, BatchState> outcomes = new HashMap<>();
        BatchState next = BatchState.ACCEPTED;
        int rateLimitAt;
        boolean failAuthentication;
        boolean crash;
        int authentications;

        FakeDestination(MemoryStore store) {
            this.store = store;
        }

        public void authenticate() {
            authentications++;
            if (failAuthentication) {
                throw new OperationException("AUTH", "Falha de autenticação.", 4);
            }
        }

        public DeliveryResult send(Endpoint endpoint, List<AcademicRecord> records) {
            assertThat(store.list().getLast().batches())
                    .anyMatch(
                            batch ->
                                    batch.endpoint() == endpoint
                                            && batch.state() == BatchState.IN_FLIGHT);
            sent.add(endpoint);
            if (crash) {
                throw new SimulatedCrash();
            }
            if (sent.size() == rateLimitAt) {
                return new DeliveryResult(
                        BatchState.UNCERTAIN,
                        429,
                        List.of(
                                new Notice(
                                        "lote",
                                        "JE_RATE_LIMIT",
                                        "limite",
                                        "aguarde",
                                        List.of(),
                                        Instant.EPOCH)));
            }
            BatchState result = outcomes.getOrDefault(sent.size(), next);
            return new DeliveryResult(result, result == BatchState.ACCEPTED ? 200 : 400, List.of());
        }
    }

    static final class MemoryStore implements ExecutionStore {
        final Map<String, RunManifest> runs = new LinkedHashMap<>();
        final Map<String, List<AcademicRecord>> payloads = new HashMap<>();

        public Lease lock() {
            return () -> {};
        }

        public List<RunManifest> list() {
            return List.copyOf(runs.values());
        }

        public RunManifest load(String id) {
            return runs.get(id);
        }

        public void save(RunManifest manifest) {
            runs.put(manifest.id(), manifest);
        }

        public BatchDescriptor prepare(
                String runId, Endpoint endpoint, int index, List<AcademicRecord> rows) {
            String id = endpoint.path() + "-" + index;
            payloads.put(runId + "/" + id, List.copyOf(rows));
            return new BatchDescriptor(
                    id, endpoint, rows.size(), "hash-" + id, BatchState.PENDING, 0);
        }

        public List<AcademicRecord> payload(String runId, BatchDescriptor batch) {
            return payloads.get(runId + "/" + batch.id());
        }
    }

    @Test
    void duplicatesAndExcessiveInvalidRowsNeverReachJe() {
        input.add(student());
        input.add(enrollment());
        var run = service.run(false);
        assertThat(run.localRejected())
                .containsEntry(Endpoint.STUDENTS, 1L)
                .containsEntry(Endpoint.ENROLLMENTS, 1L);
        assertThat(run.notices())
                .extracting(Notice::code)
                .contains("DUPLICATE_STUDENT", "DUPLICATE_ENROLLMENT");
        assertThat(destination.sent).isEmpty();
        input.clear();
        for (int i = 0; i < 102; i++) {
            input.add(new AcademicRecord(Endpoint.STUDENTS, Map.of()));
        }
        run = service.run(false);
        assertThat(run.notices()).hasSizeGreaterThanOrEqualTo(102);
        assertThat(run.notices())
                .anyMatch(notice -> notice.reference().equals("estudantes/registro-102"));
        assertThat(run.localRejected()).containsEntry(Endpoint.STUDENTS, 102L);
        assertThat(run.validation().unidentifiedStudents()).isEqualTo(102);
        assertThat(run.validation().distinctStudents()).isZero();
    }

    @Test
    void notAppliedResolutionRequiresAuditAndAllowsOnlyExplicitResume() {
        destination.next = BatchState.UNCERTAIN;
        var run = service.run(false);
        String batch = run.batches().getFirst().id();
        assertThatThrownBy(() -> service.resolve(run.id(), batch, "wrong", "op", "ref"))
                .isInstanceOf(OperationException.class);
        assertThatThrownBy(() -> service.resolve(run.id(), "missing", "accepted", "op", "ref"))
                .isInstanceOf(OperationException.class);
        for (String invalid : new String[] {null, " ", "x".repeat(201), "line\nbreak"}) {
            assertThatThrownBy(() -> service.resolve(run.id(), batch, "accepted", invalid, "ref"))
                    .isInstanceOf(OperationException.class);
        }
        var resolved = service.resolve(run.id(), batch, "not-applied", "op", "external-ref");
        assertThat(resolved.batches().getFirst().state()).isEqualTo(BatchState.PENDING);
        assertThat(destination.sent).hasSize(1);
        assertThatThrownBy(() -> service.resolve(run.id(), batch, "accepted", "op", "ref"))
                .isInstanceOf(OperationException.class);
        destination.next = BatchState.ACCEPTED;
        assertThat(service.resume(run.id()).phase()).isEqualTo(RunPhase.COMPLETED);
        assertThatThrownBy(() -> service.close(run.id(), "already complete"))
                .isInstanceOf(OperationException.class);
    }

    @Test
    void oneHundredAndOneRecordsAreSplitAndDependencyIsPreserved() {
        input.clear();
        input.add(student());
        for (int i = 0; i < 101; i++) {
            var fields = new HashMap<>(enrollment().values());
            fields.put("identificadorMatricula", "fixture-" + i);
            input.add(new AcademicRecord(Endpoint.ENROLLMENTS, fields));
        }
        var configured = new RunSettings(settings.identity(), 100, "0.1.0");
        var run =
                new IntegrationService(
                                source,
                                destination,
                                store,
                                new RecordValidator(clock),
                                clock,
                                configured)
                        .run(false);
        assertThat(run.batches()).extracting(BatchDescriptor::count).containsExactly(1, 100, 1);
        assertThat(run.batches())
                .allMatch(batch -> batch.id().matches(batch.endpoint().path() + "-[1-9][0-9]*"));
        assertThat(run.batches()).extracting(BatchDescriptor::id).doesNotHaveDuplicates();
        assertThat(destination.sent)
                .containsExactly(Endpoint.STUDENTS, Endpoint.ENROLLMENTS, Endpoint.ENROLLMENTS);
        assertThat(run.phase()).isEqualTo(RunPhase.COMPLETED);
    }
}
