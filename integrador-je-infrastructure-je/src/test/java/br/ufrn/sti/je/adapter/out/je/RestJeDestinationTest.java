package br.ufrn.sti.je.adapter.out.je;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufrn.sti.je.application.model.BatchState;
import br.ufrn.sti.je.application.model.OperationException;
import br.ufrn.sti.je.domain.model.AcademicRecord;
import br.ufrn.sti.je.domain.model.Endpoint;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RestJeDestinationTest {
    private HttpServer server;
    private final List<RestJeDestination> clients = new java.util.ArrayList<>();
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private final List<String> bodies = new CopyOnWriteArrayList<>();
    private final List<String> authorization = new CopyOnWriteArrayList<>();
    private final MutableClock clock = new MutableClock();
    private volatile int loginStatus = 200;
    private volatile int dataStatus = 200;
    private volatile String dataBody = "";
    private volatile String loginBody;
    private volatile String contentType = "application/json";
    private volatile long delay;
    private volatile String retryAfter;

    @BeforeEach
    void start() throws Exception {
        loginBody = "{\"accessToken\":\"" + token(clock.instant().plusSeconds(10800)) + "\"}";
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/",
                exchange -> {
                    paths.add(exchange.getRequestURI().getPath());
                    bodies.add(
                            new String(
                                    exchange.getRequestBody().readAllBytes(),
                                    StandardCharsets.UTF_8));
                    authorization.add(
                            String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
                    boolean login = exchange.getRequestURI().getPath().endsWith("/auth/login");
                    if (!login && delay > 0) {
                        try {
                            Thread.sleep(delay);
                        } catch (InterruptedException exception) {
                            Thread.currentThread().interrupt();
                        }
                    }
                    byte[] bytes = (login ? loginBody : dataBody).getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders()
                            .set("Content-Type", login ? "application/json" : contentType);
                    if (retryAfter != null) {
                        exchange.getResponseHeaders().set("Retry-After", retryAfter);
                    }
                    if ((login ? loginStatus : dataStatus) == 302) {
                        exchange.getResponseHeaders().set("Location", "/redirect-target");
                    }
                    try {
                        exchange.sendResponseHeaders(
                                login ? loginStatus : dataStatus,
                                bytes.length == 0 ? -1 : bytes.length);
                        exchange.getResponseBody().write(bytes);
                    } finally {
                        exchange.close();
                    }
                });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
        clients.forEach(RestJeDestination::close);
    }

    private RestJeDestination client(Duration ttl, Duration timeout) {
        var client =
                new RestJeDestination(
                        new JeSettings(
                                URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                                "fake-user",
                                "fake-password",
                                "integrador-je-cli/test",
                                ttl,
                                timeout),
                        clock);
        clients.add(client);
        return client;
    }

    private List<AcademicRecord> rows() {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("cpfEstudante", "52998224725");
        values.put("nomeMae", null);
        values.put("sexo", 0);
        values.put("dataAtualizacaoCadastro", "2026-10-27T22:30:04.123456-03:00");
        return List.of(new AcademicRecord(Endpoint.STUDENTS, values));
    }

    @Test
    void authenticatesWithReceivedContractAndSendsBearerArrayOmittingNulls() {
        var client = client(Duration.ofHours(3), Duration.ofSeconds(2));
        client.authenticate();
        assertThat(client.send(Endpoint.STUDENTS, rows()).state()).isEqualTo(BatchState.ACCEPTED);
        assertThat(paths)
                .containsExactly("/api/recebimento/auth/login", "/api/v1/recebimento/estudantes");
        assertThat(bodies.getFirst())
                .contains("\"usuario\":\"fake-user\"", "\"senha\":\"fake-password\"");
        assertThat(bodies.getLast())
                .isEqualTo(
                        "[{\"cpfEstudante\":\"52998224725\",\"sexo\":0,\"dataAtualizacaoCadastro\":\"2026-10-28T01:30:04.123Z\"}]");
        assertThat(authorization.getLast()).startsWith("Bearer ").doesNotContain("fake-password");
    }

    @Test
    void reusesTokenThenRenewsAtConfiguredValidity() {
        var client = client(Duration.ofMinutes(2), Duration.ofSeconds(2));
        client.authenticate();
        client.authenticate();
        assertThat(paths).hasSize(1);
        clock.now = clock.now.plusSeconds(95);
        client.authenticate();
        assertThat(paths).hasSize(2);
    }

    @Test
    void jwtExpiryCanShortenButCannotExtendConfiguredValidity() {
        loginBody = "{\"accessToken\":\"" + token(clock.instant().plusSeconds(60)) + "\"}";
        var client = client(Duration.ofHours(3), Duration.ofSeconds(2));
        client.authenticate();
        clock.now = clock.now.plusSeconds(35);
        client.authenticate();
        assertThat(paths).hasSize(2);
    }

    @Test
    void rejectsBadCredentialsAndMalformedTokenWithoutLeakingResponses() {
        loginStatus = 401;
        loginBody = "fake-password";
        var client = client(Duration.ofHours(3), Duration.ofSeconds(2));
        assertThatThrownBy(client::authenticate)
                .isInstanceOf(OperationException.class)
                .hasMessageNotContaining("fake-password");
        loginStatus = 200;
        loginBody = "{\"wrong\":\"fake-password\"}";
        assertThatThrownBy(client::authenticate)
                .isInstanceOf(OperationException.class)
                .hasMessageNotContaining("fake-password");
    }

    @Test
    void validationRejectsWholeBatchAndSanitizesRemoteMessages() {
        dataStatus = 400;
        dataBody = "[{\"cpfEstudante\":\"52998224725 fake-password invalid\"}]";
        var client = client(Duration.ofHours(3), Duration.ofSeconds(2));
        client.authenticate();
        var result = client.send(Endpoint.STUDENTS, rows());
        assertThat(result.state()).isEqualTo(BatchState.REJECTED);
        assertThat(result.notices().toString())
                .contains("cpfEstudante")
                .doesNotContain("52998224725", "fake-password");
    }

    @Test
    void alignedErrorsNameOnlyTheOffendingRowsAndCompactListsNeverGuess() {
        dataStatus = 422;
        var client = client(Duration.ofHours(3), Duration.ofSeconds(2));
        client.authenticate();
        var items =
                java.util.stream.IntStream.rangeClosed(1, 4)
                        .mapToObj(
                                i ->
                                        new AcademicRecord(
                                                Endpoint.STUDENTS,
                                                rows().getFirst().values(),
                                                "ref-" + i))
                        .toList();
        dataBody = "[{},null,{\"sexo\":\"Código inválido\",\"racaCor\":\"Obrigatório\"},[]]";
        var result = client.send(Endpoint.STUDENTS, items);
        assertThat(result.state()).isEqualTo(BatchState.REJECTED);
        assertThat(result.errors())
                .hasSize(2)
                .allSatisfy(
                        error -> {
                            assertThat(error.position()).isEqualTo(3);
                            assertThat(error.reference()).isEqualTo("ref-3");
                        });
        assertThat(result.errorBody()).isEqualTo(dataBody);
        dataBody = "[{\"sexo\":\"Código inválido\"}]";
        result = client.send(Endpoint.STUDENTS, items);
        assertThat(result.state()).isEqualTo(BatchState.REJECTED);
        var error = result.errors().getFirst();
        assertThat(error.reference()).isNull();
        assertThat(error.location()).isEqualTo("posição não informada");
        assertThat(error.reason()).isEqualTo("Código inválido");
        for (String unknown :
                List.of(
                        "[{},null]",
                        "[{\"sexo\":\"\"}]",
                        "[{\"sexo\":\"erro\"}]{}",
                        "[{\"sexo\":\"erro\",\"sexo\":\"outro\"}]",
                        "[{\"sexo\":\"erro\"},{\"outro\":\"erro\"}]")) {
            dataBody = unknown;
            result = client.send(Endpoint.STUDENTS, items);
            assertThat(result.state()).isEqualTo(BatchState.UNCERTAIN);
            assertThat(result.errorBody()).isEqualTo(unknown);
        }
    }

    @Test
    void unrecognizedErrorIsKeptInFullWithoutEchoedSecrets() {
        var client = client(Duration.ofHours(3), Duration.ofSeconds(3));
        client.authenticate();
        String issued = token(clock.instant().plusSeconds(10800));
        dataStatus = 502;
        dataBody =
                "X".repeat(1_048_580)
                        + " <p>52998224725 fake-user fake-password "
                        + issued
                        + " Bearer other-secret</p> {\"refreshToken\":\"extra-value\","
                        + " \"x\":\"fake-\\u0070assword\"}";
        var result = client.send(Endpoint.STUDENTS, rows());
        assertThat(result.httpStatus()).isEqualTo(502);
        assertThat(result.state()).isEqualTo(BatchState.UNCERTAIN);
        assertThat(result.errorBody())
                .startsWith("X".repeat(1_048_580))
                .contains("52998224725", "[omitido]")
                .doesNotContain(
                        "fake-user",
                        "fake-password",
                        issued,
                        "other-secret",
                        "extra-value",
                        "assword");
        assertThat(result.toString()).doesNotContain("52998224725");
    }

    @Test
    void rateLimitRecordsDelayOrHttpDateWithoutEchoingUnknownHeaders() {
        var client = client(Duration.ofHours(3), Duration.ofSeconds(2));
        client.authenticate();
        dataStatus = 429;
        retryAfter = "60";
        var result = client.send(Endpoint.STUDENTS, rows());
        assertThat(result.state()).isEqualTo(BatchState.UNCERTAIN);
        assertThat(result.notices().getFirst().retryAfter())
                .isEqualTo(clock.instant().plusSeconds(60));
        retryAfter = "Sun, 06 Dec 2026 15:00:00 GMT";
        assertThat(client.send(Endpoint.STUDENTS, rows()).notices().getFirst().retryAfter())
                .isEqualTo(Instant.parse("2026-12-06T15:00:00Z"));
        retryAfter = "not-a-date";
        assertThat(client.send(Endpoint.STUDENTS, rows()).notices().toString())
                .doesNotContain(retryAfter);
        retryAfter = null;
        assertThat(client.send(Endpoint.STUDENTS, rows()).notices().getFirst().retryAfter())
                .isNull();
    }

    @Test
    void malformedRequestsAreNotAssumedToBeValidationRejections() {
        dataStatus = 400;
        dataBody = "{\"detail\":\"Failed to read request\"}";
        var client = client(Duration.ofHours(3), Duration.ofSeconds(2));
        client.authenticate();
        assertThat(client.send(Endpoint.STUDENTS, rows()).state()).isEqualTo(BatchState.UNCERTAIN);
    }

    @Test
    void unexpectedErrorBodiesRemainUncertainEvenWhenTheyMentionAField() {
        dataStatus = 400;
        var client = client(Duration.ofHours(3), Duration.ofSeconds(2));
        client.authenticate();
        for (String body :
                List.of(
                        "{\"cpfEstudante\":\"erro\"}",
                        "[\"cpfEstudante\"]",
                        "[{},\"cpfEstudante\"]",
                        "[{\"detail\":\"cpfEstudante\"}]",
                        "[{\"cpfEstudante\":")) {
            dataBody = body;
            assertThat(client.send(Endpoint.STUDENTS, rows()).state())
                    .isEqualTo(BatchState.UNCERTAIN);
        }
    }

    @Test
    void timeoutIsUncertainAndNeverRetried() {
        delay = 400;
        var client = client(Duration.ofHours(3), Duration.ofMillis(100));
        client.authenticate();
        assertThat(client.send(Endpoint.STUDENTS, rows()).state()).isEqualTo(BatchState.UNCERTAIN);
        assertThat(paths).hasSize(2);
    }

    @Test
    void serverFailureAndUnexpectedSuccessAreUncertain() {
        var client = client(Duration.ofHours(3), Duration.ofSeconds(2));
        client.authenticate();
        for (int status : List.of(500, 502, 202, 204, 429)) {
            dataStatus = status;
            assertThat(client.send(Endpoint.STUDENTS, rows()).state())
                    .isEqualTo(BatchState.UNCERTAIN);
        }
    }

    @Test
    void neverFollowsRedirectAndNeverAcceptsHtmlAsSuccess() {
        var client = client(Duration.ofHours(3), Duration.ofSeconds(2));
        client.authenticate();
        dataStatus = 302;
        assertThat(client.send(Endpoint.STUDENTS, rows()).state()).isEqualTo(BatchState.UNCERTAIN);
        assertThat(paths).doesNotContain("/redirect-target");
        dataStatus = 200;
        dataBody = "<html>login</html>";
        contentType = "text/html";
        assertThat(client.send(Endpoint.STUDENTS, rows()).state()).isEqualTo(BatchState.UNCERTAIN);
    }

    @Test
    void contradictoryOkRetainsEvidenceAndDoesNotAccept() {
        var client = client(Duration.ofHours(3), Duration.ofSeconds(2));
        client.authenticate();
        for (String body : List.of("<html>", "[{}]", "{", "{\"error\":\"Não aplicado\"}")) {
            dataBody = body;
            var result = client.send(Endpoint.STUDENTS, rows());
            assertThat(result.state()).isEqualTo(BatchState.UNCERTAIN);
            assertThat(result.errorBody()).isEqualTo(body);
        }
    }

    @Test
    void unauthorizedDataCallDoesNotReauthenticateOrRetry() {
        var client = client(Duration.ofHours(3), Duration.ofSeconds(2));
        client.authenticate();
        dataStatus = 401;
        assertThat(client.send(Endpoint.STUDENTS, rows()).state()).isEqualTo(BatchState.PENDING);
        assertThat(paths).hasSize(2);
    }

    private static String token(Instant expires) {
        return "eyJhbGciOiJIUzI1NiJ9."
                + Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(
                                ("{\"exp\":" + expires.getEpochSecond() + "}")
                                        .getBytes(StandardCharsets.UTF_8))
                + ".synthetic";
    }

    static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-10-29T12:00:00Z");

        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        public Clock withZone(ZoneId zone) {
            return this;
        }

        public Instant instant() {
            return now;
        }
    }

    @Test
    void malformedAuthenticationNeverLeaksBodyOrStartsDelivery() {
        var client = client(Duration.ofHours(3), Duration.ofSeconds(2));
        for (String response :
                List.of(
                        "not-json",
                        "{}",
                        "null",
                        "{\"accessToken\":42}",
                        "{\"accessToken\":\"\"}",
                        "{\"accessToken\":\"bad token\"}",
                        "{\"accessToken\":\"" + "x".repeat(16385) + "\"}")) {
            loginBody = response;
            assertThatThrownBy(client::authenticate).isInstanceOf(OperationException.class);
            assertThat(client.send(Endpoint.STUDENTS, rows()).state())
                    .isEqualTo(BatchState.PENDING);
        }
        loginBody = "{\"accessToken\":\"" + token(clock.instant().minusSeconds(1)) + "\"}";
        assertThatThrownBy(client::authenticate)
                .isInstanceOf(OperationException.class)
                .hasMessageContaining("expirado");
        assertThat(paths).allMatch(path -> path.endsWith("/auth/login"));
    }

    @Test
    void loginNeverFollowsRedirectsAndReportsOversizedOrEmptyResponses() {
        var client = client(Duration.ofHours(3), Duration.ofSeconds(2));
        loginStatus = 302;
        assertThatThrownBy(client::authenticate)
                .isInstanceOf(OperationException.class)
                .hasMessageContaining("HTTP 302");
        loginStatus = 200;
        for (String body : List.of("", "x".repeat(1_048_577))) {
            loginBody = body;
            assertThatThrownBy(client::authenticate)
                    .isInstanceOf(OperationException.class)
                    .hasMessageContaining("HTTP 200");
        }
        assertThat(paths).hasSize(3).containsOnly("/api/recebimento/auth/login");
    }

    @Test
    void missingOrInvalidJwtExpiryFallsBackToConfiguredValidity() {
        var client = client(Duration.ofSeconds(10), Duration.ofSeconds(2));
        for (String value :
                List.of(
                        "opaque",
                        "a.invalid?.c",
                        "a."
                                + Base64.getUrlEncoder()
                                        .withoutPadding()
                                        .encodeToString("{}".getBytes(StandardCharsets.UTF_8))
                                + ".c",
                        "a."
                                + Base64.getUrlEncoder()
                                        .withoutPadding()
                                        .encodeToString(
                                                "{\"exp\":\"later\"}"
                                                        .getBytes(StandardCharsets.UTF_8))
                                + ".c")) {
            loginBody = "{\"accessToken\":\"" + value + "\"}";
            client.authenticate();
            assertThat(client.send(Endpoint.STUDENTS, rows()).state())
                    .isEqualTo(BatchState.ACCEPTED);
            clock.now = clock.now.plusSeconds(11);
            assertThat(client.send(Endpoint.STUDENTS, rows()).state())
                    .isEqualTo(BatchState.PENDING);
        }
    }

    @Test
    void enforcesBatchLimitAndCapsUntrustedResponseSize() {
        var client = client(Duration.ofHours(3), Duration.ofSeconds(2));
        client.authenticate();
        assertThatThrownBy(() -> client.send(Endpoint.STUDENTS, List.of()))
                .isInstanceOf(OperationException.class);
        assertThatThrownBy(
                        () ->
                                client.send(
                                        Endpoint.STUDENTS,
                                        java.util.Collections.nCopies(101, rows().getFirst())))
                .isInstanceOf(OperationException.class);
        assertThatThrownBy(() -> client.send(Endpoint.ENROLLMENTS, rows()))
                .isInstanceOf(OperationException.class);
        assertThat(
                        client.send(
                                        Endpoint.STUDENTS,
                                        java.util.Collections.nCopies(100, rows().getFirst()))
                                .state())
                .isEqualTo(BatchState.ACCEPTED);
        dataBody = "x".repeat(1_048_577);
        assertThat(client.send(Endpoint.STUDENTS, rows()).state()).isEqualTo(BatchState.UNCERTAIN);
    }

    @Test
    void invalidTimeoutsAndTokenLifetimesAreRejectedLocally() {
        for (Duration invalid : new Duration[] {null, Duration.ZERO, Duration.ofSeconds(-1)}) {
            assertThatThrownBy(() -> client(invalid, Duration.ofSeconds(1)))
                    .isInstanceOf(OperationException.class);
            assertThatThrownBy(() -> client(Duration.ofHours(3), invalid))
                    .isInstanceOf(OperationException.class);
        }
        assertThatThrownBy(() -> client(Duration.ofHours(4), Duration.ofSeconds(1)))
                .isInstanceOf(OperationException.class);
        assertThat(
                        new JeSettings(
                                        URI.create("https://example.test"),
                                        "u",
                                        "secret",
                                        "integrador-je-cli/test",
                                        Duration.ofHours(3),
                                        Duration.ofSeconds(1))
                                .toString())
                .doesNotContain("secret");
    }
}
