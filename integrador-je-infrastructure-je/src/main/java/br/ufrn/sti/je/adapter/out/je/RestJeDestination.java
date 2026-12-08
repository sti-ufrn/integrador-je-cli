package br.ufrn.sti.je.adapter.out.je;

import br.ufrn.sti.je.application.model.BatchState;
import br.ufrn.sti.je.application.model.DeliveryResult;
import br.ufrn.sti.je.application.model.ExecutionProgress;
import br.ufrn.sti.je.application.model.Notice;
import br.ufrn.sti.je.application.model.OperationException;
import br.ufrn.sti.je.application.port.out.JeDestination;
import br.ufrn.sti.je.domain.model.AcademicRecord;
import br.ufrn.sti.je.domain.model.Endpoint;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Adaptador HTTP síncrono para autenticação e recebimento de dados pelo JE.
 *
 * <p>O token é mantido em memória e renovado quando necessário. Respostas inconclusivas são
 * classificadas como incertas, sem repetição automática de POST.
 */
public final class RestJeDestination implements JeDestination, AutoCloseable {
    private static final DateTimeFormatter UTC_MILLIS =
            new DateTimeFormatterBuilder().appendInstant(3).toFormatter();
    private static final int RESPONSE_LIMIT = 1_048_576;
    private final JeSettings settings;
    private final Clock clock;
    private final ExecutionProgress progress;
    private final RestClient http;
    private final HttpClient client;
    private final JsonMapper mapper = JsonMapper.builder().build();
    private String token;
    private Instant expires = Instant.MIN;

    /**
     * Cria o cliente HTTP com a configuração e o relógio informados.
     *
     * @param settings configuração do destino
     * @param clock relógio usado para controlar a validade do token
     */
    public RestJeDestination(JeSettings settings, Clock clock) {
        this(settings, clock, ExecutionProgress.NONE);
    }

    /**
     * Cria o cliente HTTP com a configuração e o relógio informados.
     *
     * @param settings configuração do destino
     * @param clock relógio usado para controlar a validade do token
     * @param progress observador de autenticação sem acesso ao conteúdo da resposta
     */
    public RestJeDestination(JeSettings settings, Clock clock, ExecutionProgress progress) {
        this.settings = settings;
        this.clock = clock;
        this.progress = progress;
        this.client =
                HttpClient.newBuilder()
                        .connectTimeout(settings.timeout())
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build();
        var factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(settings.timeout());
        this.http =
                RestClient.builder()
                        .baseUrl(settings.baseUrl().toString())
                        .defaultHeader("User-Agent", settings.userAgent())
                        .requestFactory(factory)
                        .build();
    }

    @Override
    public synchronized void close() {
        token = null;
        client.close();
    }

    @Override
    public synchronized void authenticate() {
        long margin = Math.min(30, Math.max(1, settings.tokenValidity().toSeconds() / 4));
        if (token != null && clock.instant().isBefore(expires.minusSeconds(margin))) {
            return;
        }
        token = null;
        progress.authenticating();
        long started = System.nanoTime();
        int status = 0;
        boolean accepted = false;
        try {
            HttpReply reply =
                    post(
                            "/api/recebimento/auth/login",
                            Map.of("usuario", settings.username(), "senha", settings.password()),
                            null);
            status = reply.status();
            String received = readToken(reply);
            expires = tokenExpiry(received);
            token = received;
            accepted = true;
        } catch (RestClientException exception) {
            throw auth("AUTH_UNAVAILABLE", "Não foi possível concluir a autenticação no JE.");
        } catch (JacksonException exception) {
            throw auth("AUTH_RESPONSE", "Resposta de autenticação inválida (HTTP 200).");
        } finally {
            progress.authenticated(
                    status,
                    accepted,
                    java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(
                            System.nanoTime() - started));
        }
    }

    private String readToken(HttpReply reply) {
        if (reply.status() != 200) {
            throw auth(
                    "AUTH_REJECTED", "O JE recusou a autenticação (HTTP " + reply.status() + ").");
        }
        var body = mapper.readTree(reply.body());
        var value = body.get("accessToken");
        if (value == null || !value.isString() || value.asString().isBlank()) {
            throw auth("AUTH_RESPONSE", "Resposta de autenticação sem token válido (HTTP 200).");
        }
        String received = value.asString();
        validateToken(received);
        return received;
    }

    private static void validateToken(String received) {
        if (received.length() > 16384 || received.chars().anyMatch(Character::isWhitespace)) {
            throw auth("AUTH_RESPONSE", "Token retornado possui formato inválido (HTTP 200).");
        }
    }

    private Instant tokenExpiry(String received) {
        Instant expiry = clock.instant().plus(settings.tokenValidity());
        Instant jwtExpiry = jwtExpiry(received);
        if (jwtExpiry != null && jwtExpiry.isBefore(expiry)) {
            expiry = jwtExpiry;
        }
        if (!expiry.isAfter(clock.instant())) {
            throw auth("AUTH_EXPIRED", "O token recebido já está expirado (HTTP 200).");
        }
        return expiry;
    }

    @Override
    public DeliveryResult send(Endpoint endpoint, List<AcademicRecord> records) {
        String bearer = currentToken();
        if (bearer == null) {
            return result(
                    BatchState.PENDING,
                    0,
                    "AUTH_REQUIRED",
                    "Autenticação ausente ou expirada; lote não enviado.",
                    "Autenticar novamente na retomada.");
        }
        if (records.isEmpty()
                || records.size() > 100
                || records.stream().anyMatch(row -> row.endpoint() != endpoint)) {
            throw new OperationException("BATCH_CONTENT", "Lote de envio inválido.", 2);
        }
        List<Map<String, Object>> body = records.stream().map(RestJeDestination::payload).toList();
        try {
            HttpReply reply = post("/api/v1/recebimento/" + endpoint.path(), body, bearer);
            var privacy = new ResponsePrivacy(settings, bearer);
            DeliveryResult result = interpret(records, reply, privacy);
            if (result.state() == BatchState.ACCEPTED) {
                return result;
            }
            return new DeliveryResult(
                    result.state(),
                    reply.status(),
                    result.notices(),
                    result.errors(),
                    privacy.body(
                            new String(reply.body(), java.nio.charset.StandardCharsets.UTF_8)));
        } catch (RestClientException exception) {
            return uncertain(0);
        }
    }

    private synchronized String currentToken() {
        return expires.isAfter(clock.instant()) ? token : null;
    }

    private DeliveryResult rateLimited(HttpReply reply) {
        Instant after = retryAfter(reply.retryAfter());
        String action = after == null ? "Aguarde antes de retomar." : "Aguarde até " + after + ".";
        return new DeliveryResult(
                BatchState.UNCERTAIN,
                429,
                List.of(
                        new Notice(
                                "lote",
                                "JE_RATE_LIMIT",
                                "Limite de requisições atingido (HTTP 429). Lote sem confirmação.",
                                action,
                                List.of(),
                                after)));
    }

    private Instant retryAfter(String value) {
        if (value == null) {
            return null;
        }
        try {
            String delay = value.strip();
            if (delay.matches("[0-9]+")) {
                return clock.instant().plusSeconds(Long.parseLong(delay));
            }
            return java.time.ZonedDateTime.parse(
                            delay, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant();
        } catch (NumberFormatException
                | java.time.DateTimeException
                | ArithmeticException exception) {
            return null;
        }
    }

    private DeliveryResult interpret(
            List<AcademicRecord> records, HttpReply reply, ResponsePrivacy privacy) {
        return switch (reply.status()) {
            case 200 -> success(reply);
            case 429 -> rateLimited(reply);
            case 401, 403 ->
                    result(
                            BatchState.PENDING,
                            reply.status(),
                            "AUTH_DENIED",
                            "O JE negou acesso ao endpoint.",
                            "Verificar as permissões da credencial no JE.");
            case 400, 422 -> validation(records, reply, privacy);
            default -> uncertain(reply.status());
        };
    }

    private DeliveryResult success(HttpReply reply) {
        if (reply.body().length > RESPONSE_LIMIT
                || reply.contentType().toLowerCase(java.util.Locale.ROOT).contains("html")) {
            return uncertain(200);
        }
        String text = new String(reply.body(), java.nio.charset.StandardCharsets.UTF_8).strip();
        if (contradictory(text)) {
            return uncertain(200);
        }
        return new DeliveryResult(BatchState.ACCEPTED, 200, List.of());
    }

    private boolean contradictory(String text) {
        if (text.startsWith("<")) {
            return true;
        }
        if (!text.startsWith("{") && !text.startsWith("[")) {
            return false;
        }
        try {
            var node = mapper.readTree(text);
            if (node.isArray()) {
                return !node.isEmpty();
            }
            return List.of("error", "errors", "erro", "erros").stream().anyMatch(node::hasNonNull);
        } catch (JacksonException invalid) {
            return true;
        }
    }

    private DeliveryResult validation(
            List<AcademicRecord> records, HttpReply reply, ResponsePrivacy privacy) {
        var errors = ValidationResponse.read(reply.body(), records, privacy);
        if (errors.isEmpty()) {
            return uncertain(reply.status());
        }
        var fields =
                errors.stream()
                        .map(br.ufrn.sti.je.application.model.FieldError::field)
                        .distinct()
                        .toList();
        return new DeliveryResult(
                BatchState.REJECTED,
                reply.status(),
                List.of(
                        new Notice(
                                "lote",
                                "JE_VALIDATION",
                                "O JE rejeitou o lote integralmente (HTTP "
                                        + reply.status()
                                        + "). Campos mencionados: "
                                        + fields
                                        + ".",
                                "Conferir as ocorrências e incluir todos os registros do lote na"
                                        + " nova seleção.",
                                fields)),
                errors,
                null);
    }

    private HttpReply post(String path, Object body, String bearer) {
        var request = http.post().uri(path).contentType(MediaType.APPLICATION_JSON);
        if (bearer != null) {
            request.header("Authorization", "Bearer " + bearer);
        } else {
            request.accept(MediaType.APPLICATION_JSON);
        }
        return request.body(mapper.writeValueAsBytes(body))
                .exchange(
                        (sent, response) -> {
                            int status = response.getStatusCode().value();
                            if (bearer == null && status != 200) {
                                return new HttpReply(status, "", new byte[0], null);
                            }
                            byte[] bytes =
                                    bearer == null
                                            ? response.getBody().readNBytes(RESPONSE_LIMIT + 1)
                                            : response.getBody().readAllBytes();
                            if (bearer == null && bytes.length > RESPONSE_LIMIT) {
                                throw auth(
                                        "AUTH_RESPONSE",
                                        "Resposta de autenticação excede o limite local (HTTP"
                                                + " 200).");
                            }
                            String type = response.getHeaders().getFirst("Content-Type");
                            return new HttpReply(
                                    status,
                                    type == null ? "" : type,
                                    bytes,
                                    response.getHeaders().getFirst("Retry-After"));
                        });
    }

    private Instant jwtExpiry(String received) {
        String[] parts = received.split("\\.");
        if (parts.length != 3) {
            return null;
        }
        try {
            var payload = mapper.readTree(Base64.getUrlDecoder().decode(parts[1]));
            var exp = payload.get("exp");
            return exp != null && exp.isIntegralNumber()
                    ? Instant.ofEpochSecond(exp.asLong())
                    : null;
        } catch (IllegalArgumentException
                | JacksonException
                | java.time.DateTimeException exception) {
            return null;
        }
    }

    private static Map<String, Object> payload(AcademicRecord row) {
        Map<String, Object> fields = new LinkedHashMap<>();
        row.values()
                .forEach(
                        (key, value) -> {
                            if (value != null) {
                                fields.put(
                                        key,
                                        "dataAtualizacaoCadastro".equals(key)
                                                ? UTC_MILLIS.format(
                                                        OffsetDateTime.parse((String) value)
                                                                .toInstant())
                                                : value);
                            }
                        });
        return fields;
    }

    private static DeliveryResult uncertain(int status) {
        return result(
                BatchState.UNCERTAIN,
                status,
                "JE_UNCERTAIN",
                "Não há confirmação conclusiva do envio (HTTP "
                        + status
                        + ", posição não informada).",
                "Conferir o resultado com o JE antes de retomar esta execução.");
    }

    private static DeliveryResult result(
            BatchState state, int status, String code, String message, String action) {
        return new DeliveryResult(
                state, status, List.of(new Notice("lote", code, message, action)));
    }

    private static OperationException auth(String code, String message) {
        return new OperationException(code, message, 4);
    }

    private record HttpReply(int status, String contentType, byte[] body, String retryAfter) {
        @Override
        public String toString() {
            return "HttpReply[HTTP " + status + ", conteúdo omitido]";
        }
    }
}
