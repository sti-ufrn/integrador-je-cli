package br.ufrn.sti.je.cli;

import static org.assertj.core.api.Assertions.assertThat;

import br.ufrn.sti.je.testing.ComposeDatabase;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class CliWorkflowIT {
    @TempDir static Path shared;
    @TempDir Path directory;
    private static final ComposeDatabase POSTGRES = new ComposeDatabase("postgresql");
    private static SSLContext previousTls;
    private static SSLContext tls;
    private final JsonMapper json = JsonMapper.builder().build();
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private final List<List<String>> userAgents = new CopyOnWriteArrayList<>();
    private final Map<String, String> environment = new HashMap<>();
    private final List<String> loginBodies = new CopyOnWriteArrayList<>();
    private HttpsServer server;
    private volatile int authStatus = 200;
    private volatile int firstBatchStatus;
    private volatile int dataStatus = 200;
    private volatile String dataBody = "";
    private ByteArrayOutputStream liveErrors;
    private final List<String> progressAtRequest = new CopyOnWriteArrayList<>();
    private Path students;
    private Path enrollments;
    private String stdout;
    private String stderr;
    private int swaggerStatus = 200;
    private volatile String loginResponse;
    private final List<String> diagnostics = new CopyOnWriteArrayList<>();

    @BeforeAll
    static void infrastructure() throws Exception {
        POSTGRES.start();
        Path keys = shared.resolve("fixture.p12");
        Process process =
                new ProcessBuilder(
                                Path.of(System.getProperty("java.home"), "bin", "keytool")
                                        .toString(),
                                "-genkeypair",
                                "-alias",
                                "fixture",
                                "-keyalg",
                                "RSA",
                                "-keysize",
                                "2048",
                                "-validity",
                                "2",
                                "-storetype",
                                "PKCS12",
                                "-keystore",
                                keys.toString(),
                                "-storepass",
                                "changeit",
                                "-dname",
                                "CN=localhost",
                                "-ext",
                                "SAN=IP:127.0.0.1,DNS:localhost")
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .start();
        if (process.waitFor() != 0) {
            throw new IllegalStateException("Falha ao preparar certificado efêmero de testes.");
        }
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (var stream = Files.newInputStream(keys)) {
            store.load(stream, "changeit".toCharArray());
        }
        var keysFactory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keysFactory.init(store, "changeit".toCharArray());
        var trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(store);
        tls = SSLContext.getInstance("TLS");
        tls.init(keysFactory.getKeyManagers(), trust.getTrustManagers(), null);
        previousTls = SSLContext.getDefault();
        SSLContext.setDefault(tls);
    }

    @AfterAll
    static void release() {
        SSLContext.setDefault(previousTls);
        POSTGRES.stop();
    }

    @BeforeEach
    void fixture() throws Exception {
        server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(tls));
        server.createContext(
                "/api/recebimento/swagger-ui/index.html",
                exchange -> {
                    diagnostics.add(exchange.getRequestMethod());
                    userAgents.add(exchange.getRequestHeaders().get("User-Agent"));
                    boolean anonymous =
                            exchange.getRequestHeaders().getFirst("Authorization") == null
                                    && exchange.getRequestBody().readAllBytes().length == 0;
                    exchange.sendResponseHeaders(anonymous ? swaggerStatus : 400, -1);
                    exchange.close();
                });
        server.createContext(
                "/",
                exchange -> {
                    String path = exchange.getRequestURI().getPath();
                    paths.add(path);
                    userAgents.add(exchange.getRequestHeaders().get("User-Agent"));
                    progressAtRequest.add(
                            liveErrors == null ? "" : liveErrors.toString(StandardCharsets.UTF_8));
                    boolean login = path.endsWith("/auth/login");
                    String body =
                            new String(
                                    exchange.getRequestBody().readAllBytes(),
                                    StandardCharsets.UTF_8);
                    if (login) {
                        loginBodies.add(body);
                        if (!"POST".equals(exchange.getRequestMethod())
                                || !"application/json"
                                        .equals(exchange.getRequestHeaders().getFirst("Accept"))
                                || !"application/json"
                                        .equals(
                                                exchange.getRequestHeaders()
                                                        .getFirst("Content-Type"))
                                || exchange.getRequestHeaders().containsKey("Authorization")) {
                            exchange.sendResponseHeaders(415, -1);
                            exchange.close();
                            return;
                        }
                    }
                    String token =
                            "e30."
                                    + Base64.getUrlEncoder()
                                            .withoutPadding()
                                            .encodeToString(
                                                    ("{\"exp\":"
                                                                    + Instant.now()
                                                                            .plusSeconds(3600)
                                                                            .getEpochSecond()
                                                                    + "}")
                                                            .getBytes(StandardCharsets.UTF_8))
                                    + ".synthetic";
                    byte[] response =
                            (login
                                            ? java.util.Objects.requireNonNullElse(
                                                    loginResponse,
                                                    "{\"accessToken\":\"" + token + "\"}")
                                            : dataBody)
                                    .getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(
                            login
                                    ? authStatus
                                    : (paths.size() == 2 && firstBatchStatus != 0
                                            ? firstBatchStatus
                                            : dataStatus),
                            response.length == 0 ? -1 : response.length);
                    exchange.getResponseBody().write(response);
                    exchange.close();
                });
        server.start();
        students = directory.resolve("students.sql");
        enrollments = directory.resolve("enrollments.sql");
        Path root = Path.of(System.getProperty("project.root"));
        Files.copy(
                root.resolve("integrador-je-cli/src/test/resources/sql/students-mec.sql"),
                students);
        Files.copy(
                root.resolve("integrador-je-cli/src/test/resources/sql/enrollments-mec.sql"),
                enrollments);
        environment.putAll(
                Map.of(
                        "JE_BASE_URL",
                        "https://127.0.0.1:" + server.getAddress().getPort(),
                        "JE_INSTITUTION",
                        "UFRN",
                        "JE_STATE_DIR",
                        directory.resolve("state").toString(),
                        "SOURCE_JDBC_URL",
                        POSTGRES.getJdbcUrl(),
                        "SOURCE_USERNAME",
                        POSTGRES.getUsername(),
                        "SOURCE_PASSWORD",
                        POSTGRES.getPassword(),
                        "SOURCE_STUDENTS_QUERY",
                        students.toString(),
                        "SOURCE_ENROLLMENTS_QUERY",
                        enrollments.toString()));
        Files.writeString(
                directory.resolve(".env"),
                "JE_USERNAME=fixture\nJE_PASSWORD='literal${HOME}#secret'\n");
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private int cli(String... args) {
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();
        liveErrors = err;
        int exit =
                CliApplication.execute(
                        args,
                        new PrintStream(out, true, StandardCharsets.UTF_8),
                        new PrintStream(err, true, StandardCharsets.UTF_8),
                        environment,
                        directory.resolve(".env"));
        stdout = out.toString(StandardCharsets.UTF_8);
        stderr = err.toString(StandardCharsets.UTF_8);
        assertThat(stdout + stderr)
                .doesNotContain(
                        "literal${HOME}",
                        "secret",
                        "Pessoa Fictícia",
                        "accessToken",
                        "52998224725",
                        "Bearer",
                        ".synthetic");
        return exit;
    }

    private JsonNode report() {
        return json.readTree(stdout);
    }

    @Test
    void verboseStreamsStagesAndHttpResultsWithoutChangingJsonOrExposingData() {
        dataBody = "{\"echo\":\"Pessoa Fictícia 52998224725 literal${HOME}#secret\"}";
        assertThat(cli("run", "--verbose", "--format", "json")).isZero();
        assertThat(report().path("exitCode").asInt()).isZero();
        assertThat(stderr)
                .contains(
                        "Extração",
                        "Autenticação",
                        "HTTP 200",
                        "estudantes-1",
                        "matriculas-2",
                        "aceito",
                        "ms");
        assertThat(stdout).doesNotContain("[progresso]");
        assertThat(stderr).containsOnlyOnce("Autenticação JE: POST");
        assertThat(progressAtRequest.get(0)).contains("Autenticação");
        assertThat(progressAtRequest.get(1)).contains("Enviando lote estudantes-1");
        assertThat(progressAtRequest.get(2)).contains("Enviando lote matriculas-2");
    }

    @Test
    void incrementalCyclesPersistCutoffAndDoNotResendUnchangedData() throws Exception {
        String studentQuery = Files.readString(students).replaceFirst(";\\s*$", "");
        String enrollmentQuery = Files.readString(enrollments).replaceFirst(";\\s*$", "");
        Files.writeString(
                students,
                "SELECT s.*, 'student-fixture'::text AS \"__source_reference\" FROM ("
                        + studentQuery
                        + ") s WHERE CAST(:students_since AS timestamptz) IS NULL"
                        + " OR 'student-fixture' IN (:pending_student_ids)"
                        + " OR 'enrollment-fixture' IN (:pending_enrollment_ids)");
        Files.writeString(
                enrollments,
                "SELECT e.*, 'enrollment-fixture'::text AS \"__source_reference\" FROM ("
                        + enrollmentQuery
                        + ") e WHERE CAST(:enrollments_since AS timestamptz) IS NULL"
                        + " OR 'enrollment-fixture' IN (:pending_enrollment_ids)");

        assertThat(cli("run", "--format", "json")).isZero();
        String firstId = report().path("runId").asString();
        assertThat(paths).hasSize(3);
        assertThat(
                        Files.exists(
                                directory.resolve(
                                        "state/runs/" + firstId + "/batches/estudantes-1.json")))
                .isFalse();
        assertThat(cli("run", "--format", "json")).isZero();
        assertThat(report().path("counts").path("STUDENTS").path("read").asInt()).isZero();
        assertThat(report().path("counts").path("ENROLLMENTS").path("read").asInt()).isZero();
        assertThat(paths).hasSize(3);
    }

    @Test
    void referencesWithoutDateParametersKeepFullModeAndIdentifyPendingRecords() throws Exception {
        String studentQuery = Files.readString(students).replaceFirst(";\\s*$", "");
        String enrollmentQuery = Files.readString(enrollments).replaceFirst(";\\s*$", "");
        Files.writeString(
                students,
                "SELECT s.*, 'student-fixture'::text AS \"__source_reference\" FROM ("
                        + studentQuery
                        + ") s");
        Files.writeString(
                enrollments,
                "SELECT e.*, 'enrollment-fixture'::text AS \"__source_reference\" FROM ("
                        + enrollmentQuery
                        + ") e");
        dataStatus = 400;
        dataBody = "[{\"cpfEstudante\":\"inválido\"}]";
        assertThat(cli("run", "--format", "json")).isEqualTo(3);
        String firstId = report().path("runId").asString();
        assertThat(report().path("incremental").asBoolean()).isFalse();
        var csv = directory.resolve("state/runs/" + firstId + "/pending.csv");
        assertThat(Files.readString(csv))
                .contains(
                        "student-fixture",
                        "enrollment-fixture",
                        "lote_rejeitado",
                        "aguarda_estudante",
                        "cpfEstudante")
                .doesNotContain("99732948078", "Pessoa Fictícia");
        assertThat(Files.getPosixFilePermissions(csv))
                .isEqualTo(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
        assertThat(cli("resume", "--run-id", firstId)).isEqualTo(3);
        dataStatus = 200;
        dataBody = "";
        assertThat(cli("run", "--format", "json")).isZero();
        assertThat(report().path("counts").path("STUDENTS").path("accepted").asInt()).isEqualTo(1);
        assertThat(report().path("counts").path("ENROLLMENTS").path("accepted").asInt())
                .isEqualTo(1);
    }

    @Test
    void unknown400KeepsIndependentBatchesMovingAndPreservesUncertainRows() throws Exception {
        environment.put("JE_BATCH_SIZE", "2");
        String student = Files.readString(students).replaceFirst(";\\s*$", "");
        String enrollment = Files.readString(enrollments).replaceFirst(";\\s*$", "");
        Files.writeString(
                students,
                student
                        + "\nUNION ALL\n"
                        + student.replace("99732948078", "11144477735")
                        + "\nUNION ALL\n"
                        + student.replace("99732948078", "52998224725"));
        Files.writeString(
                enrollments,
                enrollment + "\nUNION ALL\n" + enrollment.replace("99732948078", "52998224725"));
        firstBatchStatus = 400;
        assertThat(cli("run", "--format", "json")).isEqualTo(5);
        String id = report().path("runId").asString();
        var counts = report().path("counts");
        assertThat(counts.path("STUDENTS").path("uncertain").asInt()).isEqualTo(2);
        assertThat(counts.path("ENROLLMENTS").path("accepted").asInt()).isOne();
        assertThat(counts.path("ENROLLMENTS").path("pending").asInt()).isOne();
        assertThat(paths).hasSize(4);
        var csv = directory.resolve("state/runs/" + id + "/pending.csv");
        assertThat(Files.readString(csv))
                .contains("sem_confirmacao", "aguarda_estudante")
                .doesNotContain("99732948078");
        assertThat(cli("resume", "--run-id", id)).isEqualTo(5);
        assertThat(paths).hasSize(4);
        assertThat(Files.readString(csv)).contains("sem_confirmacao", "aguarda_estudante");
    }

    @Test
    void verboseRejectionShowsStatusAndHoldsDependentEnrollments() {
        dataStatus = 422;
        dataBody =
                "[{\"cpfEstudante\":\"Pessoa Fictícia Integrador 52998224725"
                        + " literal${HOME}#secret\"}]";
        assertThat(cli("run", "--verbose", "--format", "json")).isEqualTo(3);
        assertThat(stderr)
                .contains("HTTP 422", "rejeitado")
                .doesNotContain("Enviando lote matriculas");
        assertThat(report().path("exitCode").asInt()).isEqualTo(3);
        assertThat(paths).hasSize(2);
    }

    @Test
    void verboseAuthenticationFailureAndResumeKeepTheirExitAndSequence() {
        swaggerStatus = 503;
        authStatus = 401;
        assertThat(cli("run", "--verbose", "--format", "json")).isEqualTo(4);
        assertThat(stderr).contains("HTTP 401", "não confirmada").doesNotContain("Enviando lote");
        String id = report().path("runId").asString();
        authStatus = 200;
        assertThat(
                        cli(
                                "resume",
                                "--parallelism",
                                "2",
                                "--batch-interval",
                                "2ms",
                                "--run-id",
                                id,
                                "--verbose",
                                "--format",
                                "json"))
                .isZero();
        assertThat(stderr).contains("Retomada", "HTTP 200");
        assertThat(diagnostics).isEmpty();
        assertThat(report().path("exitCode").asInt()).isZero();
    }

    @Test
    void verboseDryRunAndValidateUseOnlyRequestedConnections() {
        assertThat(cli("run", "--verbose", "--dry-run", "--format", "json")).isZero();
        assertThat(stderr)
                .contains("Extração", "Simulação")
                .doesNotContain("Autenticação", "Enviando lote");
        assertThat(paths).isEmpty();
        assertThat(cli("validate", "--verbose", "--connect-source", "--authenticate")).isZero();
        assertThat(stderr).contains("Conexão da origem", "Autenticação", "HTTP 200");
    }

    @Test
    void everyJeRequestIdentifiesTheCliAndItsBuildVersion() {
        assertThat(cli("--about")).isZero();
        assertThat(cli("--test-conn")).isZero();
        assertThat(cli("run", "--format", "json")).isZero();
        assertThat(diagnostics).containsExactly("GET");
        assertThat(paths)
                .containsExactly(
                        "/api/recebimento/auth/login",
                        "/api/recebimento/auth/login",
                        "/api/v1/recebimento/estudantes",
                        "/api/v1/recebimento/matriculas");
        String expected = "integrador-je-cli/" + System.getProperty("cli.version");
        assertThat(userAgents)
                .hasSize(5)
                .allSatisfy(values -> assertThat(values).containsExactly(expected));
    }

    @Test
    void defaultModeDoesNotPrintProgress() {
        assertThat(cli("run", "--format", "json")).isZero();
        assertThat(stderr.lines().count()).isEqualTo(1);
        assertThat(stderr).contains("conexão JDBC confirmada");
        assertThat(report().path("exitCode").asInt()).isZero();
    }

    @Test
    void previousContractRemainsReadableButCannotResumeEvenWithChecksDisabled() throws Exception {
        assertThat(cli("run", "--dry-run", "--format", "json")).isZero();
        String id = report().path("runId").asString();
        Path manifest = directory.resolve("state/runs/" + id + "/manifest.json");
        String original = Files.readString(manifest);
        assertThat(original).contains("mec-v1-doc-v5");
        var previous =
                (ObjectNode) json.readTree(original.replace("mec-v1-doc-v5", "mec-v1-20261204"));
        previous.remove("validation");
        String historical = json.writeValueAsString(previous);
        Files.writeString(manifest, historical);
        assertThat(cli("report", "--run-id", id, "--format", "json")).isZero();
        assertThat(stdout).contains("mec-v1-20261204");
        assertThat(cli("resume", "--run-id", id)).isEqualTo(2);
        assertThat(cli("resume", "--run-id", id, "--skip-conn-check")).isEqualTo(2);
        assertThat(stderr).contains("CONTRACT_MISMATCH");
        assertThat(Files.readString(manifest)).isEqualTo(historical);
        assertThat(diagnostics).isEmpty();
        assertThat(paths).isEmpty();
    }

    @Test
    void legacyClosedRunAndResolutionsRemainReadableAndUntouched() throws Exception {
        assertThat(cli("run", "--dry-run", "--format", "json")).isZero();
        String id = report().path("runId").asString();
        Path file = directory.resolve("state/runs/" + id + "/manifest.json");
        var legacy = (ObjectNode) json.readTree(Files.readString(file));
        legacy.put("phase", "CLOSED");
        legacy.put("dryRun", false);
        legacy.putArray("resolutions")
                .addObject()
                .put("batchId", "estudantes-1")
                .put("decision", "accepted")
                .put("sha256", "fixture")
                .put("operator", "fixture")
                .put("evidence", "fixture-123")
                .put("at", "2026-10-29T12:00:00Z");
        String original = json.writeValueAsString(legacy);
        Files.writeString(file, original);
        assertThat(cli("report", "--run-id", id, "--format", "json")).isZero();
        assertThat(report().path("outcome").asString()).isEqualTo("encerrada pelo operador");
        assertThat(cli("resume", "--run-id", id)).isEqualTo(3);
        assertThat(cli("run", "--dry-run")).isZero();
        assertThat(Files.readString(file)).isEqualTo(original);
        assertThat(paths).isEmpty();
    }

    @Test
    void rejectsOldAliasesAndWrongTypesWithoutShowingSqlOrFetchingData() throws Exception {
        Path sql =
                Path.of(
                        System.getProperty("project.root"),
                        "integrador-je-cli/src/test/resources/sql");
        String current = Files.readString(students);
        Files.writeString(students, Files.readString(sql.resolve("students.sql")));
        Files.writeString(enrollments, Files.readString(sql.resolve("enrollments.sql")));
        assertThat(cli("--test-conn")).isEqualTo(2);
        assertThat(stderr).contains("Faltam sexo, dataAtualizacaoCadastro", "colunas extras");
        Files.writeString(
                students,
                current.replace("1::integer", "1::text")
                        .replace("ARRAY[0]::integer[]", "1")
                        .replace("12:00:00Z'::text", "12:00:00'::timestamp"));
        assertThat(cli("--test-conn")).isEqualTo(2);
        assertThat(stderr)
                .contains(
                        "Tipos JDBC incompatíveis em sexo, tiposDeficiencia,"
                                + " dataAtualizacaoCadastro")
                .doesNotContain("::timestamp");
        assertThat(paths).hasSize(2).containsOnly("/api/recebimento/auth/login");
    }

    @Test
    void missingQueriesDoNotPreventConnectionChecks() throws Exception {
        Files.delete(students);
        Files.delete(enrollments);
        Files.delete(directory.resolve(".env"));
        environment.remove("JE_INSTITUTION");
        assertThat(cli("--test-conn")).isEqualTo(2);
        assertThat(stderr)
                .contains(
                        "conexão JDBC confirmada",
                        "Swagger JE (127.0.0.1:",
                        "HTTP 200",
                        "[FALHA      ] Consulta de estudantes",
                        "[FALHA      ] Consulta de matrículas",
                        "[NÃO TESTADA] Autenticação JE",
                        "JE_USERNAME",
                        "Arquivo SQL ausente");
        environment.put("SOURCE_JDBC_URL", "jdbc:postgresql://127.0.0.1:1/db?password=secret");
        assertThat(cli("--test-conn")).isEqualTo(4);
        assertThat(stderr)
                .contains(
                        "Origem (127.0.0.1:1)",
                        "indisponível",
                        "HTTP 200",
                        "[NÃO TESTADA] Consulta de estudantes",
                        "[NÃO TESTADA] Consulta de matrículas");
        assertThat(diagnostics).containsExactly("GET", "GET");
        assertThat(paths).isEmpty();
        assertThat(directory.resolve("state")).doesNotExist();
    }

    @Test
    void describesQueriesEvenWhenSwaggerIsDeniedWithoutFetchingRecords() throws Exception {
        swaggerStatus = 401;
        Files.writeString(
                students,
                Files.readString(students)
                        .replace("0::integer", "(1 / (random() * 0)::integer)")
                        .replace(";", " WHERE :students_since::timestamp IS NULL;"));
        Files.delete(enrollments);
        assertThat(cli("--test-conn")).isEqualTo(4);
        assertThat(stderr)
                .contains(
                        "[OK         ] Origem",
                        "[FALHA      ] Swagger JE",
                        "HTTP 401",
                        "[OK         ] Consulta de estudantes",
                        "[FALHA      ] Consulta de matrículas");
        assertThat(paths).hasSize(1).containsOnly("/api/recebimento/auth/login");
        assertThat(directory.resolve("state")).doesNotExist();
    }

    @Test
    void reportsInvalidSqlAndContractMismatchesIndependently() throws Exception {
        Files.writeString(students, "SELECT * FROM unknown_private_table");
        Files.writeString(enrollments, "SELECT 'secret' AS personal");
        assertThat(cli("--test-conn")).isEqualTo(2);
        assertThat(stderr)
                .contains("42P01", "Faltam cpfEstudante")
                .doesNotContain("unknown_private_table", "personal");
        Files.writeString(students, "SELECT :unknown_param");
        Files.writeString(enrollments, "DELETE FROM unknown_private_table");
        assertThat(cli("--test-conn")).isEqualTo(2);
        assertThat(stderr)
                .contains("Parâmetros SQL", "SELECT ou WITH")
                .doesNotContain("unknown_param");
        assertThat(paths).hasSize(2).containsOnly("/api/recebimento/auth/login");
    }

    @Test
    void missingSwaggerDoesNotImplyMissingApiAndServiceFailureIsReported() {
        swaggerStatus = 404;
        assertThat(cli("--test-conn")).isZero();
        assertThat(stderr)
                .contains("[AVISO      ] Swagger JE", "HTTP 404", "Swagger não confirmado");
        swaggerStatus = 405;
        assertThat(cli("--test-conn")).isZero();
        assertThat(stderr).contains("HTTP 405", "[OK         ] Autenticação JE");
        swaggerStatus = 503;
        assertThat(cli("--test-conn")).isEqualTo(4);
        assertThat(stderr).contains("HTTP 503");
        assertThat(paths).hasSize(3).containsOnly("/api/recebimento/auth/login");
    }

    @Test
    void deniedSwaggerIsReportedOnlyByExplicitDiagnosis() {
        swaggerStatus = 403;
        assertThat(cli("--help")).isZero();
        assertThat(stdout).contains("(STI)\n\nUso:");
        assertThat(stderr).isEmpty();
        assertThat(cli("--version")).isZero();
        assertThat(stderr).isEmpty();
        assertThat(cli("--about", "--skip-conn-check")).isZero();
        assertThat(stdout).doesNotContain("[source-", "[destination-");
        assertThat(stderr).isEmpty();
        assertThat(cli("--test-conn")).isEqualTo(4);
        assertThat(stderr).contains("HTTP 403", "[OK         ] Autenticação JE");
        assertThat(paths).containsExactly("/api/recebimento/auth/login");
        paths.clear();
        assertThat(cli("run", "--format", "json")).isZero();
        assertThat(report().path("exitCode").asInt()).isZero();
        assertThat(paths)
                .containsExactly(
                        "/api/recebimento/auth/login",
                        "/api/v1/recebimento/estudantes",
                        "/api/v1/recebimento/matriculas");
        assertThat(diagnostics).containsExactly("GET");
    }

    @Test
    void missingDestinationAllowsLocalWorkAndStopsRemoteOperations() {
        environment.remove("JE_BASE_URL");
        assertThat(cli("validate", "--connect-source")).isZero();
        assertThat(cli("run", "--dry-run", "--format", "json")).isZero();
        assertThat(report().path("identity").path("target").asString()).isEmpty();
        String id = report().path("runId").asString();
        assertThat(cli("report", "--run-id", id)).isZero();
        for (String[] args :
                new String[][] {
                    {"run"},
                    {"run", "--skip-conn-check"},
                    {"resume", "--run-id", id},
                    {"validate", "--authenticate"},
                    {"--test-conn"}
                }) {
            assertThat(cli(args)).as(String.join(" ", args)).isEqualTo(2);
            assertThat(stderr).contains("JE_BASE_URL");
        }
        assertThat(stderr)
                .contains(
                        "[OK         ] Origem",
                        "[OK         ] Consulta de estudantes",
                        "[OK         ] Consulta de matrículas",
                        "[NÃO TESTADA] Autenticação JE");
        assertThat(paths).isEmpty();
        assertThat(diagnostics).isEmpty();
    }

    @Test
    void failedJdbcPrecheckCanBeSkippedButExtractionStillRequiresTheSource() {
        environment.put("SOURCE_JDBC_URL", "jdbc:postgresql://127.0.0.1:1/db");
        assertThat(cli("run")).isEqualTo(4);
        assertThat(stderr).contains("CONNECTION_CHECK", "--skip-conn-check");
        assertThat(directory.resolve("state")).doesNotExist();
        assertThat(cli("run", "--dry-run", "--skip-conn-check")).isNotZero();
        assertThat(stderr).doesNotContain("CONNECTION_CHECK");
        assertThat(paths).isEmpty();
        assertThat(diagnostics).isEmpty();
    }

    @Test
    void informationalCommandsDoNotAccessEitherService() throws Exception {
        try (var listener =
                new java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            listener.setSoTimeout(100);
            environment.put(
                    "SOURCE_JDBC_URL",
                    "jdbc:postgresql://127.0.0.1:" + listener.getLocalPort() + "/db");
            for (String[] args :
                    new String[][] {
                        {},
                        {"--help"},
                        {"help", "run"},
                        {"validate", "-h"},
                        {"--about"},
                        {"--version"}
                    }) {
                assertThat(cli(args)).isZero();
                assertThat(stdout).doesNotContain("[source-", "[destination-");
                assertThat(stderr).isEmpty();
            }
            org.assertj.core.api.Assertions.assertThatThrownBy(listener::accept)
                    .isInstanceOf(java.net.SocketTimeoutException.class);
        }
        assertThat(diagnostics).isEmpty();
        assertThat(paths).isEmpty();
    }

    @Test
    void rejectedLoginDoesNotDiscloseResponseOrSkipSqlChecks() throws Exception {
        authStatus = 400;
        loginResponse = "{\"message\":\"secret\",\"accessToken\":\".synthetic\"}";
        Files.writeString(enrollments, "");
        assertThat(cli("--test-conn")).isEqualTo(4);
        assertThat(stderr)
                .contains(
                        "[OK         ] Swagger JE",
                        "HTTP 200",
                        "[FALHA      ] Autenticação JE",
                        "HTTP 400",
                        "[OK         ] Consulta de estudantes",
                        "[FALHA      ] Consulta de matrículas");
        assertThat(paths).containsExactly("/api/recebimento/auth/login");
        assertThat(json.readTree(loginBodies.getFirst()))
                .isEqualTo(
                        json.readTree(
                                "{\"usuario\":\"fixture\",\"senha\":\"literal${HOME}#secret\"}"));
        assertThat(directory.resolve("state")).doesNotExist();
    }

    @Test
    void successfulStatusWithoutTokenFailsEvenIfDatabaseIsOffline() {
        loginResponse = "{\"message\":\"secret\"}";
        environment.put("SOURCE_JDBC_URL", "jdbc:postgresql://127.0.0.1:1/db");
        assertThat(cli("--test-conn")).isEqualTo(4);
        assertThat(stderr)
                .contains(
                        "[FALHA      ] Autenticação JE",
                        "sem token válido (HTTP 200)",
                        "[NÃO TESTADA] Consulta de estudantes");
        assertThat(paths).containsExactly("/api/recebimento/auth/login");
    }

    @Test
    void emptyPasswordOrUnsafeDestinationPreventsLogin() {
        environment.put("JE_PASSWORD", " ");
        assertThat(cli("--test-conn")).isEqualTo(2);
        assertThat(stderr).contains("[NÃO TESTADA] Autenticação JE", "JE_PASSWORD");
        environment.remove("JE_PASSWORD");
        environment.put("JE_BASE_URL", "http://127.0.0.1");
        assertThat(cli("--test-conn")).isEqualTo(2);
        assertThat(stderr).contains("[NÃO TESTADA] Autenticação JE", "JE_BASE_URL");
        assertThat(paths).isEmpty();
    }

    @Test
    void aboutShowsTheDescriptionAfterTheHeader() {
        assertThat(cli("--about")).isZero();
        assertThat(stdout)
                .contains(
                        "(UFRN)\n"
                                + "Superintendência de Tecnologia da Informação (STI)\n"
                                + "\n"
                                + "Valida")
                .doesNotContain("localhost", "HTTPS respondeu", "porta TCP", "\033");
        assertThat(stderr).isEmpty();
        assertThat(diagnostics).isEmpty();
        assertThat(paths).isEmpty();
    }

    @Test
    void standardDatasourceConfigurationConnectsToTheConfiguredDatabase() {
        environment.put("SOURCE_JDBC_URL", "jdbc:postgresql://127.0.0.1:1/unavailable");
        environment.put("spring.datasource.url", POSTGRES.getJdbcUrl());
        environment.put("SOURCE_PASSWORD", "wrong-password");
        environment.put("spring.datasource.password", POSTGRES.getPassword());
        assertThat(cli("validate", "--connect-source")).isZero();
        assertThat(stdout).contains("Conexão da origem: confirmada");
    }

    @Test
    void canonicalJeCredentialsAreReadLiterallyWithoutBeingPrinted() {
        environment.put("integrator.destination.username", "config-operator");
        environment.put("integrator.destination.password", "raw${HOME}#value");
        assertThat(cli("validate", "--authenticate")).isZero();
        assertThat(loginBodies.getFirst()).contains("config-operator", "raw${HOME}#value");
        assertThat(stdout + stderr).doesNotContain("config-operator", "raw${HOME}#value");
    }

    @Test
    void verboseDistinguishesHttpDenialAndUncertainResponse() {
        dataStatus = 403;
        assertThat(cli("run", "--verbose", "--format", "json")).isEqualTo(4);
        assertThat(stderr).contains("HTTP 403", "pendente");
        String id = report().path("runId").asString();
        dataStatus = 503;
        assertThat(cli("resume", "--run-id", id, "--verbose", "--format", "json")).isEqualTo(5);
        assertThat(stderr)
                .contains("HTTP 503", "resultado incerto")
                .doesNotContain("Envio concluído");
    }

    @Test
    void validatesSimulatesSendsAndRendersStandardReports() throws Exception {
        assertThat(cli("validate", "--connect-source", "--authenticate")).isZero();
        assertThat(loginBodies.getFirst()).contains("literal${HOME}#secret");
        paths.clear();
        assertThat(cli("run", "--dry-run", "--format", "json")).isZero();
        assertThat(report().path("counts").path("STUDENTS").path("accepted").asLong()).isZero();
        assertThat(paths).isEmpty();
        assertThat(cli("run", "--format", "json")).isZero();
        JsonNode report = report();
        String id = report.path("runId").asString();
        assertThat(paths)
                .containsExactly(
                        "/api/recebimento/auth/login",
                        "/api/v1/recebimento/estudantes",
                        "/api/v1/recebimento/matriculas");
        assertThat(report.path("counts").path("STUDENTS").path("accepted").asLong()).isEqualTo(1);
        assertThat(report.path("counts").path("ENROLLMENTS").path("accepted").asLong())
                .isEqualTo(1);
        environment.clear();
        environment.put("JE_STATE_DIR", directory.resolve("state").toString());
        Files.delete(directory.resolve(".env"));
        assertThat(cli("report", "--run-id", id, "--format", "json")).isZero();
        assertThat(report()).isEqualTo(report);
        assertThat(cli("report", "--run-id", id, "--format", "markdown")).isZero();
        assertThat(stdout)
                .contains(
                        "# Relatório de execução", "concluída", "Estudantes", "Matrículas", "UTC");
        assertThat(Files.readString(directory.resolve("state/runs/" + id + "/report.md")))
                .contains("concluída");
    }

    @Test
    void authFailurePausesAndResumeUsesPreparedPayloadsWithoutSource() throws Exception {
        authStatus = 401;
        assertThat(cli("run", "--format", "json")).isEqualTo(4);
        String id = report().path("runId").asString();
        assertThat(cli("report", "--run-id", id)).isZero();
        assertThat(stdout).contains("./integrador-je resume --run-id " + id);
        assertThat(paths).hasSize(1);
        Files.delete(students);
        Files.delete(enrollments);
        environment.remove("SOURCE_PASSWORD");
        authStatus = 200;
        assertThat(
                        cli(
                                "resume",
                                "--parallelism",
                                "2",
                                "--batch-interval",
                                "2ms",
                                "--run-id",
                                id,
                                "--format",
                                "json"))
                .isZero();
        assertThat(report().path("outcome").asString()).isEqualTo("concluída");
        assertThat(paths).hasSize(4);
    }

    @Test
    void uncertaintyRequiresExplicitEvidenceAndNeverRetriesAutomatically() {
        dataStatus = 500;
        assertThat(cli("run", "--format", "json")).isEqualTo(5);
        String id = report().path("runId").asString();
        assertThat(cli("report", "--run-id", id)).isZero();
        assertThat(stdout).contains("chamado", "pending.csv").doesNotContain("--decision");
        assertThat(cli("resume", "--run-id", id)).isEqualTo(5);
        assertThat(paths).hasSize(2);
        dataStatus = 200;
        assertThat(cli("run", "--format", "json")).isZero();
        assertThat(report().path("runId").asString()).isNotEqualTo(id);
        assertThat(cli("report", "--run-id", id, "--format", "json")).isZero();
        assertThat(report().path("exitCode").asInt()).isEqualTo(5);
    }

    @Test
    void rejectionAllowsNewRunButNeverAutomaticRetry() {
        dataStatus = 400;
        dataBody = "[{\"cpfEstudante\":\"inválido\"}]";
        assertThat(cli("run", "--format", "json")).isEqualTo(3);
        String id = report().path("runId").asString();
        assertThat(cli("resume", "--run-id", id)).isEqualTo(3);
        assertThat(stderr).contains("run --dry-run");
        assertThat(paths).hasSize(2);
        dataStatus = 200;
        dataBody = "";
        assertThat(cli("run")).isZero();
        assertThat(stdout).contains("concluída");
    }

    @Test
    void invalidLocalDataAndBrokenSqlProduceReportsWithoutRemoteCalls() throws Exception {
        String query =
                Files.readString(students).replace("'Pessoa Fictícia Integrador'", "'Inválido'");
        Files.writeString(students, query);
        assertThat(cli("run", "--verbose", "--format", "json")).isEqualTo(3);
        assertThat(report().path("counts").path("STUDENTS").path("rejectedLocal").asLong())
                .isEqualTo(1);
        assertThat(stderr).contains("Validação local rejeitou registros");
        assertThat(paths).isEmpty();
        Files.writeString(students, "SELECT unknown FROM missing_table");
        assertThat(cli("run", "--verbose", "--format", "json")).isEqualTo(4);
        assertThat(report().path("outcome").asString()).isEqualTo("falhou na extração");
        assertThat(stderr).contains("Extração interrompida");
        assertThat(paths).isEmpty();
    }

    @Test
    void localValidationRejectsInvalidTokenLimitsWithoutAuthenticating() {
        environment.put("JE_TOKEN_VALIDITY", "4h");
        assertThat(cli("validate")).isEqualTo(2);
        environment.put("JE_TOKEN_VALIDITY", "3h");
        environment.put("JE_HTTP_TIMEOUT", "0s");
        assertThat(cli("validate")).isEqualTo(2);
        assertThat(paths).isEmpty();
    }

    @Test
    void reportRepairsMissingAndStaleDerivedFilesBeforeAnnouncingTheirPath() throws Exception {
        assertThat(cli("run", "--format", "json")).isZero();
        String id = report().path("runId").asString();
        Path folder = directory.resolve("state/runs/" + id);
        Files.writeString(folder.resolve("report.md"), "relatório obsoleto");
        Files.delete(folder.resolve("report.json"));
        assertThat(cli("report", "--run-id", id)).isZero();
        assertThat(Files.readString(folder.resolve("report.md")))
                .contains("concluída")
                .doesNotContain("obsoleto");
        assertThat(
                        json.readTree(Files.readString(folder.resolve("report.json")))
                                .path("outcome")
                                .asString())
                .isEqualTo("concluída");
    }
}
