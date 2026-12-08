package br.ufrn.sti.je.adapter.out.state;

import br.ufrn.sti.je.application.model.BatchDescriptor;
import br.ufrn.sti.je.application.model.BatchState;
import br.ufrn.sti.je.application.model.ContentHash;
import br.ufrn.sti.je.application.model.OperationException;
import br.ufrn.sti.je.application.model.RunManifest;
import br.ufrn.sti.je.application.port.out.ExecutionStore;
import br.ufrn.sti.je.application.query.ExecutionReport;
import br.ufrn.sti.je.application.query.ReportRenderer;
import br.ufrn.sti.je.domain.model.AcademicRecord;
import br.ufrn.sti.je.domain.model.Endpoint;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/**
 * Armazena manifestos, lotes e relatórios em arquivos locais privados.
 *
 * <p>Exige sistema de arquivos com permissões POSIX, locks, movimentação atômica e sincronização
 * durável. A integridade dos lotes é conferida antes de sua recuperação para envio.
 */
public final class FileExecutionStore implements ExecutionStore {
    private final Path root;
    private final AtomicFiles files;
    private final JsonMapper mapper = JsonMapper.builder().build();

    /**
     * Cria o armazenamento no diretório informado.
     *
     * @param root diretório de estado de uma instituição e ambiente
     */
    public FileExecutionStore(Path root) {
        this(root, new AtomicFiles());
    }

    FileExecutionStore(Path root, AtomicFiles files) {
        this.files = files;
        this.root = root.toAbsolutePath().normalize();
        try {
            files.root(this.root);
            files.directory(this.root.resolve("runs"));
            files.sync(this.root);
        } catch (IOException exception) {
            throw AtomicFiles.failure();
        }
    }

    @Override
    // A posse do canal/lock é transferida ao Lease; o chamador fecha por try-with-resources.
    // Responsável: manutenção do integrador. Contrato verificado em FileExecutionStoreTest.
    @SuppressWarnings("PMD.CloseResource")
    public Lease lock() {
        Path lockPath = root.resolve(".lock");
        FileChannel channel = null;
        try {
            if (Files.isSymbolicLink(lockPath)) {
                throw new IOException("Lock simbólico.");
            }
            channel =
                    FileChannel.open(
                            lockPath,
                            java.util.Set.of(
                                    StandardOpenOption.CREATE,
                                    StandardOpenOption.WRITE,
                                    LinkOption.NOFOLLOW_LINKS),
                            PosixFilePermissions.asFileAttribute(
                                    PosixFilePermissions.fromString("rw-------")));
            FileLock lock = channel.tryLock();
            if (lock == null) {
                channel.close();
                throw busy();
            }
            FileChannel acquired = channel;
            return () -> {
                try {
                    lock.release();
                    acquired.close();
                } catch (IOException exception) {
                    throw AtomicFiles.failure();
                }
            };
        } catch (OverlappingFileLockException exception) {
            closeChannel(channel);
            throw busy();
        } catch (IOException exception) {
            closeChannel(channel);
            throw AtomicFiles.failure();
        }
    }

    private static void closeChannel(FileChannel channel) {
        if (channel != null) {
            try {
                channel.close();
            } catch (IOException exception) {
                throw AtomicFiles.failure();
            }
        }
    }

    private static OperationException busy() {
        return new OperationException(
                "STATE_LOCKED", "Outra execução usa este diretório de estado.", 4);
    }

    @Override
    public List<RunManifest> list() {
        try (var stream = Files.list(root.resolve("runs"))) {
            List<RunManifest> runs = new ArrayList<>();
            for (Path path : stream.sorted().toList()) {
                runs.add(load(java.util.Objects.requireNonNull(path.getFileName()).toString()));
            }
            return List.copyOf(runs);
        } catch (IOException exception) {
            throw AtomicFiles.failure();
        }
    }

    @Override
    public RunManifest load(String runId) {
        try {
            RunManifest run =
                    mapper.readValue(
                            files.read(runPath(runId).resolve("manifest.json")), RunManifest.class);
            validateManifest(runId, run);
            return run;
        } catch (IOException | IllegalArgumentException exception) {
            throw AtomicFiles.failure();
        } catch (tools.jackson.core.JacksonException exception) {
            throw AtomicFiles.failure();
        }
    }

    @Override
    public void save(RunManifest manifest) {
        try {
            Path directory = runPath(manifest.id());
            if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
                files.directory(directory);
                writeState(directory, manifest);
            } else {
                Path staging = root.resolve(".staging");
                files.directory(staging);
                files.sync(root);
                Path prepared =
                        Files.createTempDirectory(
                                staging,
                                manifest.id() + "-",
                                PosixFilePermissions.asFileAttribute(
                                        PosixFilePermissions.fromString("rwx------")));
                writeState(prepared, manifest);
                Files.move(prepared, directory, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                files.sync(java.util.Objects.requireNonNull(directory.getParent()));
                files.sync(staging);
            }
        } catch (IOException | tools.jackson.core.JacksonException exception) {
            throw AtomicFiles.failure();
        }
    }

    private void writeState(Path directory, RunManifest manifest) throws IOException {
        files.write(directory.resolve("manifest.json"), mapper.writeValueAsBytes(manifest), true);
        if (manifest.phase() == br.ufrn.sti.je.application.model.RunPhase.RUNNING) {
            return;
        }
        writeReports(directory, manifest);
        switch (manifest.phase()) {
            case RUNNING, PREPARING -> {
                /* O CSV é gravado antes do primeiro envio, ao parar e por report. */
            }
            default -> writePending(directory, manifest);
        }
    }

    /**
     * Atualiza os relatórios derivados de um manifesto.
     *
     * @param manifest execução cujos relatórios derivados devem ser gerados novamente
     */
    public void refreshReports(RunManifest manifest) {
        try {
            writeReports(runPath(manifest.id()), manifest);
            writePending(runPath(manifest.id()), manifest);
        } catch (IOException | tools.jackson.core.JacksonException exception) {
            throw AtomicFiles.failure();
        }
    }

    private void writePending(Path directory, RunManifest manifest) throws IOException {
        files.write(
                directory.resolve("pending.csv"),
                PendingCsv.render(manifest, this).getBytes(StandardCharsets.UTF_8),
                true);
        files.write(
                directory.resolve("results.csv"),
                BatchCsv.render(manifest, this).getBytes(StandardCharsets.UTF_8),
                true);
        GroupReports.publish(root, directory, manifest.id(), files);
    }

    private void writeReports(Path directory, RunManifest manifest) throws IOException {
        var renderer = new ReportRenderer(manifest);
        files.write(
                directory.resolve("report.md"),
                renderer.markdown().getBytes(StandardCharsets.UTF_8),
                true);
        files.write(
                directory.resolve("report.json"),
                mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(renderer.report()),
                true);
    }

    @Override
    public BatchDescriptor prepare(
            String runId, Endpoint endpoint, int index, List<AcademicRecord> records) {
        if (index < 1
                || records.isEmpty()
                || records.size() > 100
                || records.stream().anyMatch(row -> row.endpoint() != endpoint)) {
            throw new OperationException(
                    "BATCH_CONTENT", "Lote vazio, excessivo ou com endpoint incompatível.", 2);
        }
        try {
            Path directory = runPath(runId).resolve("batches");
            files.directory(directory);
            files.sync(java.util.Objects.requireNonNull(directory.getParent()));
            String batchId = endpoint.path() + "-" + index;
            byte[] bytes = mapper.writeValueAsBytes(records);
            files.write(directory.resolve(batchId + ".json"), bytes, false);
            return new BatchDescriptor(
                    batchId,
                    endpoint,
                    records.size(),
                    ContentHash.sha256(bytes),
                    BatchState.PENDING,
                    0);
        } catch (IOException | tools.jackson.core.JacksonException exception) {
            throw AtomicFiles.failure();
        }
    }

    @Override
    public boolean batchExists(String runId, Endpoint endpoint, int index) {
        return Files.exists(
                runPath(runId).resolve("batches").resolve(endpoint.path() + "-" + index + ".json"),
                LinkOption.NOFOLLOW_LINKS);
    }

    @Override
    public List<AcademicRecord> payload(String runId, BatchDescriptor batch) {
        if (!validBatchId(batch)) {
            throw AtomicFiles.failure();
        }
        try {
            Path directory = runPath(runId).resolve("batches");
            if (Files.isSymbolicLink(directory)) {
                throw AtomicFiles.failure();
            }
            return readPayload(directory, batch);
        } catch (IOException | tools.jackson.core.JacksonException exception) {
            throw AtomicFiles.failure();
        }
    }

    @Override
    public void discardPayload(String runId, BatchDescriptor batch) {
        if (batch.state() != BatchState.ACCEPTED || !validBatchId(batch)) {
            throw AtomicFiles.failure();
        }
        try {
            Path directory = runPath(runId).resolve("batches");
            if (Files.isSymbolicLink(directory)) {
                throw AtomicFiles.failure();
            }
            Files.deleteIfExists(directory.resolve(batch.id() + ".json"));
            files.sync(directory);
        } catch (IOException exception) {
            throw AtomicFiles.failure();
        }
    }

    @Override
    public String errorResponse(String runId, BatchDescriptor batch, int status, String body) {
        if (!validBatchId(batch) || batch.attempts() < 1) {
            throw AtomicFiles.failure();
        }
        try {
            Path directory = runPath(runId).resolve("errors");
            files.directory(directory);
            String name = batch.id() + "-" + batch.attempts() + ".json";
            var evidence =
                    java.util.Map.of(
                            "runId",
                            runId,
                            "batchId",
                            batch.id(),
                            "attempt",
                            batch.attempts(),
                            "httpStatus",
                            status,
                            "body",
                            body);
            files.write(directory.resolve(name), mapper.writeValueAsBytes(evidence), false);
            return "errors/" + name;
        } catch (IOException | tools.jackson.core.JacksonException exception) {
            throw AtomicFiles.failure();
        }
    }

    private List<AcademicRecord> readPayload(Path directory, BatchDescriptor batch)
            throws IOException {
        byte[] bytes = files.read(directory.resolve(batch.id() + ".json"));
        if (!ContentHash.sha256(bytes).equals(batch.sha256())) {
            throw AtomicFiles.failure();
        }
        List<AcademicRecord> records =
                Arrays.asList(mapper.readValue(bytes, AcademicRecord[].class));
        if (records.size() != batch.count()
                || records.stream().anyMatch(row -> row.endpoint() != batch.endpoint())) {
            throw AtomicFiles.failure();
        }
        return List.copyOf(records);
    }

    /**
     * Obtém o relatório JSON de uma execução.
     *
     * @param manifest execução consultada
     * @return relatório em JSON sem incluir os registros dos lotes
     */
    public String reportJson(RunManifest manifest) {
        return mapper.writerWithDefaultPrettyPrinter()
                .writeValueAsString(ExecutionReport.from(manifest));
    }

    /**
     * Informa o caminho do relatório de uma execução.
     *
     * @param runId identificador da execução
     * @return caminho do relatório Markdown associado
     */
    public Path reportPath(String runId) {
        return runPath(runId).resolve("report.md");
    }

    private static void validateManifest(String runId, RunManifest run) {
        if (!runId.equals(run.id())
                || run.identity() == null
                || run.phase() == null
                || !run.batches().stream().allMatch(FileExecutionStore::validBatchId)) {
            throw AtomicFiles.failure();
        }
    }

    private static boolean validBatchId(BatchDescriptor batch) {
        return batch.id() != null
                && batch.endpoint() != null
                && batch.id().matches(batch.endpoint().path() + "-[1-9][0-9]*");
    }

    private Path runPath(String runId) {
        try {
            if (!UUID.fromString(runId).toString().equals(runId)) {
                throw AtomicFiles.failure();
            }
            Path directory = root.resolve("runs").resolve(runId);
            if (Files.isSymbolicLink(directory)) {
                throw AtomicFiles.failure();
            }
            return directory;
        } catch (IllegalArgumentException exception) {
            throw AtomicFiles.failure();
        }
    }
}
