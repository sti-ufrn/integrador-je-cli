package br.ufrn.sti.je.cli.config;

import java.util.Map;

/** Cores dos indicadores do diagnóstico de conexões. */
enum StatusColors {
    PLAIN(""),
    BASIC("33"),
    EXTENDED("38;5;208");

    private final String warning;

    StatusColors(String warning) {
        this.warning = warning;
    }

    /** Escolhe a paleta de acordo com o terminal do fluxo de saída. */
    public static StatusColors forTerminal(Map<String, String> env, boolean terminal) {
        String term = env.getOrDefault("TERM", "dumb");
        if (!terminal || term.isBlank() || term.equals("dumb") || env.containsKey("NO_COLOR")) {
            return PLAIN;
        }
        return term.contains("256color") || "truecolor".equals(env.get("COLORTERM"))
                ? EXTENDED
                : BASIC;
    }

    /** Aplica a cor após o alinhamento, somente ao indicador entre colchetes. */
    public String indicator(String label, String status) {
        String text = "[" + label + "]";
        if (this == PLAIN || status.equals("NÃO TESTADA")) {
            return text;
        }
        return "\033[" + (status.equals("OK") ? "32" : warning) + "m" + text + "\033[0m";
    }
}
