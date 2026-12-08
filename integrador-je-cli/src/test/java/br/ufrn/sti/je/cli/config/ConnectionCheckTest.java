package br.ufrn.sti.je.cli.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.Map;
import javax.net.ssl.SSLHandshakeException;
import org.junit.jupiter.api.Test;

class ConnectionCheckTest {
    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    private final PrintStream err = new PrintStream(bytes, true, StandardCharsets.UTF_8);

    @Test
    void classifiesNestedFailuresWithoutExposingMessages() {
        assertThat(
                        ConnectionCheck.reason(new SQLException(new UnknownHostException("secret")))
                                .detail())
                .isEqualTo("falha de DNS.");
        assertThat(ConnectionCheck.reason(new UnresolvedAddressException()).detail())
                .contains("DNS");
        assertThat(ConnectionCheck.reason(new SSLHandshakeException("secret")).detail())
                .contains("TLS");
        assertThat(ConnectionCheck.reason(new SocketTimeoutException()).detail())
                .contains("tempo limite");
        assertThat(ConnectionCheck.reason(new HttpTimeoutException("secret")).detail())
                .contains("tempo limite");
        assertThat(ConnectionCheck.reason(new SQLException("secret", "28P01")).detail())
                .contains("autenticação");
    }

    @Test
    void diagnosticColorsPreserveTheAlignedColumnAndEndBeforeTheMessage() {
        var ok = ConnectionCheck.Result.ok("conectado");
        var failure = ConnectionCheck.Result.TIMEOUT;
        var warning = new ConnectionCheck.Result("HTTP 404", "Swagger não confirmado.", 0);
        var colors = StatusColors.forTerminal(Map.of("TERM", "xterm-256color"), true);
        assertThat(ok.marker(colors)).isEqualTo("\033[32m[OK         ]\033[0m ");
        assertThat(failure.marker(colors)).isEqualTo("\033[38;5;208m[FALHA      ]\033[0m ");
        assertThat(warning.marker(StatusColors.BASIC)).isEqualTo("\033[33m[AVISO      ]\033[0m ");
        assertThat(colors.indicator("NÃO TESTADA", "NÃO TESTADA")).isEqualTo("[NÃO TESTADA]");
        assertThat(ok.marker(StatusColors.forTerminal(Map.of("TERM", "xterm"), false)))
                .isEqualTo("[OK         ] ");
        assertThat(
                        failure.marker(
                                StatusColors.forTerminal(
                                        Map.of("TERM", "linux", "NO_COLOR", "1"), true)))
                .isEqualTo("[FALHA      ] ");
    }

    @Test
    void timeoutDoesNotHideTheOtherResult() {
        var check = new ConnectionCheck(1);
        check.source(
                "jdbc:postgresql://localhost/db",
                () -> {
                    Thread.sleep(5000);
                    return "tarde";
                });
        check.destination("https://user:secret@localhost/");
        assertThat(check.report(err)).isEqualTo(4);
        assertThat(bytes.toString(StandardCharsets.UTF_8))
                .contains("tempo limite", "JE_BASE_URL")
                .doesNotContain("secret", "tarde");
    }

    @Test
    void detectsBasicExtendedAndPlainTerminals() {
        assertThat(StatusColors.forTerminal(Map.of("TERM", "linux"), true))
                .isEqualTo(StatusColors.BASIC);
        assertThat(
                        StatusColors.forTerminal(
                                Map.of("TERM", "xterm", "COLORTERM", "truecolor"), true))
                .isEqualTo(StatusColors.EXTENDED);
        assertThat(StatusColors.forTerminal(Map.of("TERM", "dumb"), true))
                .isEqualTo(StatusColors.PLAIN);
        assertThat(StatusColors.forTerminal(Map.of("TERM", ""), true))
                .isEqualTo(StatusColors.PLAIN);
    }
}
