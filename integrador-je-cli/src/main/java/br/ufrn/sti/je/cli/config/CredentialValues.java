package br.ufrn.sti.je.cli.config;

import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;

/**
 * Credenciais lidas como valores literais para uso pelos adaptadores.
 *
 * <p>A representação textual omite todos os valores. Os acessores devem ser usados apenas na
 * composição dos serviços que necessitam das credenciais.
 *
 * @param jeUsername usuário institucional do JE
 * @param jePassword senha do JE
 * @param sourceUsername usuário da origem
 * @param sourcePassword senha da origem
 */
public record CredentialValues(
        String jeUsername, String jePassword, String sourceUsername, String sourcePassword) {
    /**
     * Lê as credenciais disponíveis no ambiente configurado.
     *
     * @param environment fontes de propriedades do Spring em ordem de precedência
     */
    public CredentialValues(ConfigurableEnvironment environment) {
        this(
                value(environment, "integrator.destination.username", "JE_USERNAME"),
                value(environment, "integrator.destination.password", "JE_PASSWORD"),
                value(environment, "spring.datasource.username", "SOURCE_USERNAME"),
                value(environment, "spring.datasource.password", "SOURCE_PASSWORD"));
    }

    private static String value(ConfigurableEnvironment environment, String key, String alias) {
        for (PropertySource<?> source : environment.getPropertySources()) {
            Object raw = source.getProperty(key);
            if (raw != null) {
                String value = raw.toString();
                if (value.equals("${" + alias + ":}")) {
                    for (PropertySource<?> candidate : environment.getPropertySources()) {
                        Object external = candidate.getProperty(alias);
                        if (external != null) {
                            return external.toString();
                        }
                    }
                    return "";
                }
                return value;
            }
        }
        return "";
    }

    @Override
    public String toString() {
        return "CredentialValues[valores omitidos]";
    }
}
