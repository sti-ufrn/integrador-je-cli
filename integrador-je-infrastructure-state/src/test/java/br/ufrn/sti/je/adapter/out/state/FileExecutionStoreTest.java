package br.ufrn.sti.je.adapter.out.state;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufrn.sti.je.application.model.OperationException;
import br.ufrn.sti.je.application.model.RunIdentity;
import br.ufrn.sti.je.application.model.RunManifest;
import br.ufrn.sti.je.application.model.RunPhase;
import br.ufrn.sti.je.application.model.SyncState;
import br.ufrn.sti.je.domain.model.AcademicRecord;
import br.ufrn.sti.je.domain.model.Endpoint;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileExecutionStoreTest {
    private static final String ID = "12345678-1234-1234-1234-123456789012";
    @TempDir Path directory;

    static RunManifest manifest() {
        return new RunManifest(
                ID,
                new RunIdentity("UFRN", "homologation", "https://example.test", "v2"),
                "0.1.0",
                false,
                Instant.parse("2026-10-29T12:00:00Z"),
                Instant.parse("2026-10-29T12:00:03Z"),
                RunPhase.READY,
                List.of(),
                Map.of(Endpoint.STUDENTS, 1L),
                Map.of(),
                Map.of(),
                List.of(),
                List.of());
    }

    @Test
    void usesOwnerOnlyAclAndRejectsSharedHistory() throws Exception {
        var files = new AtomicFiles(false);
        var path = Files.createTempDirectory("state-acl");
        try {
            var attribute = files.permissions(path, true);
            assertThat(attribute.name()).isEqualTo("acl:acl");
            var entry = (AclEntry) ((List<?>) attribute.value()).getFirst();
            var user = entry.principal();
            assertThat(AtomicFiles.privateAcl(List.of(), user)).isFalse();
            var foreign = AclEntry.newBuilder(entry).setPrincipal(() -> "other").build();
            var acls = new ArrayDeque<List<AclEntry>>();
            var view =
                    (AclFileAttributeView)
                            Proxy.newProxyInstance(
                                    getClass().getClassLoader(),
                                    new Class<?>[] {AclFileAttributeView.class},
                                    (proxy, method, args) -> acls.remove());
            Function<Path, ProcessBuilder> ok =
                    dir ->
                            new ProcessBuilder(
                                            Path.of(System.getProperty("java.home"), "bin", "java")
                                                    .toString(),
                                            "-version")
                                    .redirectError(ProcessBuilder.Redirect.DISCARD);
            acls.add(List.of(entry));
            AtomicFiles.checkAcl(path, view, user, false, ok);
            acls.add(List.of(foreign));
            assertThatThrownBy(() -> AtomicFiles.checkAcl(path, view, user, false, ok))
                    .isInstanceOf(IOException.class);
            acls.add(List.of(foreign));
            acls.add(List.of(entry));
            AtomicFiles.checkAcl(path, view, user, true, ok);
            var denied = AclEntry.newBuilder(foreign).setType(AclEntryType.DENY).build();
            var windows =
                    new AtomicFiles(false) {
                        @Override
                        AclFileAttributeView aclView(Path existing) {
                            return view;
                        }
                    };
            acls.add(List.of(entry, denied));
            windows.root(path);
            acls.add(List.of(entry));
            windows.directory(path);
            Path folder = path.resolve("pasta com espaços");
            var isolate = AtomicFiles.isolate(folder);
            assertThat(isolate.directory()).isEqualTo(folder.toFile());
            assertThat(isolate.command())
                    .containsExactly(
                            "\\\\?\\GLOBALROOT\\SystemRoot\\System32\\icacls.exe",
                            ".",
                            "/inheritance:r");
            assertThatThrownBy(() -> files.aclView(path)).isInstanceOf(IOException.class);
            acls.add(List.of(foreign));
            acls.add(List.of(foreign));
            assertThatThrownBy(() -> AtomicFiles.checkAcl(path, view, user, true, ok))
                    .isInstanceOf(IOException.class);
            acls.add(List.of(foreign));
            var exit =
                    new ProcessBuilder(
                                    Path.of(System.getProperty("java.home"), "bin", "java")
                                            .toString(),
                                    "--invalid")
                            .redirectError(ProcessBuilder.Redirect.DISCARD);
            assertThatThrownBy(() -> AtomicFiles.checkAcl(path, view, user, true, dir -> exit))
                    .isInstanceOf(IOException.class);
            acls.add(List.of(foreign));
            Thread.currentThread().interrupt();
            try {
                assertThatThrownBy(() -> AtomicFiles.checkAcl(path, view, user, true, ok))
                        .isInstanceOf(IOException.class);
            } finally {
                Thread.interrupted();
            }
            files.sync(path);
        } finally {
            Files.delete(path);
        }
    }

    @Test
    void rejectsARegularFileInPlaceOfTheReportsDirectory() throws Exception {
        var root = directory.resolve("state");
        var store = new FileExecutionStore(root);
        Files.createFile(root.resolve("reports"));
        assertThatThrownBy(() -> store.save(manifest())).isInstanceOf(OperationException.class);
    }

    @Test
    void durableStateAndHumanReportSurviveNewStoreInstance() throws Exception {
        var store = new FileExecutionStore(directory.resolve("state"));
        store.save(manifest());
        var reopened = new FileExecutionStore(directory.resolve("state"));
        assertThat(reopened.load(ID)).isEqualTo(manifest());
        assertThat(reopened.list()).containsExactly(manifest());
        String report = Files.readString(directory.resolve("state/runs/" + ID + "/report.md"));
        assertThat(report)
                .contains("Relatório de execução", "UFRN", "Estudantes", "Pendentes", "0.1.0");
        assertThat(
                        Files.getPosixFilePermissions(
                                directory.resolve("state/runs/" + ID + "/manifest.json")))
                .isEqualTo(PosixFilePermissions.fromString("rw-------"));
    }

    @Test
    void syncStateSurvivesASeparateStoreAndPreservesPendingIds() throws Exception {
        var store = new FileExecutionStore(directory.resolve("state"));
        var state =
                new SyncState(
                        1,
                        manifest().identity(),
                        "fonte-ficticia",
                        Map.of(Endpoint.STUDENTS, "consulta-ficticia"),
                        Map.of(Endpoint.STUDENTS, Instant.parse("2026-10-29T12:00:00Z")),
                        Map.of(Endpoint.STUDENTS, List.of("001", "002")),
                        ID);
        store.save(manifest().synchronizedWith(state));

        var reopened = new FileExecutionStore(directory.resolve("state"));
        assertThat(reopened.load(ID).syncState()).isEqualTo(state);
        assertThat(Files.readString(directory.resolve("state/runs/" + ID + "/manifest.json")))
                .contains("001", "002");
        assertThat(
                        Files.getPosixFilePermissions(
                                directory.resolve("state/runs/" + ID + "/manifest.json")))
                .isEqualTo(PosixFilePermissions.fromString("rw-------"));
    }

    @Test
    void damagedSyncStateIsNotTreatedAsAFirstRun() throws Exception {
        var store = new FileExecutionStore(directory.resolve("state"));
        store.save(manifest());
        Files.writeString(directory.resolve("state/runs/" + ID + "/manifest.json"), "{}");
        assertThatThrownBy(() -> store.load(ID)).isInstanceOf(OperationException.class);
    }

    @Test
    void immutablePayloadHashDetectsTamperingAndPreventsOverwrite() throws Exception {
        var store = new FileExecutionStore(directory.resolve("state"));
        store.save(manifest());
        var row = new AcademicRecord(Endpoint.STUDENTS, Map.of("cpfEstudante", "52998224725"));
        var batch = store.prepare(ID, Endpoint.STUDENTS, 1, List.of(row));
        assertThat(store.payload(ID, batch)).containsExactly(row);
        assertThatThrownBy(() -> store.prepare(ID, Endpoint.STUDENTS, 1, List.of(row)))
                .isInstanceOf(OperationException.class);
        Files.writeString(
                directory.resolve("state/runs/" + ID + "/batches/" + batch.id() + ".json"), "[]");
        assertThatThrownBy(() -> store.payload(ID, batch))
                .isInstanceOf(OperationException.class)
                .hasMessageContaining("integridade");
    }

    @Test
    void readsSnapshotsCreatedBeforeOptionalSourceReferences() throws Exception {
        var store = new FileExecutionStore(directory.resolve("state"));
        store.save(manifest());
        var current =
                store.prepare(
                        ID,
                        Endpoint.STUDENTS,
                        1,
                        List.of(
                                new AcademicRecord(
                                        Endpoint.STUDENTS, Map.of("cpfEstudante", "fixture"))));
        byte[] previous =
                "[{\"endpoint\":\"STUDENTS\",\"values\":{\"cpfEstudante\":\"fixture\"}}]"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Files.write(
                directory.resolve("state/runs/" + ID + "/batches/" + current.id() + ".json"),
                previous);
        var batch =
                new br.ufrn.sti.je.application.model.BatchDescriptor(
                        current.id(),
                        Endpoint.STUDENTS,
                        1,
                        br.ufrn.sti.je.application.model.ContentHash.sha256(previous),
                        current.state(),
                        current.attempts());
        assertThat(store.payload(ID, batch))
                .containsExactly(
                        new AcademicRecord(Endpoint.STUDENTS, Map.of("cpfEstudante", "fixture")));
    }

    @Test
    void lockExcludesAnotherInstanceAndReleasesOnClose() {
        var one = new FileExecutionStore(directory.resolve("state"));
        var two = new FileExecutionStore(directory.resolve("state"));
        try (var lease = one.lock()) {
            assertThatThrownBy(two::lock).isInstanceOf(OperationException.class);
        }
        try (var lease = two.lock()) {
            assertThat(lease).isNotNull();
        }
    }

    @Test
    void refusesTraversalSymlinksAndCorruptManifests() throws Exception {
        var store = new FileExecutionStore(directory.resolve("state"));
        store.save(manifest());
        assertThatThrownBy(() -> store.load("../outside")).isInstanceOf(OperationException.class);
        Path payload = directory.resolve("outside.json");
        Files.writeString(payload, "[]");
        Path linked = directory.resolve("state/runs/" + ID + "/manifest.json");
        Files.delete(linked);
        Files.createSymbolicLink(linked, payload);
        assertThatThrownBy(() -> store.load(ID)).isInstanceOf(OperationException.class);
        Files.delete(linked);
        Files.writeString(linked, "incomplete{");
        assertThatThrownBy(store::list).isInstanceOf(OperationException.class);
    }

    @Test
    void failureToPersistIsReportedAsFailure() throws Exception {
        Path root = directory.resolve("not-directory");
        Files.writeString(root, "x");
        assertThatThrownBy(() -> new FileExecutionStore(root).save(manifest()))
                .isInstanceOf(OperationException.class);
    }

    @Test
    void failedInitialPublicationDoesNotLeaveAnUnrecoverableRun() throws Exception {
        Path root = directory.resolve("state");
        var failing =
                new FileExecutionStore(
                        root,
                        new AtomicFiles() {
                            @Override
                            void write(Path path, byte[] bytes, boolean replace)
                                    throws java.io.IOException {
                                throw new java.io.IOException(
                                        "Falha simulada antes da primeira gravação.");
                            }
                        });
        assertThatThrownBy(() -> failing.save(manifest())).isInstanceOf(OperationException.class);
        assertThat(new FileExecutionStore(root).list()).isEmpty();
    }

    @Test
    void groupWritableStateKeepsPrivateHistoryAndExclusiveLock() throws Exception {
        Path root = Files.createDirectory(directory.resolve("shared"));
        var shared = PosixFilePermissions.fromString("rwxrwx---");
        Files.setPosixFilePermissions(root, shared);
        var group = Files.createDirectory(root.resolve("reports"));
        Files.setPosixFilePermissions(group, PosixFilePermissions.fromString("rwxr-x---"));
        var store = new FileExecutionStore(root);
        try (var _ = store.lock()) {
            var run = manifest().update(RunPhase.SIMULATED, List.of(), Instant.EPOCH);
            store.save(run);
            assertThat(store.load(ID)).isEqualTo(run);
            assertThatThrownBy(store::lock).isInstanceOf(OperationException.class);
            assertThat(Files.getPosixFilePermissions(root)).isEqualTo(shared);
            store.refreshReports(run);
            assertThat(Files.getPosixFilePermissions(group.resolve(ID).resolve("results.csv")))
                    .isEqualTo(PosixFilePermissions.fromString("rw-r-----"));
            assertThat(group.resolve(ID).resolve("errors")).doesNotExist();
            Files.setPosixFilePermissions(group, shared);
            assertThatThrownBy(() -> store.refreshReports(run))
                    .isInstanceOf(OperationException.class);
            assertThat(Files.getPosixFilePermissions(root.resolve("runs")))
                    .isEqualTo(PosixFilePermissions.fromString("rwx------"));
            assertThat(
                            Files.getPosixFilePermissions(
                                    store.reportPath(ID).resolveSibling("pending.csv")))
                    .isEqualTo(PosixFilePermissions.fromString("rw-------"));
        }
        Files.setPosixFilePermissions(root.resolve("runs"), shared);
        assertThatThrownBy(() -> new FileExecutionStore(root))
                .isInstanceOf(OperationException.class);
    }

    @Test
    void csvEscapesReferencesAndNeverContainsAcademicValues() throws Exception {
        var store = new FileExecutionStore(directory.resolve("state"));
        store.save(manifest());
        var row = new AcademicRecord(Endpoint.STUDENTS, Map.of("nomeMae", "privado"), "=x,\"y\"");
        var batch = store.prepare(ID, Endpoint.STUDENTS, 1, List.of(row));
        var run =
                manifest()
                        .update(
                                RunPhase.UNCERTAIN,
                                List.of(
                                        batch.transition(
                                                br.ufrn.sti.je.application.model.BatchState
                                                        .IN_FLIGHT)),
                                Instant.EPOCH);
        store.save(run);
        var csv = store.reportPath(ID).resolveSibling("pending.csv");
        assertThat(Files.readString(csv))
                .contains("\"'=x,\"\"y\"\"\"", "sem_confirmacao")
                .doesNotContain("privado");
        Files.delete(csv);
        store.refreshReports(store.load(ID));
        assertThat(Files.readAllLines(csv)).hasSize(2);
        assertThat(store.batchExists(ID, Endpoint.STUDENTS, 1)).isTrue();
    }

    @Test
    void historicalBatchWithoutReceiptsRetainsAggregateFields() throws Exception {
        var store = new FileExecutionStore(directory.resolve("state"));
        store.save(manifest());
        var row = new AcademicRecord(Endpoint.STUDENTS, Map.of(), "ref");
        var batch =
                store.prepare(ID, Endpoint.STUDENTS, 1, List.of(row))
                        .transition(br.ufrn.sti.je.application.model.BatchState.REJECTED);
        var run =
                manifest()
                        .update(RunPhase.REJECTED, List.of(batch), Instant.EPOCH)
                        .note(
                                new br.ufrn.sti.je.application.model.Notice(
                                        batch.id(), "JE_VALIDATION", "erro", "", List.of("sexo")),
                                Instant.EPOCH);
        store.save(run);
        Path path = store.reportPath(ID).resolveSibling("manifest.json");
        String legacy =
                Files.readString(path)
                        .replace(",\"receipts\":[]", "")
                        .replace("\"receipts\":[],", "");
        assertThat(legacy).doesNotContain("receipts");
        Files.writeString(path, legacy);
        store.refreshReports(store.load(ID));
        assertThat(Files.readString(path)).isEqualTo(legacy);
        assertThat(Files.readString(path.resolveSibling("pending.csv")))
                .contains("posição não informada", "sexo", "ref");
    }

    @Test
    void evidenceIsImmutablePerAttemptAndCannotTraversePaths() throws Exception {
        var store = new FileExecutionStore(directory.resolve("state"));
        store.save(manifest());
        var row = new AcademicRecord(Endpoint.STUDENTS, Map.of(), "ref");
        var batch = store.prepare(ID, Endpoint.STUDENTS, 1, List.of(row));
        assertThatThrownBy(() -> store.errorResponse(ID, batch, 400, ""))
                .isInstanceOf(OperationException.class);
        var sending = batch.transition(br.ufrn.sti.je.application.model.BatchState.IN_FLIGHT);
        String file = store.errorResponse(ID, sending, 422, "original");
        assertThatThrownBy(() -> store.errorResponse(ID, sending, 422, "outro"))
                .isInstanceOf(OperationException.class);
        var again = sending.transition(br.ufrn.sti.je.application.model.BatchState.IN_FLIGHT);
        assertThat(store.errorResponse(ID, again, 502, "")).isNotEqualTo(file);
        assertThat(Files.readString(store.reportPath(ID).resolveSibling(file)))
                .contains("original");
    }

    @Test
    void rejectsPublicWriteAndSymbolicLockOrRunPaths() throws Exception {
        Path open = directory.resolve("open");
        Files.createDirectory(open);
        Files.setPosixFilePermissions(open, PosixFilePermissions.fromString("rwxrwxrwx"));
        assertThatThrownBy(() -> new FileExecutionStore(open))
                .isInstanceOf(OperationException.class);
        Path linkedRoot = directory.resolve("linked");
        Files.createSymbolicLink(linkedRoot, open);
        assertThatThrownBy(() -> new FileExecutionStore(linkedRoot))
                .isInstanceOf(OperationException.class);
        var store = new FileExecutionStore(directory.resolve("state"));
        Files.createSymbolicLink(directory.resolve("state/.lock"), directory.resolve("outside"));
        assertThatThrownBy(store::lock).isInstanceOf(OperationException.class);
        Files.createSymbolicLink(directory.resolve("state/runs/" + ID), open);
        assertThatThrownBy(() -> store.load(ID)).isInstanceOf(OperationException.class);
        assertThatThrownBy(() -> store.load("1-1-1-1-1")).isInstanceOf(OperationException.class);
    }

    @Test
    void invalidBatchSizeOrEndpointAndTamperedMetadataAreBlocked() throws Exception {
        var store = new FileExecutionStore(directory.resolve("state"));
        store.save(manifest());
        var row = new AcademicRecord(Endpoint.STUDENTS, Map.of());
        assertThatThrownBy(() -> store.prepare(ID, Endpoint.STUDENTS, 0, List.of(row)))
                .isInstanceOf(OperationException.class);
        assertThatThrownBy(() -> store.prepare(ID, Endpoint.STUDENTS, 1, List.of()))
                .isInstanceOf(OperationException.class);
        assertThatThrownBy(
                        () ->
                                store.prepare(
                                        ID,
                                        Endpoint.STUDENTS,
                                        1,
                                        java.util.Collections.nCopies(101, row)))
                .isInstanceOf(OperationException.class);
        assertThatThrownBy(() -> store.prepare(ID, Endpoint.ENROLLMENTS, 1, List.of(row)))
                .isInstanceOf(OperationException.class);
        var batch = store.prepare(ID, Endpoint.STUDENTS, 1, List.of(row));
        var wrongCount =
                new br.ufrn.sti.je.application.model.BatchDescriptor(
                        batch.id(), batch.endpoint(), 2, batch.sha256(), batch.state(), 0);
        assertThatThrownBy(() -> store.payload(ID, wrongCount))
                .isInstanceOf(OperationException.class);
        var traversal =
                new br.ufrn.sti.je.application.model.BatchDescriptor(
                        "../x", batch.endpoint(), 1, batch.sha256(), batch.state(), 0);
        assertThatThrownBy(() -> store.payload(ID, traversal))
                .isInstanceOf(OperationException.class);
        Path path = directory.resolve("state/runs/" + ID + "/manifest.json");
        store.save(manifest().update(manifest().phase(), List.of(batch), manifest().updated()));
        String content = Files.readString(path);
        Files.writeString(path, content.replace(batch.id(), "invalid id"));
        assertThatThrownBy(() -> store.load(ID)).isInstanceOf(OperationException.class);
        Files.writeString(path, content.replace(ID, "22345678-1234-1234-1234-123456789012"));
        assertThatThrownBy(() -> store.load(ID)).isInstanceOf(OperationException.class);
    }

    @Test
    void missingReportsAreRebuiltButIoFailureIsNotReportedAsSuccess() throws Exception {
        Path root = directory.resolve("state");
        var store = new FileExecutionStore(root);
        store.save(manifest());
        Path report = store.reportPath(ID);
        Files.delete(report);
        store.refreshReports(manifest());
        assertThat(Files.readString(report)).contains("Relatório de execução");
        var broken =
                new FileExecutionStore(
                        root,
                        new AtomicFiles() {
                            @Override
                            void write(Path path, byte[] content, boolean replace)
                                    throws java.io.IOException {
                                throw new java.io.IOException("Falha de disco simulada.");
                            }
                        });
        assertThatThrownBy(() -> broken.refreshReports(manifest()))
                .isInstanceOf(OperationException.class);
        assertThat(store.load(ID)).isEqualTo(manifest());
        Files.move(root.resolve("runs"), root.resolve("moved"));
        assertThatThrownBy(store::list).isInstanceOf(OperationException.class);
    }
}
