package br.ufrn.sti.je.adapter.out.source.postgresql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufrn.sti.je.adapter.out.source.jdbc.JdbcAcademicSource;
import br.ufrn.sti.je.adapter.out.source.jdbc.SourceSettings;
import br.ufrn.sti.je.application.model.OperationException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QuerySafetyTest {
    @TempDir Path directory;

    private JdbcAcademicSource source(String sql) throws Exception {
        Path path = directory.resolve("query.sql");
        Files.writeString(path, sql);
        return PostgresAcademicSource.create(
                new SourceSettings(
                        "jdbc:postgresql://127.0.0.1:1/unused",
                        "fixture",
                        "synthetic",
                        path,
                        path,
                        10,
                        1,
                        ""));
    }

    @Test
    void rejectsMultipleStatementsBeforeOpeningAnyConnection() throws Exception {
        for (String sql :
                new String[] {
                    "SELECT 1; COMMIT; INSERT INTO users VALUES (1)",
                    "SELECT 1; SELECT 2",
                    "COMMIT",
                    "CREATE TABLE x(id int)",
                    "DELETE FROM x",
                    "-- only a comment"
                }) {
            assertThatThrownBy(() -> source(sql)).isInstanceOf(OperationException.class);
        }
    }

    @Test
    void allowsSingleSelectAndCteWithQuotedSemicolonsAndComments() throws Exception {
        for (String sql :
                new String[] {
                    "SELECT ';'",
                    "SELECT $$;$$; -- comentário",
                    "/* comentário */ WITH x AS (SELECT 1) SELECT * FROM x",
                    "SELECT E'\\\';'"
                }) {
            assertThat(source(sql).fingerprints()).hasSize(2);
        }
    }
}
