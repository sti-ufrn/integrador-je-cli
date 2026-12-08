package br.ufrn.sti.je.adapter.out.je;

import java.net.URI;
import java.time.Duration;

/**
 * Configuração de acesso ao serviço JE. A representação textual omite credenciais.
 *
 * @param baseUrl origem do serviço
 * @param username usuário institucional
 * @param password senha institucional
 * @param userAgent identificação pública do integrador e de sua versão
 * @param tokenValidity validade máxima local do token, limitada a três horas
 * @param timeout prazo de conexão e leitura
 */
public record JeSettings(
        URI baseUrl,
        String username,
        String password,
        String userAgent,
        Duration tokenValidity,
        Duration timeout) {
    public JeSettings {
        validateDurations(tokenValidity, timeout);
    }

    /** Confere os prazos de acesso, inclusive na validação local da configuração. */
    public static void validateDurations(Duration tokenValidity, Duration timeout) {
        if (tokenValidity == null
                || tokenValidity.isNegative()
                || tokenValidity.isZero()
                || tokenValidity.compareTo(Duration.ofHours(3)) > 0
                || timeout == null
                || timeout.isNegative()
                || timeout.isZero()) {
            throw new br.ufrn.sti.je.application.model.OperationException(
                    "JE_CONFIG",
                    "Validade do token deve ser positiva e de até 3 horas; timeout deve ser"
                            + " positivo.",
                    2);
        }
    }

    @Override
    public String toString() {
        return "JeSettings[credenciais omitidas]";
    }
}
