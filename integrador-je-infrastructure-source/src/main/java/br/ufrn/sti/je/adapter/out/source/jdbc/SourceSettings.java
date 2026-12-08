package br.ufrn.sti.je.adapter.out.source.jdbc;

import java.nio.file.Path;

/**
 * Configuração da conexão e das consultas da origem JDBC.
 *
 * @param jdbcUrl endereço JDBC da origem
 * @param username usuário de leitura
 * @param password senha do usuário
 * @param studentsQuery arquivo SQL para estudantes
 * @param enrollmentsQuery arquivo SQL para matrículas
 * @param fetchSize quantidade solicitada por busca ao driver
 * @param timeoutSeconds prazo das operações de consulta e conexão, em segundos
 * @param driverClassName classe do driver JDBC, opcional
 */
public record SourceSettings(
        String jdbcUrl,
        String username,
        String password,
        Path studentsQuery,
        Path enrollmentsQuery,
        int fetchSize,
        int timeoutSeconds,
        String driverClassName) {
    @Override
    public String toString() {
        return "SourceSettings[credenciais e consultas omitidas]";
    }
}
