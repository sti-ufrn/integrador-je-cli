package br.ufrn.sti.je.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufrn.sti.je.application.model.DeliveryOptions;
import br.ufrn.sti.je.application.model.OperationException;
import br.ufrn.sti.je.application.model.RunIdentity;
import org.junit.jupiter.api.Test;

class DeliveryOptionsTest {
    private final RunIdentity mec =
            new RunIdentity(
                    "teste", "homologation", "https://hmg-jornadadoestudante.mec.gov.br", "v1");

    @Test
    void onlyTheOfficialOriginAndEnvironmentEnableHomologation() {
        assertThat(
                        new RunIdentity("teste", "homologation", mec.target() + ":443", "v1")
                                .mecHomologation())
                .isTrue();
        for (String other :
                new String[] {
                    "",
                    "https://example.test",
                    mec.target() + ":8443",
                    mec.target() + ".example.test"
                }) {
            assertThat(new RunIdentity("teste", "homologation", other, "v1").mecHomologation())
                    .isFalse();
        }
        assertThat(new RunIdentity("teste", "production", mec.target(), "v1").mecHomologation())
                .isFalse();
    }

    @Test
    void validatesBoundsAndPreservesDefaults() {
        assertThat(DeliveryOptions.parse("1", null, mec)).isEqualTo(new DeliveryOptions(1, 1000));
        assertThat(DeliveryOptions.parse("100", "0s", mec)).isEqualTo(new DeliveryOptions(100, 0));
        assertThat(DeliveryOptions.parse("10", "250ms", mec))
                .isEqualTo(new DeliveryOptions(10, 250));
        for (String n : new String[] {"0", "101", "-1", "x", ""}) {
            assertThatThrownBy(() -> DeliveryOptions.parse(n, "1s", mec))
                    .isInstanceOf(OperationException.class);
        }
        for (String delay :
                new String[] {
                    "1", "-1ms", "1.2s", "86401s", "99999999ms", "99999999999999999s", ""
                }) {
            assertThatThrownBy(() -> DeliveryOptions.parse("1", delay, mec))
                    .isInstanceOf(OperationException.class);
        }
        assertThatThrownBy(() -> new DeliveryOptions(1, -1)).isInstanceOf(OperationException.class);
    }
}
