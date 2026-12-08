package br.ufrn.sti.je.cli;

import br.ufrn.sti.je.application.model.OperationException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

final class EnvFile {
    private EnvFile() {}

    static Map<String, Object> load(Path path, Map<String, String> environment) {
        Map<String, Object> values = new LinkedHashMap<>();
        try {
            if (Files.exists(path)) {
                for (String line : Files.readAllLines(path)) {
                    addEntry(values, line);
                }
            }
        } catch (IOException exception) {
            throw invalid();
        }
        values.putAll(environment);
        return values;
    }

    private static void addEntry(Map<String, Object> values, String line) {
        String entry = line.trim();
        if (entry.isEmpty() || entry.startsWith("#")) {
            return;
        }
        int separator = entry.indexOf('=');
        if (separator < 1 || !entry.substring(0, separator).matches("[A-Z][A-Z0-9_]*")) {
            throw invalid();
        }
        String value = unquote(entry.substring(separator + 1).trim());
        if (values.putIfAbsent(entry.substring(0, separator), value) != null) {
            throw invalid();
        }
    }

    private static String unquote(String value) {
        if (!value.startsWith("\"") && !value.startsWith("'")) {
            return value;
        }
        if (value.length() < 2 || value.charAt(value.length() - 1) != value.charAt(0)) {
            throw invalid();
        }
        return value.substring(1, value.length() - 1);
    }

    private static OperationException invalid() {
        return new OperationException(
                "ENV_FILE",
                "Arquivo .env inválido ou inacessível; revise a configuração sem compartilhar seus"
                        + " valores.",
                2);
    }
}
