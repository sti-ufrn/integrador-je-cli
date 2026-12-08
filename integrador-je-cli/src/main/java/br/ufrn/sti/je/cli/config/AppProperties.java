package br.ufrn.sti.je.cli.config;

import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Propriedades não secretas da aplicação, vinculadas à configuração do Spring.
 *
 * @param institution identificação institucional
 * @param environment identificação do ambiente
 * @param stateDirectory diretório de persistência operacional
 * @param batchSize quantidade máxima de registros por lote
 * @param source consultas e conexão de origem
 * @param destination parâmetros do serviço JE
 */
@ConfigurationProperties("integrator")
public record AppProperties(
        String institution,
        String environment,
        Path stateDirectory,
        int batchSize,
        Source source,
        Destination destination) {
    /**
     * Parâmetros de leitura da origem.
     *
     * @param jdbcUrl endereço JDBC da fonte
     * @param studentsQuery arquivo SQL de estudantes
     * @param enrollmentsQuery arquivo SQL de matrículas
     * @param fetchSize quantidade solicitada por busca
     * @param timeoutSeconds prazo das operações de origem em segundos
     * @param driverClassName classe opcional do driver JDBC
     */
    public record Source(
            String jdbcUrl,
            Path studentsQuery,
            Path enrollmentsQuery,
            int fetchSize,
            int timeoutSeconds,
            String driverClassName) {
        @Override
        public String toString() {
            return "Source[configuração omitida]";
        }
    }

    /**
     * Parâmetros do destino JE.
     *
     * @param baseUrl origem HTTPS do serviço
     * @param tokenValidity validade máxima local do token
     * @param timeout prazo de conexão e leitura
     */
    public record Destination(String baseUrl, Duration tokenValidity, Duration timeout) {
        @Override
        public String toString() {
            return "Destination[configuração omitida]";
        }
    }

    @Override
    public String toString() {
        return "AppProperties[configuração omitida]";
    }
}
