package br.ufrn.sti.je.cli.config;

import br.ufrn.sti.je.application.model.OperationException;
import java.io.PrintStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.sql.SQLException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.net.ssl.SSLException;

/** Diagnósticos independentes com prazo comum e mensagens sem credenciais. */
final class ConnectionCheck {
    private static final String NOT_TESTED = "NÃO TESTADA";
    private static final String MARKER = "%-" + NOT_TESTED.length() + "s";
    private static final String LOGIN = "Autenticação JE";
    private final int seconds;
    private final Map<String, Callable<Result>> checks = new LinkedHashMap<>();
    private String sourceLabel;

    record Result(String status, String detail, int exit) {
        static final Result TIMEOUT = new Result("TIMEOUT", "tempo limite excedido.", 4);

        static Result ok(String detail) {
            return new Result("OK", detail + ".", 0);
        }

        static Result failed(String detail) {
            return new Result("FALHA", detail + ".", 4);
        }

        String marker(StatusColors colors) {
            String label =
                    switch (status) {
                        case NOT_TESTED, "OK" -> status;
                        default -> exit != 0 ? "FALHA" : "AVISO";
                    };
            return colors.indicator(MARKER.formatted(label), label) + " ";
        }
    }

    ConnectionCheck(int seconds) {
        this.seconds = seconds;
    }

    void source(String url, Callable<String> probe) {
        sourceLabel = label("Origem", url);
        add(sourceLabel, probe);
    }

    void add(String name, Callable<String> probe) {
        checks.put(name, () -> Result.ok(probe.call()));
    }

    void destination(String url) {
        checks.put(label("Swagger JE", url), () -> https(ComponentFactory.target(url)));
    }

    private static String label(String name, String url) {
        try {
            URI uri = addressUri(url);
            if (uri.getHost() != null) {
                return name
                        + " ("
                        + uri.getHost()
                        + (uri.getPort() < 0 ? "" : ":" + uri.getPort())
                        + ")";
            }
        } catch (IllegalArgumentException ignored) {
            return name;
        }
        return name;
    }

    private static URI addressUri(String url) {
        return URI.create(Objects.toString(url, "").replaceFirst("^jdbc:", "").split("[?#]", 2)[0]);
    }

    private Result https(URI target) throws java.io.IOException, InterruptedException {
        Duration timeout = Duration.ofSeconds(seconds);
        var request =
                HttpRequest.newBuilder(target.resolve("/api/recebimento/swagger-ui/index.html"))
                        .header("User-Agent", BuildInfo.USER_AGENT)
                        .timeout(timeout)
                        .GET()
                        .build();
        try (var client = HttpClient.newBuilder().connectTimeout(timeout).build()) {
            int status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            String code = "HTTP " + status;
            String response = "HTTPS respondeu " + code;
            if (status == 401 || status == 403) {
                return new Result(code, response + " (acesso ao Swagger negado)", 4);
            }
            if (status >= 400 && status != 404 && status != 405) {
                return new Result(code, response + " (falha no destino)", 4);
            }
            return status == 200
                    ? Result.ok(response)
                    : new Result(code, response + " (Swagger não confirmado).", 0);
        }
    }

    int report(PrintStream err) {
        return report(results(), err, null);
    }

    int diagnose(PrintStream err, ConnectionCheck queries, Callable<String> login) {
        var connections = results();
        var colors =
                StatusColors.forTerminal(
                        System.getenv(),
                        err == System.err && Boolean.getBoolean("integrador.stderr.tty"));
        int exit = report(connections, err, colors);
        var authentication = new ConnectionCheck(30);
        authentication.add(LOGIN, login);
        Result result = authentication.results().get(LOGIN);
        if (result.exit() == 2) {
            result = new Result(NOT_TESTED, result.detail(), 2);
        }
        exit = Math.max(exit, report(Map.of(LOGIN, result), err, colors));
        if (connections.get(sourceLabel).exit() != 0) {
            for (String name : queries.checks.keySet()) {
                err.println(
                        colors.indicator(NOT_TESTED, NOT_TESTED)
                                + " "
                                + name
                                + ": conexão com a origem não confirmada.");
            }
            return exit;
        }
        return Math.max(exit, report(queries.results(), err, colors));
    }

    private static int report(Map<String, Result> results, PrintStream err, StatusColors colors) {
        int exit = 0;
        for (var entry : results.entrySet()) {
            var result = entry.getValue();
            String prefix = colors == null ? "" : result.marker(colors);
            err.println(prefix + entry.getKey() + ": " + result.detail());
            exit = Math.max(exit, result.exit());
        }
        return exit;
    }

    private Map<String, Result> results() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        var tasks = new LinkedHashMap<String, FutureTask<Result>>();
        checks.forEach(
                (name, check) -> {
                    var task = new FutureTask<>(check);
                    tasks.put(name, task);
                    Thread.startVirtualThread(task);
                });
        try {
            var results = new LinkedHashMap<String, Result>();
            tasks.forEach((name, task) -> results.put(name, await(task, deadline)));
            return results;
        } finally {
            tasks.values().forEach(task -> task.cancel(true));
        }
    }

    private static Result await(FutureTask<Result> result, long deadline) {
        try {
            return result.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return Result.failed("Diagnóstico de conexão interrompido");
        } catch (TimeoutException timeout) {
            return Result.TIMEOUT;
        } catch (ExecutionException error) {
            if (error.getCause() instanceof OperationException failure) {
                return new Result("FALHA", failure.getMessage(), failure.exitCode());
            }
            return reason(error.getCause());
        }
    }

    static Result reason(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof UnknownHostException
                    || cause instanceof UnresolvedAddressException) {
                return Result.failed("falha de DNS");
            }
            if (cause instanceof SSLException) {
                return Result.failed("falha de TLS ou certificado");
            }
            if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException) {
                return Result.TIMEOUT;
            }
            if (cause instanceof SQLException sql
                    && String.valueOf(sql.getSQLState()).startsWith("28")) {
                return Result.failed("autenticação recusada pelo banco");
            }
        }
        return Result.failed("conexão indisponível");
    }
}
