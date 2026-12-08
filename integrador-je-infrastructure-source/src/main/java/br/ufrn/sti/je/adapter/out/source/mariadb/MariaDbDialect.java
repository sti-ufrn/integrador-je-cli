package br.ufrn.sti.je.adapter.out.source.mariadb;

import br.ufrn.sti.je.adapter.out.source.jdbc.SourceDialect;
import br.ufrn.sti.je.application.model.OperationException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Properties;
import net.sf.jsqlparser.JSQLParserException;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.Select;

/** Regras de análise e snapshot para MariaDB com tabelas transacionais. */
final class MariaDbDialect implements SourceDialect {
    @Override
    public boolean accepts(String url) {
        return url != null && url.startsWith("jdbc:mariadb:");
    }

    @Override
    public void validateQuery(String query) {
        try {
            var statements = CCJSqlParserUtil.parseStatements(query);
            if (statements.size() != 1 || !(statements.getFirst() instanceof Select)) {
                throw invalid();
            }
            if (statements.getFirst() instanceof PlainSelect plain && writesResult(plain)) {
                throw invalid();
            }
        } catch (JSQLParserException exception) {
            throw invalid();
        }
    }

    private static boolean writesResult(PlainSelect select) {
        return select.getMySqlSelectIntoClause() != null
                || select.getIntoTempTable() != null
                || (select.getIntoTables() != null && !select.getIntoTables().isEmpty());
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
        long millis = (long) timeoutSeconds * 1000;
        properties.setProperty("connectTimeout", Long.toString(millis));
        properties.setProperty("socketTimeout", Long.toString(millis));
        return properties;
    }

    @Override
    public void beginSnapshot(Connection connection, int timeoutSeconds) throws SQLException {
        connection.setReadOnly(true);
        connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        connection.setAutoCommit(false);
        try (var statement = connection.createStatement()) {
            statement.setQueryTimeout(timeoutSeconds);
            statement.execute("START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY");
        }
    }
}
