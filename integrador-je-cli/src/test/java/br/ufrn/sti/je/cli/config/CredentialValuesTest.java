package br.ufrn.sti.je.cli.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.env.MockEnvironment;

class CredentialValuesTest {
    @Test
    void keepsPlaceholderSyntaxLiteralAndNeverRendersSecrets() {
        var environment = new MockEnvironment();
        environment
                .getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "external",
                                Map.of(
                                        "JE_USERNAME",
                                        "operator",
                                        "JE_PASSWORD",
                                        "literal${HOME}#value",
                                        "SOURCE_USERNAME",
                                        "reader",
                                        "SOURCE_PASSWORD",
                                        "$(not-a-command)")));
        environment
                .getPropertySources()
                .addLast(
                        new MapPropertySource(
                                "configuration",
                                Map.of(
                                        "integrator.destination.username", "${JE_USERNAME:}",
                                        "integrator.destination.password", "${JE_PASSWORD:}",
                                        "spring.datasource.username", "${SOURCE_USERNAME:}",
                                        "spring.datasource.password", "${SOURCE_PASSWORD:}")));
        var values = new CredentialValues(environment);
        assertThat(values.jePassword()).isEqualTo("literal${HOME}#value");
        assertThat(values.sourcePassword()).isEqualTo("$(not-a-command)");
        assertThat(values.toString())
                .doesNotContain("literal", "operator", "reader", "not-a-command");
    }
}
