package br.ufrn.sti.je.cli;

import static org.assertj.core.api.Assertions.assertThat;

import br.ufrn.sti.je.cli.config.BuildInfo;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CliApplicationTest {
    @TempDir Path directory;
    private final ByteArrayOutputStream stdout = new ByteArrayOutputStream();
    private final ByteArrayOutputStream stderr = new ByteArrayOutputStream();

    private int execute(String... args) {
        return CliApplication.execute(
                args,
                new PrintStream(stdout, true, StandardCharsets.UTF_8),
                new PrintStream(stderr, true, StandardCharsets.UTF_8),
                Map.of("JE_STATE_DIR", directory.resolve("state").toString()),
                directory.resolve(".env"));
    }

    @Test
    void helpAndVersionWorkWithoutConfigurationOrStateChanges() throws Exception {
        Files.writeString(directory.resolve(".env"), "not valid env file");
        assertThat(execute()).isZero();
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains("Uso:", "run", "--dry-run", "resume", "help advanced", "report")
                .contains("UFRN", "STI", BuildInfo.VERSION, "--about")
                .containsSubsequence(
                        "Uso diário",
                        "run --dry-run",
                        "run ",
                        "Recuperação",
                        "resume",
                        "help advanced")
                .doesNotContain("resolve", "close", "--decision", "--evidence", "--reason");
        stdout.reset();
        assertThat(execute("help", "advanced")).isZero();
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains("resolve", "close", "--decision", "--reason");
        stdout.reset();
        assertThat(execute("--about")).isZero();
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains("(STI)\n\n")
                .contains("dados de estudantes", "Jornada do Estudante", "https://sti.ufrn.br/")
                .doesNotContain("@", "Autoria", "indisponível", "${");
        assertThat(Files.exists(directory.resolve("state"))).isFalse();
        for (String version : new String[] {"--version", "version"}) {
            stdout.reset();
            stderr.reset();
            assertThat(execute(version)).isZero();
            assertThat(stdout.toString(StandardCharsets.UTF_8))
                    .isEqualTo("Integrador JE CLI " + BuildInfo.VERSION + System.lineSeparator());
            assertThat(stderr.size()).isZero();
        }
        stdout.reset();
        assertThat(execute("run", "--help")).isZero();
        assertThat(stdout.toString(StandardCharsets.UTF_8)).contains("--dry-run");
        assertThat(stdout.toString(StandardCharsets.UTF_8)).doesNotContain("--decision");
        stdout.reset();
        assertThat(execute("report", "--help")).isZero();
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains("--run-id")
                .doesNotContain("--dry-run");
    }

    @Test
    void everyCommandHelpUsesTheSameInstitutionalHeader() {
        String header =
                "Integrador JE CLI "
                        + BuildInfo.VERSION
                        + "\nUniversidade Federal do Rio Grande do Norte (UFRN)"
                        + "\nSuperintendência de Tecnologia da Informação (STI)"
                        + "\n\n";
        for (String command : HelpText.COMMANDS) {
            stdout.reset();
            assertThat(execute(command, "--help")).isZero();
            assertThat(stdout.toString(StandardCharsets.UTF_8)).startsWith(header);
            assertThat(stderr.size()).isZero();
        }
    }

    @Test
    void unknownCommandsOptionsAndUnexpectedArgumentsFailWithoutSideEffects() {
        for (String[] args :
                new String[][] {
                    {"unknown"},
                    {"--test-conn", "--skip-conn-check"},
                    {"--skip-conn-check", "--version", "--skip-conn-check"},
                    {"run", "--unknown"},
                    {"run", "unexpected"},
                    {"@commands.txt"},
                    {"run", "--dry-run=invalid"},
                    {"run", "--dry-run", "--dry-run"}
                }) {
            assertThat(execute(args)).isEqualTo(2);
            assertThat(Files.exists(directory.resolve("state"))).isFalse();
        }
    }

    @Test
    void missingRequiredOptionAndConfigReturnUsageStatusWithoutEchoingSecrets() {
        assertThat(execute("resume")).isEqualTo(2);
        assertThat(execute("run")).isEqualTo(2);
        assertThat(stderr.toString(StandardCharsets.UTF_8)).contains("configuração");
        assertThat(stdout.toString(StandardCharsets.UTF_8)).doesNotContain("Exception", "at br.");
    }

    @Test
    void reportDoesNotRequireDatabaseOrJeCredentials() {
        assertThat(execute("report", "--run-id", "12345678-1234-1234-1234-123456789012"))
                .isEqualTo(4);
        assertThat(stderr.toString(StandardCharsets.UTF_8))
                .doesNotContain("SOURCE_USERNAME", "JE_PASSWORD");
    }

    @Test
    void allDocumentedHelpAliasesWorkWithoutLoadingInvalidEnvironment() throws Exception {
        Files.writeString(directory.resolve(".env"), "invalid");
        for (String[] args :
                new String[][] {
                    {"help"}, {"-h"}, {"--help"}, {"version"}, {"help", "run"}, {"run", "-h"}
                }) {
            assertThat(execute(args)).isZero();
        }
        assertThat(execute("run")).isEqualTo(2);
        assertThat(stderr.toString(StandardCharsets.UTF_8)).doesNotContain("invalid");
    }

    @Test
    void rejectsAmbiguousArgumentsAndInvalidConfigurationWithoutTrace() throws Exception {
        for (String[] args :
                new String[][] {
                    {"help", "unknown"},
                    {"run", "-x"},
                    {"run", "--format", "xml"},
                    {"run", "--format=xml"},
                    {"close", "--run-id", "x", "--reason=two words"},
                    {"close", "--run-id", "x", "--reason", "two\nlines"},
                    {"run", "\""},
                    {"run", "--format", "json", "extra"}
                }) {
            assertThat(execute(args)).isEqualTo(2);
        }
        Files.writeString(directory.resolve(".env"), "JE_BATCH_SIZE=secret-invalid-number");
        assertThat(execute("validate")).isEqualTo(2);
        assertThat(stderr.toString(StandardCharsets.UTF_8))
                .doesNotContain("secret-invalid-number", "Exception");
    }
}
