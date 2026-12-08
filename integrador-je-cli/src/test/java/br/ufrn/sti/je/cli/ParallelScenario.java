package br.ufrn.sti.je.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reproduz respostas fora de ordem nas duas fases do envio HTTPS local. */
final class ParallelScenario {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String PATH = "/api/v1/recebimento/";
    private static final String ISSUE = "{\"identificadorCurso\":\"Curso não cadastrado\"}";
    private final CountDownLatch students = new CountDownLatch(10);
    private final CountDownLatch enrollments = new CountDownLatch(10);
    private final AtomicInteger active = new AtomicInteger();
    private final AtomicInteger peak = new AtomicInteger();
    private final AtomicInteger studentsDone = new AtomicInteger();
    private final AtomicInteger submitted = new AtomicInteger();
    private final AtomicInteger links = new AtomicInteger();
    private final boolean stop;

    private ParallelScenario(boolean stop) {
        this.stop = stop;
    }

    static void verify(Path dir, LocalJeServer je, Map<String, String> env) throws Exception {
        for (boolean pause : new boolean[] {false, true}) {
            var scenario = new ParallelScenario(pause);
            var context = je.server().createContext(PATH, scenario::respond);
            try {
                scenario.run(dir, env);
            } finally {
                je.server().removeContext(context);
            }
        }
    }

    private void run(Path directory, Map<String, String> environment) throws Exception {
        var env = new HashMap<>(environment);
        Path state = directory.resolve(stop ? "pause" : "parallel");
        env.put("JE_STATE_DIR", state.toString());
        env.put("JE_BATCH_SIZE", "10");
        var output = new ByteArrayOutputStream();
        int result =
                CliApplication.execute(
                        new String[] {
                            "run",
                            "--parallelism",
                            "10",
                            "--batch-interval",
                            "1ms",
                            "--format",
                            "json"
                        },
                        new PrintStream(output, true, StandardCharsets.UTF_8),
                        System.err,
                        env,
                        directory.resolve(".env"));
        assertThat(result).isEqualTo(5);
        assertThat(peak.get()).isEqualTo(10);
        var report = JSON.readTree(output.toByteArray());
        Path run = state.resolve("runs").resolve(report.path("runId").asString());
        assertThat(report.toString()).doesNotContain("retorno restrito", "opaque-value");
        if (stop) {
            assertThat(submitted.get()).isEqualTo(10);
            assertThat(links.get()).isZero();
            assertThat(report.path("counts").path("STUDENTS").path("accepted").asInt())
                    .isEqualTo(90);
            assertThat(report.toString()).contains("JE_RATE_LIMIT", "retryAfter");
        } else {
            assertThat(submitted.get()).isEqualTo(11);
            assertThat(links.get()).isEqualTo(11);
            var counts = report.path("counts").path("ENROLLMENTS");
            assertThat(counts.path("accepted").asInt()).isEqualTo(75);
            assertThat(counts.path("rejectedJe").asInt()).isEqualTo(20);
            assertThat(counts.path("uncertain").asInt()).isEqualTo(10);
            assertThat(Files.readString(run.resolve("report.md")))
                    .contains("posição 2", "posição não informada", "Curso não cadastrado");
            var pending = Files.readAllLines(run.resolve("pending.csv"));
            assertThat(pending).hasSize(31);
            assertThat(pending.stream().filter(s -> s.contains("posição 2"))).hasSize(1);
        }
        assertThat(Files.readAllLines(run.resolve("results.csv"))).hasSize(211);
        try (var files = Files.list(run.resolve("errors"))) {
            var evidence = files.toList();
            assertThat(evidence).hasSize(stop ? 1 : 3);
            for (Path file : evidence) {
                assertThat(Files.getPosixFilePermissions(file))
                        .isEqualTo(PosixFilePermissions.fromString("rw-------"));
                JsonNode item = JSON.readTree(Files.readAllBytes(file));
                assertThat(item.path("runId")).isEqualTo(report.path("runId"));
                assertThat(item.path("httpStatus").asInt()).isEqualTo(stop ? 429 : 400);
                assertThat(item.path("body").asString())
                        .doesNotContain("opaque-value", "fixture", ".synthetic")
                        .containsAnyOf("Curso não cadastrado", "retorno restrito");
            }
        }
    }

    private void respond(HttpExchange request) throws IOException {
        boolean student = request.getRequestURI().getPath().endsWith("estudantes");
        request.getRequestBody().readAllBytes();
        int number = (student ? submitted : links).incrementAndGet();
        peak.accumulateAndGet(active.incrementAndGet(), Math::max);
        var latch = student ? students : enrollments;
        latch.countDown();
        try {
            if (!latch.await(12, TimeUnit.SECONDS) || (!student && studentsDone.get() != 11)) {
                throw new IOException("Fases sobrepostas ou limite de paralelismo incorreto.");
            }
            if (stop && number != 1) {
                Thread.sleep(500);
            } else if (!stop && number == 1) {
                Thread.sleep(100);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException(interrupted);
        }
        if (student) {
            studentsDone.incrementAndGet();
        }
        active.decrementAndGet();
        boolean limited = stop && number == 1;
        int status = limited ? 429 : !student && number <= 3 ? 400 : 200;
        String body = "{}";
        if (status != 200) {
            body =
                    switch (limited ? 3 : number) {
                        case 1 -> "[{}," + ISSUE + ",{}".repeat(8) + "]";
                        case 2 -> "[" + ISSUE + "]";
                        default ->
                                "retorno restrito fixture "
                                        + request.getRequestHeaders().getFirst("Authorization")
                                        + " token=opaque-value";
                    };
        }
        if (limited) {
            request.getResponseHeaders().set("Retry-After", "30");
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        request.sendResponseHeaders(status, bytes.length);
        request.getResponseBody().write(bytes);
        request.close();
    }
}
