package br.ufrn.sti.je.cli.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufrn.sti.je.application.model.OperationException;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class ConfigurationTest {
    private ComponentFactory factory(String target, String institution, int batch) {
        return new ComponentFactory(
                new AppProperties(
                        institution,
                        "homologation",
                        Path.of("unused"),
                        batch,
                        new AppProperties.Source(
                                "jdbc:postgresql://localhost/fixture",
                                Path.of("missing"),
                                Path.of("missing"),
                                1,
                                1,
                                ""),
                        new AppProperties.Destination(
                                target, Duration.ofHours(3), Duration.ofSeconds(1))),
                new CredentialValues(new MockEnvironment()));
    }

    @Test
    void destinationRejectsNonHttpsAndEmbeddedSecretsOrRouting() {
        for (String target :
                new String[] {
                    "http://example.test",
                    "https:///",
                    "https://user:secret@example.test",
                    "https://example.test/path",
                    "https://example.test?q=secret",
                    "https://example.test#secret",
                    "bad target"
                }) {
            assertThatThrownBy(() -> factory(target, "UFRN", 1).settings(true))
                    .isInstanceOf(OperationException.class)
                    .hasMessageNotContaining("secret");
        }
        assertThat(
                        factory("https://EXAMPLE.test:443/", "UFRN", 100)
                                .settings(true)
                                .identity()
                                .target())
                .isEqualTo("https://example.test:443");
    }

    @Test
    void institutionAndBatchSizeMustBeUsableBeforeSideEffects() {
        for (String label : new String[] {null, "", " ", "UFRN\nother", "a".repeat(65)}) {
            assertThatThrownBy(() -> factory("https://example.test", label, 1).settings(true))
                    .isInstanceOf(OperationException.class);
        }
        for (int size : new int[] {0, 101}) {
            assertThatThrownBy(() -> factory("https://example.test", "UFRN", size).settings(true))
                    .isInstanceOf(OperationException.class);
        }
        assertThatThrownBy(() -> factory("https://example.test", "UFRN", 1).destination())
                .isInstanceOf(OperationException.class);
        assertThatThrownBy(() -> factory("https://example.test", "UFRN", 1).source())
                .isInstanceOf(OperationException.class);
    }
}
