package br.ufrn.sti.je.adapter.out.state;

import br.ufrn.sti.je.application.model.OperationException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;

/** Publica apenas relatórios derivados quando o operador prepara a pasta de grupo. */
final class GroupReports {
    private GroupReports() {}

    static void publish(Path root, Path source, String id, AtomicFiles files) throws IOException {
        Path reports = root.resolve("reports");
        if (!Files.exists(reports, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        requireDirectory(reports);
        var group = attributes(reports).readAttributes().group();
        Path target = reports.resolve(id);
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            files.directory(target);
            attributes(target).setGroup(group);
            attributes(target).setPermissions(PosixFilePermissions.fromString("rwxr-x---"));
        }
        requireDirectory(target);
        if (!attributes(target).readAttributes().group().equals(group)) {
            throw AtomicFiles.failure();
        }
        for (String file : List.of("report.md", "report.json", "pending.csv", "results.csv")) {
            Path copy = target.resolve(file);
            files.write(copy, files.read(source.resolve(file)), true);
            attributes(copy).setGroup(group);
            attributes(copy).setPermissions(PosixFilePermissions.fromString("rw-r-----"));
        }
    }

    private static PosixFileAttributeView attributes(Path path) {
        return Files.getFileAttributeView(
                path, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
    }

    private static void requireDirectory(Path path) throws IOException {
        if (attributes(path) == null
                || !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                || !Files.getPosixFilePermissions(path)
                        .equals(PosixFilePermissions.fromString("rwxr-x---"))) {
            throw new OperationException(
                    "REPORT_ACCESS",
                    "A pasta opcional reports e suas subpastas exigem permissão 750 e o grupo"
                            + " autorizado.",
                    4);
        }
    }
}
