package br.ufrn.sti.je.adapter.out.state;

import br.ufrn.sti.je.application.model.OperationException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;

class AtomicFiles {
    private final boolean posix;

    AtomicFiles() {
        this(
                java.nio.file.FileSystems.getDefault()
                        .supportedFileAttributeViews()
                        .contains("posix"));
    }

    AtomicFiles(boolean posix) {
        this.posix = posix;
    }

    FileAttribute<?> permissions(Path path, boolean directory) throws IOException {
        if (posix) {
            return PosixFilePermissions.asFileAttribute(
                    PosixFilePermissions.fromString(directory ? "rwx------" : "rw-------"));
        }
        var account = account(path);
        var entry =
                AclEntry.newBuilder()
                        .setType(AclEntryType.ALLOW)
                        .setPrincipal(account)
                        .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                        .build();
        return new FileAttribute<List<AclEntry>>() {
            public String name() {
                return "acl:acl";
            }

            public List<AclEntry> value() {
                return List.of(entry);
            }
        };
    }

    private static UserPrincipal account(Path path) throws IOException {
        return path.getFileSystem()
                .getUserPrincipalLookupService()
                .lookupPrincipalByName(System.getProperty("user.name"));
    }

    static boolean privateAcl(List<AclEntry> entries, UserPrincipal user) {
        return entries.stream()
                .filter(entry -> entry.type() == AclEntryType.ALLOW)
                .map(AclEntry::principal)
                .collect(java.util.stream.Collectors.toSet())
                .equals(java.util.Set.of(user));
    }

    static void checkAcl(
            Path path,
            AclFileAttributeView view,
            UserPrincipal user,
            boolean created,
            java.util.function.Function<Path, ProcessBuilder> isolate)
            throws IOException {
        if (privateAcl(view.getAcl(), user)) {
            return;
        }
        if (created) {
            // Retira apenas as entradas herdadas da nova pasta. A ACE explícita do usuário
            // permanece.
            try {
                if (isolate.apply(path).start().waitFor() == 0 && privateAcl(view.getAcl(), user)) {
                    return;
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IOException(exception);
            }
        }
        throw new IOException("A pasta de estado NTFS exige ACL privada para o usuário.");
    }

    void root(Path path) throws IOException {
        ensureDirectory(path);
        if ((posix
                        && Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS)
                                .contains(java.nio.file.attribute.PosixFilePermission.OTHERS_WRITE))
                || !Files.isWritable(path)
                || !Files.isExecutable(path)) {
            throw new OperationException(
                    "STATE_ACCESS",
                    "O diretório de estado exige acesso de escrita e travessia do usuário e não"
                            + " pode permitir escrita pública.",
                    4);
        }
    }

    void directory(Path path) throws IOException {
        ensureDirectory(path);
        if (posix
                && !Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS)
                        .equals(PosixFilePermissions.fromString("rwx------"))) {
            throw new IOException("O histórico interno exige permissão 700.");
        }
    }

    private void ensureDirectory(Path path) throws IOException {
        if (Files.isSymbolicLink(path)) {
            throw new IOException("Diretório simbólico não permitido.");
        }
        boolean existed = Files.exists(path, LinkOption.NOFOLLOW_LINKS);
        if (!existed) {
            Files.createDirectories(path, permissions(path, true));
        }
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Diretório inválido.");
        }
        if (!posix) {
            checkAcl(path, aclView(path), account(path), !existed, AtomicFiles::isolate);
        }
    }

    AclFileAttributeView aclView(Path path) throws IOException {
        var view =
                Files.getFileAttributeView(
                        path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) {
            throw new IOException("Estado exige ACLs NTFS.");
        }
        return view;
    }

    static ProcessBuilder isolate(Path directory) {
        // O namespace do Windows localiza o utilitário do sistema mesmo que o processo
        // tenha recebido outro SystemRoot ou PATH. O ponto indica a pasta recém-criada.
        return new ProcessBuilder(
                        "\\\\?\\GLOBALROOT\\SystemRoot\\System32\\icacls.exe",
                        ".",
                        "/inheritance:r")
                .directory(directory.toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD);
    }

    void write(Path path, byte[] content, boolean replace) throws IOException {
        if (Files.isSymbolicLink(path)
                || (!replace && Files.exists(path, LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("Arquivo imutável ou simbólico.");
        }
        Path parent = java.util.Objects.requireNonNull(path.getParent());
        Path temporary = Files.createTempFile(parent, ".write-", ".tmp", permissions(path, false));
        try {
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                ByteBuffer buffer = ByteBuffer.wrap(content);
                while (buffer.hasRemaining()) {
                    channel.write(buffer);
                }
                channel.force(true);
            }
            Files.move(
                    temporary,
                    path,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            sync(parent);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    void sync(Path directory) throws IOException {
        // NTFS aceita force no arquivo e a troca atômica, mas não abre diretórios como canais.
        if (!posix) {
            return;
        }
        try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) {
            channel.force(true);
        }
    }

    byte[] read(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Arquivo ausente ou simbólico.");
        }
        return Files.readAllBytes(path);
    }

    static OperationException failure() {
        return new OperationException(
                "STATE_IO",
                "Falha ao ler ou persistir estado/relatório. Verifique integridade, espaço e"
                        + " permissões do diretório.",
                4);
    }
}
