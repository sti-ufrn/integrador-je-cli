package br.ufrn.sti.je.application.query;

import static org.assertj.core.api.Assertions.assertThat;

import br.ufrn.sti.je.application.model.BatchDescriptor;
import br.ufrn.sti.je.application.model.BatchState;
import br.ufrn.sti.je.application.model.ContentHash;
import br.ufrn.sti.je.application.model.Notice;
import br.ufrn.sti.je.application.model.OperationException;
import br.ufrn.sti.je.application.model.RunIdentity;
import br.ufrn.sti.je.application.model.RunManifest;
import br.ufrn.sti.je.application.model.RunPhase;
import br.ufrn.sti.je.domain.model.Endpoint;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ExecutionReportTest {
    private RunManifest manifest(RunPhase phase, boolean dryRun) {
        var batches =
                List.of(
                        new BatchDescriptor(
                                "estudantes-1", Endpoint.STUDENTS, 2, "h1", BatchState.ACCEPTED, 1),
                        new BatchDescriptor(
                                "estudantes-2", Endpoint.STUDENTS, 1, "h2", BatchState.REJECTED, 1),
                        new BatchDescriptor(
                                "estudantes-3",
                                Endpoint.STUDENTS,
                                1,
                                "h3",
                                BatchState.IN_FLIGHT,
                                1),
                        new BatchDescriptor(
                                "estudantes-4",
                                Endpoint.STUDENTS,
                                1,
                                "h4",
                                BatchState.UNCERTAIN,
                                1),
                        new BatchDescriptor(
                                "estudantes-5", Endpoint.STUDENTS, 1, "h5", BatchState.PENDING, 0),
                        new BatchDescriptor(
                                "matriculas-6",
                                Endpoint.ENROLLMENTS,
                                2,
                                "h6",
                                BatchState.PENDING,
                                0));
        return new RunManifest(
                "fixture",
                new RunIdentity("UFRN", "homologation", "https://example.test", "v2"),
                "0.1.0",
                dryRun,
                Instant.EPOCH,
                Instant.EPOCH.plusSeconds(3),
                phase,
                phase == RunPhase.SIMULATED ? List.of() : batches,
                Map.of(Endpoint.STUDENTS, 7L, Endpoint.ENROLLMENTS, 2L),
                phase == RunPhase.SIMULATED ? Map.of() : Map.of(Endpoint.STUDENTS, 1L),
                Map.of(Endpoint.STUDENTS, "query-hash"),
                List.of(
                        new Notice(
                                "estudantes-2",
                                "JE_VALIDATION",
                                "Dado inválido.",
                                "Corrigir origem.")),
                List.of());
    }

    @Test
    void countsSeparateRejectionPendingUncertaintyAndEndpoints() {
        var renderer = new ReportRenderer(manifest(RunPhase.UNCERTAIN, false));
        var report = renderer.report();
        assertThat(report.counts().get(Endpoint.STUDENTS))
                .isEqualTo(new ExecutionReport.Counts(7, 2, 1, 1, 1, 2, 4));
        assertThat(report.counts().get(Endpoint.ENROLLMENTS))
                .isEqualTo(new ExecutionReport.Counts(2, 0, 0, 0, 2, 0, 0));
        assertThat(report.durationSeconds()).isEqualTo(3);
        assertThat(report.exitCode()).isEqualTo(5);
        assertThat(renderer.markdown())
                .contains(
                        "| Estudantes | 7 | 2 | 1 | 1 | 1 | 2 | 4 |",
                        "| Matrículas | 2 | 0 | 0 | 0 | 2 | 0 | 0 |",
                        "Corrigir origem.",
                        "query-hash",
                        "./integrador-je resolve --run-id fixture --batch-id estudantes-3",
                        "./integrador-je resolve --run-id fixture --batch-id estudantes-4");
        assertThat(renderer.text())
                .contains("Estudantes: 7 lidos, 2 aceitos", "Ocorrências:", "Próxima ação:")
                .doesNotContain("| ---", "| Estudantes |");
    }

    @Test
    void recoveryInstructionsMatchSimulationRejectionAndCompletion() {
        var simulation = manifest(RunPhase.SIMULATED, true);
        assertThat(RecoveryGuidance.next(simulation))
                .contains("Somente com autorização")
                .endsWith("./integrador-je run");
        var mixed = manifest(RunPhase.PAUSED, false);
        assertThat(RecoveryGuidance.next(mixed))
                .contains("--batch-id estudantes-3", "--batch-id estudantes-4", "Não reenvie")
                .doesNotContain(
                        "--batch-id estudantes-2",
                        "./integrador-je close",
                        "./integrador-je resume");
        var rejected = mixed.update(RunPhase.PAUSED, mixed.batches().subList(0, 2), Instant.EPOCH);
        assertThat(RecoveryGuidance.next(rejected))
                .contains(
                        "./integrador-je close --run-id fixture --reason \"\"",
                        "já aceitos",
                        "run --dry-run")
                .doesNotContain("./integrador-je resume");
        assertThat(RecoveryGuidance.next(manifest(RunPhase.PREPARING, true)))
                .contains("incompleta", "./integrador-je close --run-id fixture");
        assertThat(RecoveryGuidance.next(manifest(RunPhase.COMPLETED, false)))
                .doesNotContain("./integrador-je");
    }

    @Test
    void failedSimulationNeverRecommendsSending() {
        for (RunPhase phase : List.of(RunPhase.INVALID, RunPhase.EXTRACTION_FAILED)) {
            assertThat(RecoveryGuidance.next(manifest(phase, true)))
                    .contains("Nenhum registro foi enviado")
                    .endsWith("./integrador-je run --dry-run")
                    .doesNotContain(
                            "autorização", "./integrador-je resume", "./integrador-je close");
        }
    }

    @Test
    void attemptsCountOnlyEntryIntoInFlightAndHashMatchesKnownVector() {
        var batch =
                new BatchDescriptor(
                        "estudantes-1", Endpoint.STUDENTS, 1, "hash", BatchState.PENDING, 0);
        batch =
                batch.transition(BatchState.IN_FLIGHT)
                        .transition(BatchState.UNCERTAIN)
                        .transition(BatchState.PENDING);
        assertThat(batch.attempts()).isEqualTo(1);
        assertThat(batch.transition(BatchState.IN_FLIGHT).attempts()).isEqualTo(2);
        assertThat(ContentHash.sha256("abc".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        var failure = new OperationException("CODE", "Mensagem segura.", 4);
        assertThat(failure.code()).isEqualTo("CODE");
        assertThat(failure.exitCode()).isEqualTo(4);
    }
}
