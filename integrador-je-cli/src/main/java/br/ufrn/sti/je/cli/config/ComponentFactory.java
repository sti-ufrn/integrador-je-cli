package br.ufrn.sti.je.cli.config;

import br.ufrn.sti.je.adapter.out.je.JeSettings;
import br.ufrn.sti.je.adapter.out.je.RestJeDestination;
import br.ufrn.sti.je.adapter.out.source.jdbc.JdbcAcademicSource;
import br.ufrn.sti.je.adapter.out.source.jdbc.SourceDialect;
import br.ufrn.sti.je.adapter.out.source.jdbc.SourceSettings;
import br.ufrn.sti.je.adapter.out.source.mariadb.MariaDbAcademicSource;
import br.ufrn.sti.je.adapter.out.source.postgresql.PostgresAcademicSource;
import br.ufrn.sti.je.adapter.out.state.FileExecutionStore;
import br.ufrn.sti.je.application.command.IntegrationService;
import br.ufrn.sti.je.application.model.ExecutionProgress;
import br.ufrn.sti.je.application.model.OperationException;
import br.ufrn.sti.je.application.model.RunIdentity;
import br.ufrn.sti.je.application.model.RunSettings;
import br.ufrn.sti.je.domain.model.Endpoint;
import br.ufrn.sti.je.domain.validation.RecordValidator;
import java.io.PrintStream;
import java.net.URI;
import java.time.Clock;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** Compõe os adaptadores e as configurações necessários aos comandos do CLI. */
@Component
public final class ComponentFactory {
    private final AppProperties properties;
    private final CredentialValues credentials;
    private final Clock clock = Clock.systemUTC();

    ComponentFactory(AppProperties properties, CredentialValues credentials) {
        this.properties = properties;
        this.credentials = credentials;
    }

    /**
     * Valida e reúne a identidade, o tamanho dos lotes e a versão da execução.
     *
     * @param destinationRequired exige um destino explícito para operações com o JE
     * @return configuração da execução
     */
    public RunSettings settings(boolean destinationRequired) {
        var destination = properties.destination();
        JeSettings.validateDurations(destination.tokenValidity(), destination.timeout());
        String url = destination.baseUrl();
        String origin =
                destinationRequired || StringUtils.hasText(url) ? target(url).toString() : "";
        requireLabel(properties.institution(), "JE_INSTITUTION");
        requireLabel(properties.environment(), "JE_ENVIRONMENT");
        return new RunSettings(
                new RunIdentity(
                        properties.institution(),
                        properties.environment(),
                        origin,
                        "mec-v1-doc-v5"),
                properties.batchSize(),
                BuildInfo.VERSION);
    }

    /**
     * Seleciona a origem PostgreSQL ou MariaDB pela URL JDBC configurada.
     *
     * @return adaptador da origem acadêmica
     */
    public JdbcAcademicSource source() {
        var settings = sourceSettings(properties.source().timeoutSeconds());
        return new JdbcAcademicSource(settings, dialect(settings.jdbcUrl()));
    }

    /** Confere a conexão JDBC antes de reler a origem. */
    public int checkSourceConnection(PrintStream err) {
        return sourceConnection().report(err);
    }

    /** Verifica JDBC, Swagger, login no JE e os metadados de cada SQL. */
    public int diagnose(PrintStream err) {
        var queries = new ConnectionCheck(10);
        for (var endpoint : Endpoint.values()) {
            String name = endpoint == Endpoint.STUDENTS ? "estudantes" : "matrículas";
            queries.add(
                    "Consulta de " + name,
                    () -> {
                        var settings = diagnosticSettings();
                        JdbcAcademicSource.checkQuery(
                                settings, dialect(settings.jdbcUrl()), endpoint);
                        return "SQL preparado, aliases e tipos JDBC conferidos, sem extrair"
                                + " registros";
                    });
        }
        var checks = sourceConnection();
        checks.destination(properties.destination().baseUrl());
        return checks.diagnose(err, queries, this::checkLogin);
    }

    private String checkLogin() {
        try (var je = destination()) {
            je.authenticate();
            return "login confirmado (HTTP 200)";
        }
    }

    private SourceSettings diagnosticSettings() {
        return sourceSettings(Math.min(10, properties.source().timeoutSeconds()));
    }

    private ConnectionCheck sourceConnection() {
        var checks = new ConnectionCheck(10);
        checks.source(
                properties.source().jdbcUrl(),
                () -> {
                    var settings = diagnosticSettings();
                    JdbcAcademicSource.checkConnection(settings, dialect(settings.jdbcUrl()));
                    return "conexão JDBC confirmada";
                });
        return checks;
    }

    private SourceSettings sourceSettings(int timeout) {
        var source = properties.source();
        required(source.jdbcUrl(), "SOURCE_JDBC_URL");
        required(credentials.sourceUsername(), "SOURCE_USERNAME");
        required(credentials.sourcePassword(), "SOURCE_PASSWORD");
        if (timeout < 1) {
            throw invalid("SOURCE_TIMEOUT_SECONDS", "Informe um prazo positivo.");
        }
        return new SourceSettings(
                source.jdbcUrl(),
                credentials.sourceUsername(),
                credentials.sourcePassword(),
                source.studentsQuery(),
                source.enrollmentsQuery(),
                source.fetchSize(),
                timeout,
                source.driverClassName());
    }

    static SourceDialect dialect(String url) {
        if (PostgresAcademicSource.DIALECT.accepts(url)) {
            return PostgresAcademicSource.DIALECT;
        }
        if (MariaDbAcademicSource.DIALECT.accepts(url)) {
            return MariaDbAcademicSource.DIALECT;
        }
        throw invalid("SOURCE_JDBC_URL", "Use uma origem PostgreSQL ou MariaDB suportada.");
    }

    /**
     * Cria o destino JE sem observador de progresso.
     *
     * @return adaptador HTTP do destino
     */
    public RestJeDestination destination() {
        return destination(ExecutionProgress.NONE);
    }

    /**
     * Cria o destino JE com o observador informado.
     *
     * @param progress observador das etapas e dos resultados sanitizados
     * @return adaptador HTTP do destino
     */
    public RestJeDestination destination(ExecutionProgress progress) {
        var destination = properties.destination();
        var origin = target(destination.baseUrl());
        required(credentials.jeUsername(), "JE_USERNAME");
        required(credentials.jePassword(), "JE_PASSWORD");
        var settings =
                new JeSettings(
                        origin,
                        credentials.jeUsername(),
                        credentials.jePassword(),
                        BuildInfo.USER_AGENT,
                        destination.tokenValidity(),
                        destination.timeout());
        return new RestJeDestination(settings, clock, progress);
    }

    /**
     * Cria o armazenamento no diretório de estado configurado.
     *
     * @return adaptador de persistência em arquivos
     */
    public FileExecutionStore store() {
        return new FileExecutionStore(properties.stateDirectory());
    }

    /**
     * Compõe o caso de uso com os adaptadores e o validador de registros.
     *
     * @param source origem acadêmica
     * @param destination destino JE
     * @param store armazenamento de execuções
     * @param settings parâmetros de execução e envio
     * @return serviço de integração configurado
     */
    public IntegrationService service(
            JdbcAcademicSource source,
            RestJeDestination destination,
            FileExecutionStore store,
            RunSettings settings) {
        return new IntegrationService(
                source, destination, store, new RecordValidator(clock), clock, settings);
    }

    static URI target(String url) {
        required(url, "JE_BASE_URL");
        try {
            URI uri = URI.create(url);
            if (invalidOrigin(uri)) {
                throw new IllegalArgumentException();
            }
            return URI.create(
                    "https://"
                            + uri.getHost().toLowerCase(java.util.Locale.ROOT)
                            + (uri.getPort() < 0 ? "" : ":" + uri.getPort()));
        } catch (IllegalArgumentException exception) {
            throw invalid(
                    "JE_BASE_URL",
                    "Informe uma origem HTTPS sem credenciais, caminho, query ou fragmento.");
        }
    }

    private static boolean invalidOrigin(URI uri) {
        return !"https".equals(uri.getScheme())
                || uri.getHost() == null
                || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null
                || uri.getPort() == 0
                || uri.getPort() > 65535
                || (!uri.getPath().isEmpty() && !uri.getPath().equals("/"));
    }

    private static void requireLabel(String value, String name) {
        required(value, name);
        if (!value.matches("[A-Za-z0-9_.-]{1,64}")) {
            throw invalid(
                    name,
                    "Use identificador de até 64 letras, números, ponto, hífen ou sublinhado.");
        }
    }

    private static void required(String value, String name) {
        if (value == null || value.isBlank()) {
            throw invalid(name, "Valor obrigatório ausente.");
        }
    }

    private static OperationException invalid(String field, String hint) {
        return new OperationException(
                "CONFIG", "Configuração inválida em " + field + ". " + hint, 2);
    }
}
