package br.ufrn.sti.je.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PackagedCliIT {
    private final Path root = Path.of(System.getProperty("project.root"));
    private final Path jar = Path.of(System.getProperty("cli.jar"));
    @TempDir Path directory;

    @ParameterizedTest
    @ValueSource(strings = {"", "--help", "run --help", "--version", "--about"})
    void informationalCommandsIgnoreInvalidEnv(String command) throws Exception {
        Files.writeString(directory.resolve(".env"), "arquivo intencionalmente inválido\n");
        List<String> args = command.isEmpty() ? List.of() : List.of(command.split(" "));
        String expected =
                switch (command) {
                    case "--version" -> "Integrador JE CLI " + System.getProperty("cli.version");
                    case "--about" -> "https://github.com/sti-ufrn/integrador-je-cli";
                    case "run --help" -> "--dry-run";
                    default -> "Uso:";
                };
        assertThat(runJar(args, Map.of())).contains(expected);
    }

    @Test
    void bundlesLicenseNoticesAndBuildVersion() throws Exception {
        try (var archive = new JarFile(jar.toFile())) {
            for (String name :
                    List.of(
                            "LICENSE",
                            "THIRD_PARTY_NOTICES.md",
                            "licenses/APACHE-2.0.txt",
                            "licenses/LGPL-2.1.txt",
                            "licenses/POSTGRESQL-JDBC.txt",
                            "licenses/maven-wrapper-NOTICE.txt")) {
                var entry = archive.getJarEntry("META-INF/" + name);
                assertThat(entry).as(name).isNotNull();
                try (var input = archive.getInputStream(entry)) {
                    assertThat(input.readAllBytes())
                            .as(name)
                            .isEqualTo(Files.readAllBytes(root.resolve(name)));
                }
            }
            var metadata = new Properties();
            try (var input =
                    archive.getInputStream(archive.getJarEntry("META-INF/build-info.properties"))) {
                metadata.load(input);
            }
            assertThat(metadata.getProperty("build.version"))
                    .isEqualTo(System.getProperty("cli.version"));
            assertThat(metadata.containsKey("build.author")).isFalse();
        }
    }

    @Test
    void selectsExternalDriverBeforeBundledDriver() throws Exception {
        Path source = directory.resolve("Driver.java");
        try (var input = getClass().getResourceAsStream("/external-driver/Driver.java")) {
            Files.copy(input, source);
        }
        int code =
                ToolProvider.getSystemJavaCompiler()
                        .run(null, null, null, "-d", directory.toString(), source.toString());
        assertThat(code).isZero();
        Path external = directory.resolve("driver.jar");
        String driverClass = "org/mariadb/jdbc/Driver.class";
        try (var output = new JarOutputStream(Files.newOutputStream(external))) {
            output.putNextEntry(new JarEntry(driverClass));
            Files.copy(directory.resolve(driverClass), output);
        }
        Path query = Files.writeString(directory.resolve("query.sql"), "SELECT 1");
        var environment =
                Map.of(
                        "LOADER_PATH",
                        external.toString(),
                        "SOURCE_DRIVER_CLASS_NAME",
                        "org.mariadb.jdbc.Driver",
                        "SOURCE_JDBC_URL",
                        "jdbc:mariadb://127.0.0.1:1/fixture",
                        "SOURCE_USERNAME",
                        "fixture",
                        "SOURCE_PASSWORD",
                        "fixture",
                        "SOURCE_STUDENTS_QUERY",
                        query.toString(),
                        "SOURCE_ENROLLMENTS_QUERY",
                        query.toString(),
                        "JE_INSTITUTION",
                        "fixture");
        assertThat(runJar(List.of("validate", "--connect-source"), environment))
                .contains("Conexão da origem: confirmada");
    }

    private String runJar(List<String> args, Map<String, String> environment) throws Exception {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        var command = new ArrayList<>(List.of(java.toString(), "-Xmx128m", "-jar", jar.toString()));
        command.addAll(args);
        Path out = directory.resolve("stdout");
        Path err = directory.resolve("stderr");
        var builder =
                new ProcessBuilder(command)
                        .directory(directory.toFile())
                        .redirectOutput(out.toFile())
                        .redirectError(err.toFile());
        builder.environment()
                .keySet()
                .removeIf(
                        key ->
                                key.startsWith("SOURCE_")
                                        || key.startsWith("JE_")
                                        || key.startsWith("SPRING_")
                                        || key.startsWith("LOADER_"));
        builder.environment().putAll(environment);
        Process process = builder.start();
        try {
            assertThat(process.waitFor(30, TimeUnit.SECONDS)).as("tempo limite do CLI").isTrue();
            String errors = Files.readString(err);
            assertThat(process.exitValue()).as(errors).isZero();
            assertThat(errors).doesNotContain("Exception");
            return Files.readString(out);
        } finally {
            process.destroyForcibly().waitFor();
        }
    }
}
