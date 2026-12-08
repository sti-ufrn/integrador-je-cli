package br.ufrn.sti.je.adapter.out.source.jdbc;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Properties;

/** Regras de consulta e de transação específicas de uma origem JDBC suportada. */
public interface SourceDialect {
    /**
     * Verifica a URL associada ao banco.
     *
     * @param url endereço JDBC
     * @return se a URL corresponde ao banco
     */
    boolean accepts(String url);

    /**
     * Verifica se há uma única consulta permitida.
     *
     * @param query consulta fornecida pela instituição
     */
    void validateQuery(String query);

    /**
     * Configura propriedades de conexão específicas do driver.
     *
     * @param timeoutSeconds limite de tempo em segundos
     * @return propriedades interpretadas pelo driver
     */
    Properties connectionProperties(int timeoutSeconds);

    /**
     * Inicia um snapshot de leitura para as duas consultas.
     *
     * @param connection conexão aberta com a origem
     * @param timeoutSeconds limite das instruções de configuração
     * @throws SQLException se a transação não puder ser iniciada
     */
    void beginSnapshot(Connection connection, int timeoutSeconds) throws SQLException;
}
