package br.ufrn.sti.je.adapter.out.je;

import br.ufrn.sti.je.application.model.FieldError;
import br.ufrn.sti.je.domain.model.AcademicRecord;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Somente uma lista de mapas de erros do contrato confirma rejeição integral. */
final class ValidationResponse {
    private static final JsonMapper JSON =
            JsonMapper.builder()
                    .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
                    .build();

    private ValidationResponse() {}

    static List<FieldError> read(
            byte[] body, List<AcademicRecord> records, ResponsePrivacy privacy) {
        try {
            var array = JSON.readTree(body);
            if (array == null || !array.isArray() || array.size() > records.size()) {
                return List.of();
            }
            var errors = new ArrayList<FieldError>();
            for (int i = 0; i < array.size(); i++) {
                Integer position = array.size() == records.size() ? i + 1 : null;
                if (!collect(array.get(i), records, position, privacy, errors)) {
                    return List.of();
                }
            }
            return errors;
        } catch (JacksonException invalid) {
            return List.of();
        }
    }

    private static boolean placeholder(JsonNode item) {
        return item.isNull()
                || (item.isArray() && item.isEmpty())
                || (item.isString() && item.asString().isBlank());
    }

    private static boolean collect(
            JsonNode item,
            List<AcademicRecord> records,
            Integer position,
            ResponsePrivacy privacy,
            List<FieldError> errors) {
        if (!item.isObject()) {
            return placeholder(item);
        }
        String reference = position == null ? null : records.get(position - 1).sourceReference();
        for (var pair : item.properties()) {
            var reason = pair.getValue();
            String field = pair.getKey();
            if (!records.getFirst().endpoint().fields().contains(field)
                    || !reason.isString()
                    || reason.asString().isBlank()) {
                return false;
            }
            errors.add(
                    new FieldError(
                            position,
                            field,
                            privacy.reason(reason.asString(), records),
                            reference));
        }
        return true;
    }
}
