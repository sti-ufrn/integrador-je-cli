package br.ufrn.sti.je.cli;

import static org.assertj.core.api.Assertions.assertThat;

import br.ufrn.sti.je.domain.model.Endpoint;
import br.ufrn.sti.je.testing.ComposeDatabase;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class SharedFixtureIT {
    @TempDir Path directory;

    @Test
    void postgresql() throws Exception {
        verifyBatches("postgresql");
    }

    @Test
    void mariadb() throws Exception {
        verifyBatches("mariadb");
    }

    private void verifyBatches(String engine) throws Exception {
        var database = new ComposeDatabase(engine);
        database.startWithFixture();
        try (var je = LocalJeServer.start(directory)) {
            Path fixture =
                    Path.of(
                            System.getProperty("project.root"),
                            "integrador-je-cli/src/test/resources/sql/academic");
            var environment =
                    Map.ofEntries(
                            Map.entry("JE_BASE_URL", je.target()),
                            Map.entry("JE_INSTITUTION", "fixture"),
                            Map.entry("JE_USERNAME", "fixture"),
                            Map.entry("JE_PASSWORD", "fixture"),
                            Map.entry("JE_BATCH_SIZE", "100"),
                            Map.entry("JE_STATE_DIR", directory.resolve("state").toString()),
                            Map.entry("SOURCE_JDBC_URL", database.getJdbcUrl()),
                            Map.entry("SOURCE_USERNAME", "fixture_reader"),
                            Map.entry("SOURCE_PASSWORD", "fixture"),
                            Map.entry(
                                    "SOURCE_STUDENTS_QUERY",
                                    fixture.resolve(engine).resolve("students-mec.sql").toString()),
                            Map.entry(
                                    "SOURCE_ENROLLMENTS_QUERY",
                                    fixture.resolve("enrollments-mec.sql").toString()));
            var diagnosis = new ByteArrayOutputStream();
            var sink = new PrintStream(diagnosis, true, StandardCharsets.UTF_8);
            var legacy = new HashMap<>(environment);
            legacy.put(
                    "SOURCE_STUDENTS_QUERY",
                    fixture.resolve(engine).resolve("students.sql").toString());
            legacy.put("SOURCE_ENROLLMENTS_QUERY", fixture.resolve("enrollments.sql").toString());
            assertThat(
                            CliApplication.execute(
                                    new String[] {"--test-conn"},
                                    sink,
                                    sink,
                                    legacy,
                                    directory.resolve(".env")))
                    .isEqualTo(2);
            assertThat(diagnosis.toString(StandardCharsets.UTF_8))
                    .contains("Faltam sexo, dataAtualizacaoCadastro", "colunas extras");
            diagnosis.reset();
            assertThat(
                            CliApplication.execute(
                                    new String[] {"--test-conn"},
                                    sink,
                                    sink,
                                    environment,
                                    directory.resolve(".env")))
                    .as(diagnosis.toString(StandardCharsets.UTF_8))
                    .isZero();
            assertThat(diagnosis.toString(StandardCharsets.UTF_8))
                    .contains(
                            "[OK         ] Origem",
                            "[OK         ] Swagger JE",
                            "[OK         ] Autenticação JE: login confirmado (HTTP 200)",
                            "[OK         ] Consulta de estudantes",
                            "[OK         ] Consulta de matrículas");
            assertThat(je.paths())
                    .containsExactly(
                            "/api/recebimento/swagger-ui/index.html",
                            "/api/recebimento/auth/login",
                            "/api/recebimento/swagger-ui/index.html",
                            "/api/recebimento/auth/login");
            je.paths().clear();
            je.bodies().clear();
            assertThat(directory.resolve("state")).doesNotExist();
            verifyInvalidDryRun(environment);
            assertThat(je.paths()).isEmpty();
            var output = new ByteArrayOutputStream();
            int code =
                    CliApplication.execute(
                            new String[] {"run", "--format", "json"},
                            new PrintStream(output, true, StandardCharsets.UTF_8),
                            System.err,
                            environment,
                            directory.resolve(".env"));
            assertThat(code).isZero();
            assertThat(je.paths())
                    .containsExactly(
                            "/api/recebimento/auth/login",
                            "/api/v1/recebimento/estudantes",
                            "/api/v1/recebimento/estudantes",
                            "/api/v1/recebimento/matriculas",
                            "/api/v1/recebimento/matriculas");
            var json = JsonMapper.builder().build();
            try (var stream = getClass().getResourceAsStream("/mec-openapi.json")) {
                var spec = json.readTree(stream);
                for (int index = 1; index < je.paths().size(); index++) {
                    var endpoint = index <= 2 ? Endpoint.STUDENTS : Endpoint.ENROLLMENTS;
                    assertPayload(
                            spec,
                            je.paths().get(index),
                            endpoint,
                            json.readTree(je.bodies().get(index)));
                }
            }
            assertThat(je.bodies().subList(1, 5))
                    .extracting(body -> json.readTree(body).size())
                    .containsExactly(100, 5, 100, 5);
            var counts = json.readTree(output.toByteArray()).path("counts");
            assertThat(counts.path("STUDENTS").path("accepted").asInt()).isEqualTo(105);
            assertThat(counts.path("ENROLLMENTS").path("accepted").asInt()).isEqualTo(105);
            ParallelScenario.verify(directory, je, environment);
        } finally {
            database.stop();
        }
    }

    private void verifyInvalidDryRun(Map<String, String> environment) throws Exception {
        var env = new HashMap<>(environment);
        Path original = Path.of(env.get("SOURCE_STUDENTS_QUERY"));
        var sql =
                Files.readString(original)
                        .replace("civil_name AS", "'A " + "b".repeat(98) + "' AS")
                        .replace("1 AS \"sexo\"", "2 AS \"sexo\"")
                        .replace("2026-10-29T", "2099-10-29T");
        Path modified = Files.writeString(directory.resolve("students.sql"), sql);
        env.put("SOURCE_STUDENTS_QUERY", modified.toString());
        var output = new ByteArrayOutputStream();
        var sink = new PrintStream(output, true, StandardCharsets.UTF_8);
        int code =
                CliApplication.execute(
                        new String[] {"run", "--dry-run", "--format", "json"},
                        sink,
                        System.err,
                        env,
                        directory.resolve(".env"));
        assertThat(code).isEqualTo(3);
        var report = JsonMapper.builder().build().readTree(output.toByteArray());
        var summary = report.path("validation");
        assertThat(summary.path("distinctStudents").asInt()).isEqualTo(105);
        assertThat(summary.path("sexAndUpdate").asInt()).isEqualTo(105);
        var errors = summary.path("errorsByField");
        assertThat(errors.path("estudantes/sexo").asInt()).isEqualTo(105);
        assertThat(errors.path("estudantes/dataAtualizacaoCadastro").asInt()).isEqualTo(105);
        assertThat(errors.path("matriculas/cpfEstudante").asInt()).isEqualTo(105);
        assertThat(errors.size()).isEqualTo(3);
        output.reset();
        assertThat(
                        CliApplication.execute(
                                new String[] {
                                    "report", "--run-id", report.path("runId").asString()
                                },
                                sink,
                                System.err,
                                env,
                                directory.resolve(".env")))
                .isZero();
        assertThat(output.toString(StandardCharsets.UTF_8))
                .contains(
                        "estudantes/sexo: 105", "Com erro em sexo e dataAtualizacaoCadastro: 105");
    }

    private static void assertPayload(
            JsonNode spec, String route, Endpoint endpoint, JsonNode records) {
        var schema =
                spec.path("paths")
                        .path(route)
                        .path("post")
                        .path("requestBody")
                        .path("content")
                        .path("application/json")
                        .path("schema");
        assertThat(schema.path("type").asString()).isEqualTo("array");
        assertThat(records.isArray()).isTrue();
        var ref = schema.path("items").path("$ref").asString();
        var properties = spec.at(ref.substring(1)).path("properties");
        assertThat(endpoint.fields())
                .containsExactlyInAnyOrderElementsOf(properties.propertyNames());
        var expected = new HashSet<>(properties.propertyNames());
        // A massa compartilhada deixa os três dados opcionais de identificação nulos.
        expected.removeAll(
                java.util.Set.of("nomeSocialEstudante", "nomeMae", "municipioResidenciaEstudante"));
        for (var row : records) {
            assertThat(row.propertyNames()).containsExactlyInAnyOrderElementsOf(expected);
            for (var field : row.properties()) {
                assertType(field.getValue(), properties.path(field.getKey()));
            }
        }
    }

    private static void assertType(JsonNode value, JsonNode schema) {
        switch (schema.path("type").asString()) {
            case "integer" -> {
                assertThat(value.isIntegralNumber()).isTrue();
                assertThat(value.canConvertToInt()).isTrue();
            }
            case "string" -> {
                assertThat(value.isString()).isTrue();
                if ("date".equals(schema.path("format").asString(""))) {
                    LocalDate.parse(value.asString());
                }
                if ("date-time".equals(schema.path("format").asString(""))) {
                    assertThat(value.asString()).isEqualTo("2026-10-29T12:00:00.000Z");
                }
            }
            case "array" -> {
                assertThat(value.isArray()).isTrue();
                assertThat(schema.path("uniqueItems").asBoolean()).isTrue();
                var seen = new HashSet<JsonNode>();
                for (var item : value) {
                    assertThat(seen.add(item)).isTrue();
                    assertType(item, schema.path("items"));
                }
            }
            default -> throw new AssertionError("Tipo OpenAPI inesperado.");
        }
    }
}
