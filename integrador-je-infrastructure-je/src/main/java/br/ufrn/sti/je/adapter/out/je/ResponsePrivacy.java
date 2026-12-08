package br.ufrn.sti.je.adapter.out.je;

import br.ufrn.sti.je.domain.model.AcademicRecord;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** Remove segredos antes de a resposta sair do adaptador HTTP. */
final class ResponsePrivacy {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String MASK = "[omitido]";
    private static final String KEY =
            "(?:[\\w-]{0,32}(?:token|senha|password|username|secret)|pass|usu[aá]rio|user|authorization|credentials|api[_-]?key|cookie)";
    private static final Pattern NAMED =
            Pattern.compile(
                    "(?i)(\\b"
                            + KEY
                            + "[\"']?\\s*[:=]\\s*)(?:\"(?:[^\"\\\\]++|\\\\.)*+\"|'[^']*'|[^\\s,;&<>}]+)");
    private static final Pattern AUTH =
            Pattern.compile("(?i)\\b(?:Bearer|Basic)\\s+[^\\s\"',;<>]+");
    private static final Pattern JWT = Pattern.compile("\\beyJ[\\w-]+\\.[\\w-]+\\.[\\w-]*");
    private static final Pattern STRING = Pattern.compile("\"(?:[^\"\\\\]++|\\\\.)*+\"");
    private static final Pattern CONTAINER =
            Pattern.compile("(?i)\\b" + KEY + "[\"']?\\s*[:=]\\s*(?=[{\\[])");
    private static final Pattern DELIMITER = Pattern.compile(STRING.pattern() + "|[{}\\[\\]]");
    private final List<String> secrets;

    ResponsePrivacy(JeSettings settings, String token) {
        secrets =
                Stream.of(settings.username(), settings.password(), token)
                        .filter(value -> value != null && !value.isBlank())
                        .flatMap(
                                value ->
                                        Stream.of(
                                                value,
                                                URLEncoder.encode(value, StandardCharsets.UTF_8)))
                        .distinct()
                        .sorted(Comparator.comparingInt(String::length).reversed())
                        .toList();
    }

    String body(String text) {
        // Inspecionar strings JSON decodificadas sem reformatar o restante do documento.
        String normalized =
                STRING.matcher(text)
                        .replaceAll(match -> Matcher.quoteReplacement(safeString(match.group())));
        return clean(normalized);
    }

    private String safeString(String literal) {
        if (!literal.contains("\\")) {
            return literal;
        }
        try {
            String decoded = JSON.readValue(literal, String.class);
            String safe = clean(decoded);
            return safe.equals(decoded) && !decoded.matches("(?i)" + KEY)
                    ? literal
                    : JSON.writeValueAsString(safe);
        } catch (JacksonException invalid) {
            return literal;
        }
    }

    private static String containers(String text) {
        var match = CONTAINER.matcher(text);
        var out = new StringBuilder();
        int from = 0;
        while (match.find(from)) {
            out.append(text, from, match.end()).append("\"").append(MASK).append("\"");
            from = endOfValue(text, match.end());
        }
        return from == 0 ? text : out.append(text, from, text.length()).toString();
    }

    private static int endOfValue(String text, int start) {
        var tokens = DELIMITER.matcher(text).region(start, text.length());
        int depth = 0;
        while (tokens.find()) {
            char first = text.charAt(tokens.start());
            if (first == '{' || first == '[') {
                depth++;
            } else if (first != '"' && --depth == 0) {
                return tokens.end();
            }
        }
        return text.length();
    }

    private String clean(String text) {
        String result = AUTH.matcher(containers(text)).replaceAll(MASK);
        result = NAMED.matcher(result).replaceAll("$1\"" + MASK + "\"");
        result = JWT.matcher(result).replaceAll(MASK);
        for (String secret : secrets) {
            result = result.replace(secret, MASK);
        }
        return result;
    }

    String reason(String text, List<AcademicRecord> rows) {
        String safe = body(text).replaceAll("\\d{3}\\.?\\d{3}\\.?\\d{3}-?\\d{2}", MASK);
        for (var row : rows) {
            for (String field :
                    List.of(
                            "nomeCivilEstudante",
                            "nomeSocialEstudante",
                            "nomeMae",
                            "identificadorMatricula",
                            "dataNascimentoEstudante")) {
                Object value = row.values().get(field);
                if (value != null && !value.toString().isBlank()) {
                    safe = safe.replace(value.toString(), MASK);
                }
            }
        }
        return safe.replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]", " ").strip();
    }
}
