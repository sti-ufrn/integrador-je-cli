package br.ufrn.sti.je.adapter.out.source.postgresql;

import br.ufrn.sti.je.adapter.out.source.jdbc.SourceDialect;
import br.ufrn.sti.je.application.model.OperationException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Properties;

/** Regras de análise e snapshot para PostgreSQL. */
final class PostgresDialect implements SourceDialect {
    @Override
    public boolean accepts(String url) {
        return url != null && url.startsWith("jdbc:postgresql:");
    }

    @Override
    public void validateQuery(String query) {
        try {
            var statements =
                    org.postgresql.core.Parser.parseJdbcSql(query, true, false, true, false, false)
                            .stream()
                            .filter(statement -> !commentsOnly(statement.nativeSql))
                            .toList();
            if (statements.size() != 1) {
                throw new SQLException();
            }
            var type = statements.getFirst().command.getType();
            if (type != org.postgresql.core.SqlCommandType.SELECT
                    && type != org.postgresql.core.SqlCommandType.WITH) {
                throw new SQLException();
            }
        } catch (SQLException exception) {
            throw invalid();
        }
    }

    private static boolean commentsOnly(String sql) {
        char[] chars = sql.toCharArray();
        for (int index = 0; index < chars.length; index++) {
            if (Character.isWhitespace(chars[index])) {
                continue;
            }
            if (chars[index] == '-' && index + 1 < chars.length && chars[index + 1] == '-') {
                index = org.postgresql.core.Parser.parseLineComment(chars, index);
            } else if (chars[index] == '/' && index + 1 < chars.length && chars[index + 1] == '*') {
                index = org.postgresql.core.Parser.parseBlockComment(chars, index);
            } else {
                return false;
            }
        }
        return true;
    }

    private static OperationException invalid() {
        return new OperationException(
                "QUERY_STATEMENT",
                "Cada arquivo deve conter uma única consulta SELECT ou WITH, sem comandos"
                        + " adicionais.",
                2);
    }

    @Override
    public Properties connectionProperties(int timeoutSeconds) {
        Properties properties = new Properties();
        properties.setProperty("connectTimeout", Integer.toString(timeoutSeconds));
        properties.setProperty("socketTimeout", Integer.toString(timeoutSeconds));
        properties.setProperty("ApplicationName", "integrador-je-cli");
        return properties;
    }

    @Override
    public void beginSnapshot(Connection connection, int timeoutSeconds) throws SQLException {
        connection.setReadOnly(true);
        connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        connection.setAutoCommit(false);
        try (var statement = connection.createStatement()) {
            statement.setQueryTimeout(timeoutSeconds);
            statement.execute("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ, READ ONLY");
            statement.execute("SET LOCAL standard_conforming_strings = on");
        }
    }
}
