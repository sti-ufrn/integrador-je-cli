package br.ufrn.sti.je.adapter.out.source.mariadb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufrn.sti.je.adapter.out.source.jdbc.JdbcAcademicSource;
import br.ufrn.sti.je.adapter.out.source.jdbc.SourceSettings;
import br.ufrn.sti.je.application.model.OperationException;
import br.ufrn.sti.je.application.model.SourceWindow;
import br.ufrn.sti.je.domain.model.AcademicRecord;
import br.ufrn.sti.je.domain.model.Endpoint;
import br.ufrn.sti.je.testing.ComposeDatabase;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MariaDbAcademicSourceIT {
    private static final ComposeDatabase DATABASE = new ComposeDatabase("mariadb");
    @TempDir Path directory;

    private static final String STUDENTS =
            """
            SELECT '52998224725' AS `cpfEstudante`, 'Pessoa Fictícia' AS `nomeCivilEstudante`,
              NULL AS `nomeSocialEstudante`, NULL AS `nomeMae`, '2408102' AS `municipioResidenciaEstudante`,
              0 AS `racaCor`, 1 AS `sexo`, JSON_ARRAY(0) AS `tiposDeficiencia`, '2026-10-29T12:00:00Z' AS `dataAtualizacaoCadastro`,
              CAST('2000-01-01' AS DATE) AS `dataNascimentoEstudante`,
              'fixture-123' AS `__source_reference`
            """;
    private static final String ENROLLMENTS =
            """
            SELECT '52998224725' AS `cpfEstudante`, '123' AS `identificadorCurso`,
              (SELECT value FROM snapshot_fixture LIMIT 1) AS `identificadorMatricula`, 1 AS `turno`,
              2 AS `situacaoVinculo`, 0 AS `resultadoBiopsicossocial`,
              CAST('2020-01-01' AS DATE) AS `dataMatricula`, CAST('2026-01-01' AS DATE) AS `dataSituacaoVinculo`
            """;

    @BeforeAll
    static void start() throws Exception {
        DATABASE.start();
        try (var connection = connection();
                var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE snapshot_fixture (value VARCHAR(50)) ENGINE=InnoDB");
            statement.execute("INSERT INTO snapshot_fixture VALUES ('OLD')");
            statement.execute("CREATE TABLE mutation_fixture (value INT) ENGINE=InnoDB");
            statement.execute(
                    "CREATE FUNCTION mutate_fixture() RETURNS VARCHAR(50) MODIFIES SQL DATA BEGIN"
                            + " INSERT INTO mutation_fixture VALUES (1); RETURN 'Pessoa Fictícia';"
                            + " END");
        }
    }

    @AfterAll
    static void stop() {
        DATABASE.stop();
    }

    private static String url() {
        return "jdbc:mariadb://"
                + DATABASE.getHost()
                + ":"
                + DATABASE.getMappedPort(3306)
                + "/fixture?sslMode=disable";
    }

    private static java.sql.Connection connection() throws Exception {
        return DriverManager.getConnection(url(), "root", "fixture");
    }

    private JdbcAcademicSource source(String students, String enrollments) throws Exception {
        Path first = directory.resolve("students.sql");
        Path second = directory.resolve("enrollments.sql");
        Files.writeString(first, students);
        Files.writeString(second, enrollments);
        return MariaDbAcademicSource.create(
                new SourceSettings(url(), "root", "fixture", first, second, 17, 10, ""));
    }

    @Test
    void readsOneConsistentSnapshotAndKeepsTheOptionalReference() throws Exception {
        var source = source(STUDENTS, ENROLLMENTS);
        List<AcademicRecord> rows = new ArrayList<>();
        source.validateConnection();
        source.extract(
                row -> {
                    rows.add(row);
                    if (row.endpoint() == Endpoint.STUDENTS) {
                        try (var connection = connection();
                                var statement = connection.createStatement()) {
                            statement.executeUpdate("UPDATE snapshot_fixture SET value = 'NEW'");
                        } catch (Exception exception) {
                            throw new AssertionError(exception);
                        }
                    }
                });
        assertThat(rows).hasSize(2);
        assertThat(rows.getFirst().values())
                .containsEntry("dataNascimentoEstudante", "2000-01-01")
                .doesNotContainKey("__source_reference");
        assertThat(rows.getFirst().sourceReference()).isEqualTo("fixture-123");
        assertThat(rows.getLast().values()).containsEntry("identificadorMatricula", "OLD");
    }

    @Test
    void bindsCutoffsAndPendingReferences() throws Exception {
        var source =
                source(
                        STUDENTS
                                + " WHERE :students_since IS NULL OR 'id''1' IN"
                                + " (:pending_student_ids)",
                        ENROLLMENTS + " WHERE :enrollments_since IS NULL");
        var cutoff = Instant.parse("2026-01-01T00:00:00Z");
        List<AcademicRecord> rows = new ArrayList<>();
        source.extract(
                new SourceWindow(cutoff, cutoff, cutoff, List.of("outro", "id'1"), List.of()),
                rows::add);
        assertThat(rows).hasSize(1);
        rows.clear();
        source.extract(new SourceWindow(cutoff, cutoff, cutoff, List.of(), List.of()), rows::add);
        assertThat(rows).isEmpty();
    }

    @Test
    void readsJsonDisabilityListsWithoutCoercingMalformedValues() throws Exception {
        for (String input :
                List.of(
                        " [ 00,\t2,2 ] ",
                        "[ \t]",
                        "7",
                        "[0",
                        "[0,-1]",
                        "[1,]",
                        "[,1]",
                        "[0,,1]",
                        "[0,\u00a01]",
                        "[2147483648]")) {
            var source = source(STUDENTS.replace("JSON_ARRAY(0)", "'" + input + "'"), ENROLLMENTS);
            List<AcademicRecord> rows = new ArrayList<>();
            source.extract(rows::add);
            Object value = rows.getFirst().values().get("tiposDeficiencia");
            if (input.equals(" [ 00,\t2,2 ] ")) {
                assertThat(value).isEqualTo(List.of(0, 2, 2));
            } else if (input.equals("[ \t]")) {
                assertThat(value).isEqualTo(List.of());
            } else {
                assertThat(value).isEqualTo(input);
            }
        }
    }

    @Test
    void rejectsMultipleCommandsAndWritesInsideReadOnlyTransaction() throws Exception {
        assertThatThrownBy(() -> source("SELECT 1; DELETE FROM snapshot_fixture", ENROLLMENTS))
                .isInstanceOf(OperationException.class);
        assertThatThrownBy(
                        () -> source("SELECT 'fixture' INTO OUTFILE '/tmp/fixture'", ENROLLMENTS))
                .isInstanceOf(OperationException.class);
        var writing =
                source(STUDENTS.replace("'Pessoa Fictícia'", "mutate_fixture()"), ENROLLMENTS);
        assertThatThrownBy(() -> writing.extract(row -> {})).isInstanceOf(OperationException.class);
        try (var connection = connection();
                var statement = connection.createStatement();
                var result = statement.executeQuery("SELECT count(*) FROM mutation_fixture")) {
            assertThat(result.next()).isTrue();
            assertThat(result.getInt(1)).isZero();
        }
    }
}
