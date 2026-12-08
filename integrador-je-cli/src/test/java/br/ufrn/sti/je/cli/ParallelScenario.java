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
        String runId = report.path("runId").asString();
        Path manifest = run.resolve("manifest.json");
        String original = Files.readString(manifest);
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
        var sink = new PrintStream(output, true, StandardCharsets.UTF_8);
        assertThat(
                        CliApplication.execute(
                                new String[] {"resume", "--run-id", runId},
                                sink,
                                sink,
                                env,
                                directory.resolve(".env")))
                .isEqualTo(stop ? 4 : 5);
        assertThat(
                        CliApplication.execute(
                                new String[] {"run", "--dry-run"},
                                sink,
                                sink,
                                env,
                                directory.resolve(".env")))
                .isZero();
        output.reset();
        if (stop) {
            assertThat(
                            CliApplication.execute(
                                    new String[] {"run"},
                                    sink,
                                    sink,
                                    env,
                                    directory.resolve(".env")))
                    .isEqualTo(4);
            assertThat(submitted.get()).isEqualTo(10);
        } else {
            verifyIncrementalSelection(directory, env, runId);
            studentsDone.set(0);
            assertThat(
                            CliApplication.execute(
                                    new String[] {"run", "--format", "json"},
                                    sink,
                                    System.err,
                                    env,
                                    directory.resolve(".env")))
                    .isZero();
            var newRun = JSON.readTree(output.toByteArray());
            assertThat(newRun.path("runId").asString()).isNotEqualTo(runId);
            assertThat(newRun.path("counts").path("ENROLLMENTS").path("accepted").asInt())
                    .isEqualTo(105);
        }
        assertThat(Files.readString(manifest)).isEqualTo(original);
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

    private static void verifyIncrementalSelection(
            Path dir, Map<String, String> env, String previous) throws Exception {
        var incremental = new HashMap<>(env);
        String students = Files.readString(Path.of(env.get("SOURCE_STUDENTS_QUERY")));
        String enrollments = Files.readString(Path.of(env.get("SOURCE_ENROLLMENTS_QUERY")));
        var studentSql = dir.resolve("incremental-students.sql");
        var enrollmentSql = dir.resolve("incremental-enrollments.sql");
        Files.writeString(
                studentSql,
                students.replace(
                                "SELECT cpf AS",
                                "SELECT CONCAT('ref-', ROW_NUMBER() OVER (ORDER BY cpf)) AS"
                                        + " __source_reference, cpf AS")
                        .replace(
                                "FROM students",
                                "FROM students WHERE cpf IS NOT NULL OR cpf IN"
                                        + " (:pending_student_ids)"));
        Files.writeString(
                enrollmentSql,
                enrollments.replace(
                        "SELECT student_cpf",
                        "SELECT enrollment_id AS __source_reference, student_cpf"));
        incremental.put("SOURCE_STUDENTS_QUERY", studentSql.toString());
        incremental.put("SOURCE_ENROLLMENTS_QUERY", enrollmentSql.toString());
        var output = new ByteArrayOutputStream();
        int code =
                CliApplication.execute(
                        new String[] {"run", "--dry-run", "--format", "json"},
                        new PrintStream(output, true, StandardCharsets.UTF_8),
                        System.err,
                        incremental,
                        dir.resolve(".env"));
        assertThat(code).as(output.toString(StandardCharsets.UTF_8)).isZero();
        var report = JSON.readTree(output.toByteArray());
        assertThat(report.path("outcome").asString()).isEqualTo("simulação com registros retidos");
        Path csv =
                Path.of(
                        env.get("JE_STATE_DIR"),
                        "runs",
                        report.path("runId").asString(),
                        "pending.csv");
        assertThat(Files.readAllLines(csv)).hasSize(11);
        assertThat(Files.readString(csv)).contains("sem_confirmacao_anterior", previous);
        assertThat(
                        report.path("batches")
                                .valueStream()
                                .filter(b -> "ENROLLMENTS".equals(b.path("endpoint").asString()))
                                .mapToInt(b -> b.path("count").asInt())
                                .sum())
                .isEqualTo(95);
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
