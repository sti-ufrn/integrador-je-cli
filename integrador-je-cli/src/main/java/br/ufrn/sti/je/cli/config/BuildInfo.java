package br.ufrn.sti.je.cli.config;

import java.io.IOException;
import java.util.Properties;

/** Metadados públicos do projeto gravados no executável pelo Maven. */
public final class BuildInfo {
    private static final Properties PROPERTIES = read();

    /** Versão usada no CLI e nos manifestos de execução. */
    public static final String VERSION = PROPERTIES.getProperty("build.version", "desconhecida");

    static final String USER_AGENT = "integrador-je-cli/" + VERSION;

    private BuildInfo() {}

    /**
     * Consulta os dados de apresentação do projeto.
     *
     * @param name nome da propriedade sem o prefixo build
     * @return valor registrado no build
     */
    public static String get(String name) {
        return PROPERTIES.getProperty("build." + name, "indisponível");
    }

    private static Properties read() {
        Properties properties = new Properties();
        try (var input = BuildInfo.class.getResourceAsStream("/META-INF/build-info.properties")) {
            if (input != null) {
                properties.load(input);
            }
        } catch (IOException exception) {
            properties.clear();
        }
        return properties;
    }
}
