package br.ufrn.sti.je.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufrn.sti.je.application.model.OperationException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EnvFileTest {
    @TempDir Path directory;

    @Test
    void readsLiteralValuesWithoutShellEvaluationAndEnvironmentTakesPrecedence() throws Exception {
        Path path = directory.resolve(".env");
        Files.writeString(
                path,
                "# configuração local\n"
                        + "JE_USERNAME=local\n"
                        + "JE_PASSWORD='literal$()#=password'\n"
                        + "SOURCE_USERNAME=fixture\n");
        assertThat(EnvFile.load(path, Map.of("JE_USERNAME", "external")))
                .containsEntry("JE_USERNAME", "external")
                .containsEntry("JE_PASSWORD", "literal$()#=password");
    }

    @Test
    void reportsInvalidLinesWithoutEchoingTheirValues() throws Exception {
        Path path = directory.resolve(".env");
        Files.writeString(path, "secret-invalid-line");
        assertThatThrownBy(() -> EnvFile.load(path, Map.of()))
                .isInstanceOf(OperationException.class)
                .hasMessageNotContaining("secret-invalid-line");
    }

    @Test
    void missingEnvFileIsOptional() {
        assertThat(EnvFile.load(directory.resolve("missing"), Map.of("JE_USERNAME", "external")))
                .containsEntry("JE_USERNAME", "external");
    }

    @Test
    void rejectsDuplicatesInvalidKeysAndUnclosedQuotesWithoutEchoingThem() throws Exception {
        Path path = directory.resolve(".env");
        for (String input :
                new String[] {
                    "KEY=secret\nKEY=other", "bad=secret", "=secret", "KEY='", "KEY=\"secret'"
                }) {
            Files.writeString(path, input);
            assertThatThrownBy(() -> EnvFile.load(path, Map.of()))
                    .isInstanceOf(OperationException.class)
                    .hasMessageNotContaining("secret");
        }
        assertThatThrownBy(() -> EnvFile.load(directory, Map.of()))
                .isInstanceOf(OperationException.class);
        Files.writeString(path, "\nKEY=\"literal\"\nEMPTY=\n");
        assertThat(EnvFile.load(path, Map.of()))
                .containsEntry("KEY", "literal")
                .containsEntry("EMPTY", "");
    }
}
