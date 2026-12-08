package br.ufrn.sti.je.domain.validation;

import br.ufrn.sti.je.domain.model.AcademicRecord;
import br.ufrn.sti.je.domain.model.ValidationIssue;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Valida formato e limites locais do contrato, sem consultar a origem nem o JE. */
public final class RecordValidator {
    private static final Set<String> OPTIONAL =
            Set.of("nomeSocialEstudante", "nomeMae", "municipioResidenciaEstudante");
    private static final Pattern NAME_PART = Pattern.compile("[\\p{L}\\p{M}'-]+");
    private static final Pattern ENROLLMENT_ID =
            Pattern.compile("[\\p{L}0-9 \"ª°º*'(),.:/&-]{1,24}");
    private static final Pattern TIMESTAMP =
            Pattern.compile(
                    "\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d(?:\\.\\d{1,9})?(?:Z|[+-]\\d\\d:\\d\\d)");
    private static final String UPDATE = "dataAtualizacaoCadastro";
    private final Clock clock;

    /**
     * Cria o validador com o relógio informado.
     *
     * @param clock relógio utilizado nas regras de data
     */
    public RecordValidator(Clock clock) {
        this.clock = clock;
    }

    /**
     * Valida os campos e os tipos de um registro.
     *
     * @param record registro extraído da origem
     * @return ocorrências encontradas, ou lista vazia se os campos forem válidos
     */
    public List<ValidationIssue> validate(AcademicRecord record) {
        List<ValidationIssue> issues = new ArrayList<>();
        record.values().keySet().stream()
                .filter(field -> !record.endpoint().fields().contains(field))
                .forEach(field -> issues.add(new ValidationIssue("schema", "UNKNOWN_FIELD")));
        for (String field : record.endpoint().fields()) {
            Object value = record.values().get(field);
            if (value == null) {
                if (!OPTIONAL.contains(field)) {
                    issues.add(new ValidationIssue(field, "REQUIRED"));
                }
            } else if (UPDATE.equals(field)) {
                validateUpdate(value, record.values().get("dataNascimentoEstudante"), issues);
            } else if (!valid(field, value)) {
                issues.add(new ValidationIssue(field, "INVALID_VALUE"));
            }
        }
        return List.copyOf(issues);
    }

    /**
     * Compara as datas de uma matrícula com o nascimento do estudante relacionado.
     *
     * @param record matrícula a validar
     * @param birth data de nascimento do estudante
     * @return ocorrências nas datas presentes e interpretáveis
     */
    public List<ValidationIssue> validateDates(AcademicRecord record, LocalDate birth) {
        List<ValidationIssue> issues = new ArrayList<>();
        for (String field : List.of("dataMatricula", "dataSituacaoVinculo")) {
            LocalDate date = date(record.values().get(field));
            if (date != null && !date.isAfter(birth)) {
                issues.add(new ValidationIssue(field, "DATE_NOT_AFTER_BIRTH"));
            }
        }
        return List.copyOf(issues);
    }

    // Tabela explícita do contrato, sem fluxo aninhado. Responsável: manutenção do integrador.
    // Cada alternativa é verificada pelos testes de contrato/relatório.
    @SuppressWarnings("PMD.CyclomaticComplexity")
    private boolean valid(String field, Object value) {
        return switch (field) {
            case "cpfEstudante" -> value instanceof String text && validCpf(text);
            case "nomeCivilEstudante", "nomeSocialEstudante", "nomeMae" -> validName(value);
            case "municipioResidenciaEstudante" -> digits(value, 7, 7) && !"0000000".equals(value);
            case "identificadorCurso" -> digits(value, 1, 8);
            case "identificadorMatricula" ->
                    value instanceof String text
                            && !text.isBlank()
                            && ENROLLMENT_ID.matcher(text).matches();
            case "sexo" -> code(value, 0, 1);
            case "racaCor" -> code(value, 0, 5);
            case "tiposDeficiencia" -> disabilityCodes(value);
            case "turno" -> code(value, 0, 4);
            case "situacaoVinculo" -> code(value, 2, 7);
            case "resultadoBiopsicossocial" -> code(value, 0, 2);
            case "dataNascimentoEstudante", "dataMatricula", "dataSituacaoVinculo" ->
                    validDate(field, value);
            default -> false;
        };
    }

    private static boolean validName(Object value) {
        if (!(value instanceof String text)
                || text.length() < 3
                || text.codePointCount(0, text.length()) > 100) {
            return false;
        }
        String[] parts = text.split(" ", -1);
        return parts.length >= 2 && Arrays.stream(parts).allMatch(NAME_PART.asMatchPredicate());
    }

    private static boolean digits(Object value, int min, int max) {
        return value instanceof String text
                && text.length() >= min
                && text.length() <= max
                && text.chars().allMatch(c -> c >= '0' && c <= '9');
    }

    private static boolean code(Object value, int min, int max) {
        if (!(value instanceof Integer
                || value instanceof Long
                || value instanceof Short
                || value instanceof Byte)) {
            return false;
        }
        long number = ((Number) value).longValue();
        return number >= min && number <= max;
    }

    private static boolean disabilityCodes(Object value) {
        if (!(value instanceof List<?> values) || values.isEmpty()) {
            return false;
        }
        return values.stream().allMatch(item -> code(item, 0, 12))
                && new java.util.HashSet<>(values).size() == values.size();
    }

    private void validateUpdate(Object value, Object birthValue, List<ValidationIssue> issues) {
        if (!(value instanceof String text) || !TIMESTAMP.matcher(text).matches()) {
            issues.add(new ValidationIssue(UPDATE, "INVALID_VALUE"));
            return;
        }
        try {
            var instant = OffsetDateTime.parse(text).toInstant();
            LocalDate birth = date(birthValue);
            if (instant.isAfter(clock.instant())) {
                issues.add(new ValidationIssue(UPDATE, "FUTURE_UPDATE"));
            } else if (birth != null
                    && instant.atOffset(ZoneOffset.UTC).toLocalDate().isBefore(birth)) {
                issues.add(new ValidationIssue(UPDATE, "UPDATE_BEFORE_BIRTH"));
            }
        } catch (DateTimeParseException invalid) {
            issues.add(new ValidationIssue(UPDATE, "INVALID_VALUE"));
        }
    }

    private boolean validDate(String field, Object value) {
        LocalDate date = date(value);
        LocalDate today = LocalDate.now(clock);
        if (date == null || date.isAfter(today)) {
            return false;
        }
        return switch (field) {
            case "dataNascimentoEstudante" -> !date.isBefore(today.minusYears(130));
            case "dataMatricula" -> date.getYear() >= 1900;
            default -> true;
        };
    }

    private static LocalDate date(Object value) {
        if (!(value instanceof String text) || !text.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            return null;
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException exception) {
            return null;
        }
    }

    static boolean validCpf(String text) {
        if (!digits(text, 11, 11) || text.chars().distinct().count() == 1) {
            return false;
        }
        for (int size = 9; size <= 10; size++) {
            int sum = 0;
            for (int index = 0; index < size; index++) {
                sum += (text.charAt(index) - '0') * (size + 1 - index);
            }
            int digit = 11 - sum % 11;
            if (digit >= 10) {
                digit = 0;
            }
            if (digit != text.charAt(size) - '0') {
                return false;
            }
        }
        return true;
    }
}
