package br.ufrn.sti.je.cli;

import static org.assertj.core.api.Assertions.assertThat;

import br.ufrn.sti.je.application.model.BatchDescriptor;
import br.ufrn.sti.je.application.model.BatchState;
import br.ufrn.sti.je.domain.model.Endpoint;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class VerboseProgressTest {
    private final ByteArrayOutputStream output = new ByteArrayOutputStream();
    private final VerboseProgress progress =
            new VerboseProgress(
                    new PrintStream(output, true, StandardCharsets.UTF_8),
                    Clock.fixed(Instant.parse("2026-10-29T15:00:00Z"), ZoneOffset.UTC));
    private final BatchDescriptor batch =
            new BatchDescriptor(
                    "estudantes-1",
                    Endpoint.STUDENTS,
                    100,
                    "hash-nao-publicado",
                    BatchState.PENDING,
                    0);

    @ParameterizedTest
    @CsvSource({
        "ACCEPTED,200,aceito",
        "REJECTED,422,rejeitado",
        "PENDING,403,pendente",
        "UNCERTAIN,503,resultado incerto",
        "IN_FLIGHT,0,resultado incerto"
    })
    void reportsStatusOutcomeCountsAndDurationWithoutDumpingBatch(
            BatchState state, int status, String outcome) {
        progress.received(batch, state, status, 42);
        assertThat(output.toString(StandardCharsets.UTF_8))
                .contains(
                        "[15:00:00] [progresso]", "estudantes-1", outcome, "100 registros", "42 ms")
                .contains(status == 0 ? "sem resposta HTTP" : "HTTP " + status)
                .doesNotContain("hash-nao-publicado", "HTTP 0");
    }

    @Test
    void missingAuthenticationResponseIsNotReportedAsHttpSuccess() {
        progress.authenticated(0, false, 23);
        assertThat(output.toString(StandardCharsets.UTF_8))
                .contains("sem resposta HTTP", "não confirmada", "23 ms")
                .doesNotContain("HTTP 0", "HTTP 200");
    }
}
