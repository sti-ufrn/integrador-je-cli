package br.ufrn.sti.je.cli;

import static org.assertj.core.api.Assertions.assertThat;

import br.ufrn.sti.je.testing.ComposeDatabase;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MariaDbCliIT {
    private static final ComposeDatabase DATABASE = new ComposeDatabase("mariadb");
    @TempDir Path directory;

    private static final String STUDENTS =
            """
            SELECT '52998224725' AS `cpfEstudante`, 'Pessoa Fictícia' AS `nomeCivilEstudante`,
              NULL AS `nomeSocialEstudante`, NULL AS `nomeMae`, '2408102' AS `municipioResidenciaEstudante`,
              0 AS `racaCor`, 1 AS `sexo`, JSON_ARRAY(0) AS `tiposDeficiencia`, '2026-10-29T12:00:00Z' AS `dataAtualizacaoCadastro`,
              CAST('2000-01-01' AS DATE) AS `dataNascimentoEstudante`,
              'id-interno-ficticio' AS `__source_reference`
            """;
    private static final String ENROLLMENTS =
            """
            SELECT '52998224725' AS `cpfEstudante`, '123' AS `identificadorCurso`,
              'TEST-001' AS `identificadorMatricula`, 1 AS `turno`,
              2 AS `situacaoVinculo`, 0 AS `resultadoBiopsicossocial`,
              CAST('2020-01-01' AS DATE) AS `dataMatricula`, CAST('2026-01-01' AS DATE) AS `dataSituacaoVinculo`,
              'enrollment-fixture' AS `__source_reference`
            """;

    @BeforeAll
    static void start() {
        DATABASE.start();
    }

    @AfterAll
    static void stop() {
        DATABASE.stop();
    }

    @Test
    void executesBothQueriesFromOneMariaDbAndReportsOpaqueInvalidReference() throws Exception {
        Map<String, String> environment = environment("https://example.test");
        Path students = directory.resolve("students.sql");
        var output = new ByteArrayOutputStream();
        var error = new ByteArrayOutputStream();
        assertThat(
                        CliApplication.execute(
                                new String[] {"run", "--dry-run", "--format", "json"},
                                new PrintStream(output, true, StandardCharsets.UTF_8),
                                new PrintStream(error, true, StandardCharsets.UTF_8),
                                environment,
                                directory.resolve(".env")))
                .isZero();
        assertThat(output.toString(StandardCharsets.UTF_8))
                .contains("simulação", "estudantes", "matriculas")
                .doesNotContain("id-interno-ficticio", "52998224725");
        Files.writeString(students, STUDENTS.replace("'Pessoa Fictícia'", "'X'"));
        output.reset();
        assertThat(
                        CliApplication.execute(
                                new String[] {"run", "--dry-run", "--format", "json"},
                                new PrintStream(output, true, StandardCharsets.UTF_8),
                                new PrintStream(error, true, StandardCharsets.UTF_8),
                                environment,
                                directory.resolve(".env")))
                .isEqualTo(3);
        assertThat(output.toString(StandardCharsets.UTF_8))
                .contains("referencia-id-interno-ficticio")
                .doesNotContain("52998224725");
        var report =
                tools.jackson.databind.json.JsonMapper.builder()
                        .build()
                        .readTree(output.toByteArray());
        assertThat(report.path("incremental").asBoolean()).isFalse();
        var csv =
                directory.resolve("state/runs/" + report.path("runId").asString() + "/pending.csv");
        assertThat(Files.readString(csv))
                .contains("id-interno-ficticio", "nomeCivilEstudante", "pendencia_local")
                .doesNotContain("52998224725");
    }

    private Map<String, String> environment(String target) throws Exception {
        Path students = directory.resolve("students.sql");
        Path enrollments = directory.resolve("enrollments.sql");
        Files.writeString(students, STUDENTS);
        Files.writeString(enrollments, ENROLLMENTS);
        return Map.ofEntries(
                Map.entry("JE_INSTITUTION", "fixture"),
                Map.entry("JE_BASE_URL", target),
                Map.entry("JE_STATE_DIR", directory.resolve("state").toString()),
                Map.entry(
                        "SOURCE_JDBC_URL",
                        "jdbc:mariadb://"
                                + DATABASE.getHost()
                                + ":"
                                + DATABASE.getMappedPort(3306)
                                + "/fixture?sslMode=disable"),
                Map.entry("SOURCE_USERNAME", "root"),
                Map.entry("SOURCE_PASSWORD", "fixture"),
                Map.entry("SOURCE_STUDENTS_QUERY", students.toString()),
                Map.entry("SOURCE_ENROLLMENTS_QUERY", enrollments.toString()),
                Map.entry("JE_USERNAME", "fixture"),
                Map.entry("JE_PASSWORD", "fixture"));
    }

    @Test
    void sendsMariaDbRecordsToLocalJeInDependencyOrder() throws Exception {
        try (var server = LocalJeServer.start(directory)) {
            var output = new ByteArrayOutputStream();
            var error = new ByteArrayOutputStream();
            var environment = environment(server.target());
            assertThat(
                            CliApplication.execute(
                                    new String[] {"run", "--verbose", "--format", "json"},
                                    new PrintStream(output, true, StandardCharsets.UTF_8),
                                    new PrintStream(error, true, StandardCharsets.UTF_8),
                                    environment,
                                    directory.resolve(".env")))
                    .isZero();
            assertThat(server.paths())
                    .containsExactly(
                            "/api/recebimento/auth/login",
                            "/api/v1/recebimento/estudantes",
                            "/api/v1/recebimento/matriculas");
            assertThat(server.bodies())
                    .allMatch(
                            body ->
                                    !body.contains("__source_reference")
                                            && !body.contains("id-interno-ficticio"));
            assertThat(
                            output.toString(StandardCharsets.UTF_8)
                                    + error.toString(StandardCharsets.UTF_8))
                    .doesNotContain(
                            "id-interno-ficticio", "52998224725", "accessToken", "synthetic");
        }
    }
}
