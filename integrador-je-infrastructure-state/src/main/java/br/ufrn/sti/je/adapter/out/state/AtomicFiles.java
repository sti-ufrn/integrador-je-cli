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
import java.nio.file.attribute.PosixFilePermissions;

class AtomicFiles {
    AtomicFiles() {}

    void root(Path path) throws IOException {
        ensureDirectory(path);
        var permissions = Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS);
        if (permissions.contains(java.nio.file.attribute.PosixFilePermission.OTHERS_WRITE)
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
        var permissions = Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS);
        if (!permissions.equals(PosixFilePermissions.fromString("rwx------"))) {
            throw new IOException("O histórico interno exige permissão 700.");
        }
    }

    private static void ensureDirectory(Path path) throws IOException {
        if (Files.isSymbolicLink(path)) {
            throw new IOException("Diretório simbólico não permitido.");
        }
        Files.createDirectories(
                path,
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Diretório inválido.");
        }
    }

    void write(Path path, byte[] content, boolean replace) throws IOException {
        if (Files.isSymbolicLink(path)
                || (!replace && Files.exists(path, LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("Arquivo imutável ou simbólico.");
        }
        Path parent = java.util.Objects.requireNonNull(path.getParent());
        Path temporary =
                Files.createTempFile(
                        parent,
                        ".write-",
                        ".tmp",
                        PosixFilePermissions.asFileAttribute(
                                PosixFilePermissions.fromString("rw-------")));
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
