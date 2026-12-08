package br.ufrn.sti.je.adapter.out.source.postgresql;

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

class PostgresAcademicSourceIT {
    private static final ComposeDatabase POSTGRES = new ComposeDatabase("postgresql");
    @TempDir Path directory;

    @BeforeAll
    static void start() {
        POSTGRES.start();
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    private static final String STUDENTS =
            """
            SELECT '52998224725'::text AS "cpfEstudante", 'Pessoa Fictícia'::text AS "nomeCivilEstudante",
              NULL::text AS "nomeSocialEstudante", NULL::text AS "nomeMae", '2408102'::text AS "municipioResidenciaEstudante",
              0::integer AS "racaCor", 1 AS "sexo", ARRAY[0]::integer[] AS "tiposDeficiencia",
              '2026-10-29T12:00:00Z'::text AS "dataAtualizacaoCadastro", DATE '2000-01-01' AS "dataNascimentoEstudante"
            """;
    private static final String ENROLLMENTS =
            """
            SELECT '52998224725'::text AS "cpfEstudante", '123'::text AS "identificadorCurso",
              'TEST-001'::text AS "identificadorMatricula", 1::integer AS "turno",
              2::integer AS "situacaoVinculo", 0::integer AS "resultadoBiopsicossocial",
              DATE '2020-01-01' AS "dataMatricula", DATE '2026-01-01' AS "dataSituacaoVinculo"
            """;

    private JdbcAcademicSource source(String students, String enrollments) throws Exception {
        Path first = directory.resolve("students.sql");
        Path second = directory.resolve("enrollments.sql");
        Files.writeString(first, students);
        Files.writeString(second, enrollments);
        return PostgresAcademicSource.create(
                new SourceSettings(
                        POSTGRES.getJdbcUrl(),
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword(),
                        first,
                        second,
                        17,
                        10,
                        ""));
    }

    @Test
    void readsBothEndpointsWithExactAliasesDatesAndNullableFields() throws Exception {
        var source = source(STUDENTS, ENROLLMENTS);
        List<AcademicRecord> rows = new ArrayList<>();
        source.extract(rows::add);
        assertThat(rows).hasSize(2);
        assertThat(rows.getFirst().values())
                .containsEntry("dataNascimentoEstudante", "2000-01-01")
                .containsEntry("nomeMae", null);
        assertThat(rows.getLast().endpoint()).isEqualTo(Endpoint.ENROLLMENTS);
        assertThat(source.fingerprints())
                .hasSize(2)
                .allSatisfy((endpoint, hash) -> assertThat(hash).hasSize(64));
    }

    @Test
    void rejectsMissingAndDuplicateAliasesWithoutLeakingQuery() throws Exception {
        var missing = source("SELECT 'secret-query' AS unexpected", ENROLLMENTS);
        assertThatThrownBy(() -> missing.extract(row -> {}))
                .isInstanceOf(OperationException.class)
                .hasMessageNotContaining("secret-query");
        var duplicate =
                source(
                        STUDENTS.replace("AS \"nomeMae\"", "AS \"nomeSocialEstudante\""),
                        ENROLLMENTS);
        assertThatThrownBy(() -> duplicate.extract(row -> {}))
                .isInstanceOf(OperationException.class);
    }

    @Test
    void usesOneReadOnlyRepeatableSnapshotForBothQueries() throws Exception {
        try (var connection =
                        DriverManager.getConnection(
                                POSTGRES.getJdbcUrl(),
                                POSTGRES.getUsername(),
                                POSTGRES.getPassword());
                var statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE snapshot_fixture(value text); INSERT INTO snapshot_fixture VALUES"
                            + " ('OLD')");
        }
        var source =
                source(
                        STUDENTS.replace(
                                "'Pessoa Fictícia'::text",
                                "current_setting('transaction_read_only')"),
                        ENROLLMENTS.replace(
                                "'TEST-001'::text", "(SELECT value FROM snapshot_fixture)"));
        List<AcademicRecord> rows = new ArrayList<>();
        source.extract(
                row -> {
                    rows.add(row);
                    if (row.endpoint() == Endpoint.STUDENTS) {
                        try (var connection =
                                        DriverManager.getConnection(
                                                POSTGRES.getJdbcUrl(),
                                                POSTGRES.getUsername(),
                                                POSTGRES.getPassword());
                                var statement = connection.createStatement()) {
                            statement.executeUpdate("UPDATE snapshot_fixture SET value = 'NEW'");
                        } catch (Exception exception) {
                            throw new AssertionError(exception);
                        }
                    }
                });
        assertThat(rows.getFirst().values()).containsEntry("nomeCivilEstudante", "on");
        assertThat(rows.getLast().values()).containsEntry("identificadorMatricula", "OLD");
    }

    @Test
    void streamsMoreThanOneFetchWindowAndRollsBackWrites() throws Exception {
        var source = source(STUDENTS + " FROM generate_series(1, 203)", ENROLLMENTS);
        List<AcademicRecord> rows = new ArrayList<>();
        source.extract(rows::add);
        assertThat(rows).hasSize(204);
        assertThatThrownBy(() -> source("CREATE TABLE must_not_exist (id int)", ENROLLMENTS))
                .isInstanceOf(OperationException.class);
    }

    @Test
    void validatesConnectivityWithoutExtractingData() throws Exception {
        source(STUDENTS, ENROLLMENTS).validateConnection();
    }

    @Test
    void bindsCutoffsAndPendingReferencesWithoutChangingTheConfiguredQuery() throws Exception {
        var source =
                source(
                        STUDENTS
                                + " WHERE CAST(:students_since AS timestamp) IS NULL"
                                + " OR 'id''1' IN (:pending_student_ids)",
                        ENROLLMENTS + " WHERE CAST(:enrollments_since AS timestamp) IS NULL");
        var cutoff = Instant.parse("2026-01-01T00:00:00Z");
        var window = new SourceWindow(cutoff, cutoff, cutoff, List.of("outro", "id'1"), List.of());
        List<AcademicRecord> rows = new ArrayList<>();
        assertThatThrownBy(() -> source.extract(rows::add))
                .isInstanceOf(OperationException.class)
                .hasMessageContaining("exigem uma janela");
        source.extract(window, rows::add);
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().endpoint()).isEqualTo(Endpoint.STUDENTS);

        rows.clear();
        source.extract(new SourceWindow(cutoff, cutoff, cutoff, List.of(), List.of()), rows::add);
        assertThat(rows).isEmpty();
    }

    @Test
    void enforcesReadOnlyOnServerEvenWhenJdbcHintIsDisabled() throws Exception {
        source(
                STUDENTS.replace(
                        "'Pessoa Fictícia'::text", "current_setting('transaction_read_only')"),
                ENROLLMENTS);
        var configured =
                PostgresAcademicSource.create(
                        new SourceSettings(
                                POSTGRES.getJdbcUrl() + "&readOnlyMode=ignore",
                                POSTGRES.getUsername(),
                                POSTGRES.getPassword(),
                                directory.resolve("students.sql"),
                                directory.resolve("enrollments.sql"),
                                17,
                                10,
                                ""));
        List<AcademicRecord> rows = new ArrayList<>();
        configured.extract(rows::add);
        assertThat(rows.getFirst().values()).containsEntry("nomeCivilEstudante", "on");
    }
}
