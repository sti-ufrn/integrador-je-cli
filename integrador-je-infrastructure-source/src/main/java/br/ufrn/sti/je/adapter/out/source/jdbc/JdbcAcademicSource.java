package br.ufrn.sti.je.adapter.out.source.jdbc;

import br.ufrn.sti.je.application.model.ContentHash;
import br.ufrn.sti.je.application.model.OperationException;
import br.ufrn.sti.je.application.model.SourceWindow;
import br.ufrn.sti.je.application.port.out.AcademicSource;
import br.ufrn.sti.je.domain.model.AcademicRecord;
import br.ufrn.sti.je.domain.model.Endpoint;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreatorFactory;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterUtils;
import org.springframework.jdbc.datasource.AbstractDriverBasedDataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.util.ClassUtils;

/**
 * Extrai estudantes e matrículas da fonte JDBC configurada pelo operador.
 *
 * <p>As consultas executam no mesmo snapshot, em transação somente leitura. A credencial também
 * deve possuir apenas os privilégios necessários de leitura.
 */
public final class JdbcAcademicSource implements AcademicSource {
    private static final String SOURCE_REFERENCE = "__source_reference";
    private final SourceSettings settings;
    private final SourceDialect dialect;
    private final Map<Endpoint, String> queries = new EnumMap<>(Endpoint.class);
    private final Map<Endpoint, String> hashes = new EnumMap<>(Endpoint.class);
    private final JdbcTemplate jdbc;

    /**
     * Cria o adaptador JDBC com as consultas e o dialeto configurados.
     *
     * @param settings conexão, caminhos SQL e limites da origem
     * @param dialect regras específicas do banco
     */
    public JdbcAcademicSource(SourceSettings settings, SourceDialect dialect) {
        this.settings = settings;
        this.dialect = dialect;
        if (!dialect.accepts(settings.jdbcUrl())
                || settings.fetchSize() < 1
                || settings.timeoutSeconds() < 1) {
            throw new OperationException(
                    "SOURCE_CONFIG",
                    "Configure uma origem compatível, fetch size e timeout positivos.",
                    2);
        }
        readQuery(Endpoint.STUDENTS, settings.studentsQuery());
        readQuery(Endpoint.ENROLLMENTS, settings.enrollmentsQuery());
        this.jdbc = new JdbcTemplate(configuredSource(settings, dialect));
    }

    private static AbstractDriverBasedDataSource configuredSource(
            SourceSettings settings, SourceDialect dialect) {
        AbstractDriverBasedDataSource source = dataSource(settings);
        source.setConnectionProperties(dialect.connectionProperties(settings.timeoutSeconds()));
        return source;
    }

    private static AbstractDriverBasedDataSource dataSource(SourceSettings settings) {
        if (settings.driverClassName() == null || settings.driverClassName().isBlank()) {
            return new DriverManagerDataSource(
                    settings.jdbcUrl(), settings.username(), settings.password());
        }
        try {
            var type =
                    ClassUtils.forName(
                            settings.driverClassName(),
                            Thread.currentThread().getContextClassLoader());
            Driver driver = (Driver) type.getDeclaredConstructor().newInstance();
            return new SimpleDriverDataSource(
                    driver, settings.jdbcUrl(), settings.username(), settings.password());
        } catch (ReflectiveOperationException | ClassCastException | LinkageError exception) {
            throw new OperationException(
                    "SOURCE_DRIVER", "Não foi possível carregar o driver JDBC configurado.", 2);
        }
    }

    private void readQuery(Endpoint endpoint, Path path) {
        var query = loadQuery(dialect, endpoint, path);
        queries.put(endpoint, query.text());
        hashes.put(endpoint, query.hash());
    }

    private record Query(String text, String hash) {}

    private static Query loadQuery(SourceDialect dialect, Endpoint endpoint, Path path) {
        try {
            if (!Files.isRegularFile(path)) {
                throw new OperationException(
                        "QUERY_FILE",
                        "Arquivo SQL ausente ou inacessível para " + endpoint.path() + ".",
                        2);
            }
            byte[] bytes = Files.readAllBytes(path);
            String query = new String(bytes, StandardCharsets.UTF_8).trim();
            if (query.isBlank()) {
                throw new IOException("Consulta vazia.");
            }
            dialect.validateQuery(query);
            return new Query(query, ContentHash.sha256(bytes));
        } catch (IOException exception) {
            throw new OperationException(
                    "QUERY_FILE",
                    "Não foi possível ler uma consulta SQL não vazia para " + endpoint.path() + ".",
                    2);
        }
    }

    @Override
    public Map<Endpoint, String> fingerprints() {
        return Map.copyOf(hashes);
    }

    @Override
    public boolean incremental() {
        return queries.values().stream().anyMatch(JdbcAcademicSource::hasParameters);
    }

    @Override
    public String identity() {
        return ContentHash.sha256(settings.jdbcUrl().getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public java.time.Instant currentTime() {
        try {
            Timestamp value = jdbc.queryForObject("SELECT CURRENT_TIMESTAMP", Timestamp.class);
            if (value == null) {
                throw new SQLException("Relógio não retornado.");
            }
            return value.toInstant();
        } catch (DataAccessException | SQLException exception) {
            throw new OperationException(
                    "SOURCE_CLOCK", "Não foi possível consultar o relógio da origem.", 4);
        }
    }

    private static boolean hasParameters(String query) {
        String substituted =
                NamedParameterUtils.substituteNamedParameters(query, new MapSqlParameterSource());
        return !query.equals(substituted);
    }

    @Override
    public void extract(Consumer<AcademicRecord> sink) {
        if (incremental()) {
            throw new OperationException(
                    "QUERY_PARAMETERS", "Parâmetros incrementais exigem uma janela de seleção.", 2);
        }
        extract(SourceWindow.full(), sink);
    }

    @Override
    public void extract(SourceWindow window, Consumer<AcademicRecord> sink) {
        extract(window, sink, java.util.List.of(Endpoint.STUDENTS, Endpoint.ENROLLMENTS));
    }

    @Override
    public void extractEnrollmentsFirst(SourceWindow window, Consumer<AcademicRecord> sink) {
        extract(window, sink, java.util.List.of(Endpoint.ENROLLMENTS, Endpoint.STUDENTS));
    }

    private void extract(
            SourceWindow window,
            Consumer<AcademicRecord> sink,
            java.util.List<Endpoint> endpoints) {
        try {
            jdbc.execute(
                    (ConnectionCallback<Void>)
                            connection -> {
                                dialect.beginSnapshot(connection, settings.timeoutSeconds());
                                try {
                                    for (Endpoint endpoint : endpoints) {
                                        extractEndpoint(connection, endpoint, window, sink);
                                    }
                                } finally {
                                    connection.rollback();
                                }
                                return null;
                            });
        } catch (DataAccessException exception) {
            throw new OperationException(
                    "SOURCE_READ",
                    "Falha na leitura da origem; nenhum envio foi iniciado nesta extração.",
                    4);
        }
    }

    private record BoundQuery(String sql, PreparedStatementSetter setter) {}

    private static BoundQuery bind(String query, SourceWindow window) {
        var parameters = parameters(window);
        var parsed = NamedParameterUtils.parseSqlStatement(query);
        String sql = NamedParameterUtils.substituteNamedParameters(parsed, parameters);
        var bindings = NamedParameterUtils.buildValueArray(parsed, parameters, null);
        var setter =
                new PreparedStatementCreatorFactory(
                                sql, NamedParameterUtils.buildSqlParameterList(parsed, parameters))
                        .newPreparedStatementSetter(bindings);
        return new BoundQuery(sql, setter);
    }

    @FunctionalInterface
    private interface StatementAction {
        void accept(PreparedStatement statement) throws SQLException;
    }

    private static void withStatement(
            Connection connection, BoundQuery query, int timeout, StatementAction action)
            throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement(
                        query.sql(), ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY)) {
            query.setter().setValues(statement);
            statement.setEscapeProcessing(false);
            statement.setQueryTimeout(timeout);
            action.accept(statement);
        }
    }

    private void extractEndpoint(
            Connection connection,
            Endpoint endpoint,
            SourceWindow window,
            Consumer<AcademicRecord> sink)
            throws SQLException {
        var query = bind(queries.get(endpoint), window);
        withStatement(
                connection,
                query,
                settings.timeoutSeconds(),
                statement -> {
                    statement.setFetchSize(settings.fetchSize());
                    try (ResultSet result = statement.executeQuery()) {
                        boolean hasReference = validateColumns(result.getMetaData(), endpoint);
                        boolean zoned =
                                endpoint == Endpoint.STUDENTS
                                        && JdbcColumnTypes.zoned(
                                                result.getMetaData(),
                                                result.findColumn("dataAtualizacaoCadastro"));
                        while (result.next()) {
                            Map<String, Object> values = new LinkedHashMap<>();
                            for (String field : endpoint.fields()) {
                                Object value =
                                        zoned && "dataAtualizacaoCadastro".equals(field)
                                                ? result.getObject(field, OffsetDateTime.class)
                                                : result.getObject(field);
                                values.put(field, normalize(field, value));
                            }
                            sink.accept(
                                    new AcademicRecord(
                                            endpoint, values, reference(result, hasReference)));
                        }
                    }
                });
    }

    private static MapSqlParameterSource parameters(SourceWindow window) {
        return new MapSqlParameterSource()
                .addValue("students_since", timestamp(window.studentsSince()), Types.TIMESTAMP)
                .addValue(
                        "enrollments_since", timestamp(window.enrollmentsSince()), Types.TIMESTAMP)
                .addValue("current_cutoff", timestamp(window.currentCutoff()), Types.TIMESTAMP)
                .addValue(
                        "pending_student_ids", nonEmpty(window.pendingStudentIds()), Types.VARCHAR)
                .addValue(
                        "pending_enrollment_ids",
                        nonEmpty(window.pendingEnrollmentIds()),
                        Types.VARCHAR);
    }

    private static Timestamp timestamp(java.time.Instant value) {
        return value == null ? null : Timestamp.from(value);
    }

    private static java.util.List<String> nonEmpty(java.util.List<String> values) {
        return values.isEmpty() ? Collections.singletonList(null) : values;
    }

    private static boolean validateColumns(ResultSetMetaData metadata, Endpoint endpoint)
            throws SQLException {
        var columns = new HashSet<String>();
        for (int index = 1; index <= metadata.getColumnCount(); index++) {
            columns.add(metadata.getColumnLabel(index));
        }
        var expected = new HashSet<>(endpoint.fields());
        if (columns.contains(SOURCE_REFERENCE)) {
            expected.add(SOURCE_REFERENCE);
        }
        if (metadata.getColumnCount() != expected.size() || !columns.equals(expected)) {
            var missing =
                    endpoint.fields().stream().filter(field -> !columns.contains(field)).toList();
            String detail =
                    missing.isEmpty()
                            ? " Há colunas extras ou repetidas."
                            : " Faltam " + String.join(", ", missing) + ".";
            throw new OperationException(
                    "QUERY_COLUMNS",
                    "A consulta de "
                            + endpoint.path()
                            + " não retorna exatamente os aliases do contrato."
                            + detail,
                    2);
        }
        return columns.contains(SOURCE_REFERENCE);
    }

    private static String reference(ResultSet result, boolean hasReference) throws SQLException {
        if (!hasReference) {
            return null;
        }
        String value = result.getString(SOURCE_REFERENCE);
        if (value == null
                || value.isBlank()
                || value.length() > 256
                || value.chars().anyMatch(Character::isISOControl)) {
            throw new OperationException(
                    "SOURCE_REFERENCE",
                    "A referência de origem deve ser não vazia e ter até 256 caracteres sem"
                            + " caracteres de controle.",
                    2);
        }
        return value;
    }

    private static Object normalize(String field, Object value) throws SQLException {
        if (field.equals("tiposDeficiencia") && value instanceof java.sql.Array array) {
            try {
                return java.util.Arrays.asList((Object[]) array.getArray());
            } finally {
                array.free();
            }
        }
        if (field.equals("tiposDeficiencia") && value instanceof String text) {
            return parseCodes(text);
        }
        if (value instanceof OffsetDateTime dateTime) {
            return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(dateTime);
        }
        if (value instanceof java.sql.Date date) {
            return date.toLocalDate().toString();
        }
        if (value instanceof java.time.LocalDate date) {
            return date.toString();
        }
        return value;
    }

    private static Object parseCodes(String text) {
        String value = text.trim();
        if (!value.matches("\\[\\s*(?:[0-9]+\\s*(?:,\\s*[0-9]+\\s*)*)?\\]")) {
            return text;
        }
        String contents = value.substring(1, value.length() - 1).trim();
        if (contents.isEmpty()) {
            return java.util.List.of();
        }
        try {
            return java.util.Arrays.stream(contents.split(","))
                    .map(String::trim)
                    .map(Integer::valueOf)
                    .toList();
        } catch (NumberFormatException exception) {
            return text;
        }
    }

    /** Verifica explicitamente se uma conexão com a origem pode ser estabelecida. */
    public void validateConnection() {
        try {
            checkConnection(settings, dialect);
        } catch (SQLException exception) {
            throw new OperationException(
                    "SOURCE_CONNECT", "Não foi possível conectar à origem.", 4);
        }
    }

    /**
     * Testa a sessão JDBC independentemente dos arquivos SQL.
     *
     * @param settings conexão da origem
     * @param dialect regras do driver
     * @throws SQLException se a sessão não puder ser validada
     */
    public static void checkConnection(SourceSettings settings, SourceDialect dialect)
            throws SQLException {
        try (var connection = configuredSource(settings, dialect).getConnection()) {
            if (!connection.isValid(settings.timeoutSeconds())) {
                throw new SQLException("Conexão inválida.");
            }
        }
    }

    /** Prepara um SQL isoladamente e confere os aliases, sem buscar linhas ou iniciar uma carga. */
    public static void checkQuery(SourceSettings settings, SourceDialect dialect, Endpoint endpoint)
            throws SQLException {
        Path path =
                endpoint == Endpoint.STUDENTS
                        ? settings.studentsQuery()
                        : settings.enrollmentsQuery();
        var query = loadQuery(dialect, endpoint, path);
        try (var connection = configuredSource(settings, dialect).getConnection()) {
            dialect.beginSnapshot(connection, settings.timeoutSeconds());
            try {
                describe(
                        connection,
                        bind(query.text(), SourceWindow.full()),
                        endpoint,
                        settings.timeoutSeconds());
            } catch (DataAccessException invalid) {
                throw new OperationException(
                        "QUERY_PARAMETERS", "Parâmetros SQL inválidos ou desconhecidos.", 2);
            } finally {
                connection.rollback();
            }
        }
    }

    private static void describe(
            Connection connection, BoundQuery query, Endpoint endpoint, int timeout)
            throws SQLException {
        try {
            withStatement(
                    connection,
                    query,
                    timeout,
                    statement -> {
                        var metadata = statement.getMetaData();
                        if (metadata == null) {
                            throw new OperationException(
                                    "QUERY_METADATA",
                                    "O driver não informou as colunas do SQL.",
                                    2);
                        }
                        validateColumns(metadata, endpoint);
                        JdbcColumnTypes.validate(metadata);
                    });
        } catch (SQLException failure) {
            String state = failure.getSQLState();
            if (state != null && state.matches("42[A-Z0-9]{3}")) {
                throw new OperationException(
                        "QUERY_PREPARE",
                        "O banco recusou o SQL. Confira sintaxe, objetos e permissões (SQLSTATE "
                                + state
                                + ").",
                        "42501".equals(state) ? 4 : 2);
            }
            throw failure;
        }
    }
}
