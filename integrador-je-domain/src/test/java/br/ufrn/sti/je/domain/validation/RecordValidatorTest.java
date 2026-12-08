package br.ufrn.sti.je.domain.validation;

import static org.assertj.core.api.Assertions.assertThat;

import br.ufrn.sti.je.domain.model.AcademicRecord;
import br.ufrn.sti.je.domain.model.Endpoint;
import br.ufrn.sti.je.domain.model.ValidationIssue;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RecordValidatorTest {
    private final RecordValidator validator =
            new RecordValidator(Clock.fixed(Instant.parse("2026-10-29T12:00:00Z"), ZoneOffset.UTC));

    static Map<String, Object> student() {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("cpfEstudante", "52998224725");
        values.put("nomeCivilEstudante", "Pessoa Fictícia");
        values.put("racaCor", 0);
        values.put("sexo", 1);
        values.put("tiposDeficiencia", List.of(0));
        values.put("dataAtualizacaoCadastro", "2026-10-29T12:00:00Z");
        values.put("dataNascimentoEstudante", "2000-01-01");
        return values;
    }

    static Map<String, Object> enrollment() {
        return new LinkedHashMap<>(
                Map.ofEntries(
                        Map.entry("cpfEstudante", "52998224725"),
                        Map.entry("identificadorCurso", "123"),
                        Map.entry("identificadorMatricula", "TEST-001"),
                        Map.entry("turno", 1),
                        Map.entry("situacaoVinculo", 2),
                        Map.entry("resultadoBiopsicossocial", 0),
                        Map.entry("dataMatricula", "2020-01-01"),
                        Map.entry("dataSituacaoVinculo", "2026-01-01")));
    }

    @Test
    void acceptsDocumentedStudentWithOmittedOptionalFields() {
        assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, student()))).isEmpty();
    }

    @Test
    void requiresSexAndAcceptsOnlyTheTwoDocumentedCodes() {
        var data = student();
        for (Object valid : new Object[] {0L, 1}) {
            data.put("sexo", valid);
            assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data))).isEmpty();
        }
        for (Object invalid :
                new Object[] {null, -1, 2, "1", 1.2, Long.MIN_VALUE, Long.MAX_VALUE}) {
            data.put("sexo", invalid);
            assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data)))
                    .extracting(ValidationIssue::field)
                    .containsExactly("sexo");
        }
    }

    @Test
    void acceptsCompleteNamesThroughOneHundredCharacters() {
        for (var field : List.of("nomeCivilEstudante", "nomeSocialEstudante", "nomeMae")) {
            var data = student();
            for (int length : List.of(3, 60, 61, 100)) {
                data.put(field, "Á " + "b".repeat(length - 2));
                assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data)))
                        .isEmpty();
            }
            data.put(field, "Á " + "b".repeat(99));
            assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data)))
                    .containsExactly(new ValidationIssue(field, "INVALID_VALUE"));
        }
    }

    @Test
    void acceptsUnicodeNamePartsSeparatedBySingleSpaces() {
        var data = student();
        for (String name :
                List.of("Jose\u0301 da Silva", "- '", "\u0301 A", "𐐀".repeat(98) + " A")) {
            data.put("nomeCivilEstudante", name);
            assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data))).isEmpty();
        }
    }

    @Test
    void rejectsEmptyNamePartsAndOtherSeparators() {
        var data = student();
        for (String name : List.of(" A B", "A B ", "A  B", "A\tB", "A\u00a0B", "A B’C")) {
            data.put("nomeCivilEstudante", name);
            assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data)))
                    .containsExactly(new ValidationIssue("nomeCivilEstudante", "INVALID_VALUE"));
        }
    }

    @Test
    void comparesUpdateInUtcBeforeConvertingToMilliseconds() {
        var data = student();
        String field = "dataAtualizacaoCadastro";
        data.put(field, "2026-10-29T09:00:00.000001-03:00");
        assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data)))
                .containsExactly(new ValidationIssue(field, "FUTURE_UPDATE"));
        data.put(field, "2000-01-01T00:59:59+01:00");
        assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data)))
                .containsExactly(new ValidationIssue(field, "UPDATE_BEFORE_BIRTH"));
        data.put(field, "2000-01-01T01:00:00+01:00");
        assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data))).isEmpty();
    }

    @Test
    void enrollmentIdentifierAcceptsOnlyTheDocumentedCharacters() {
        var data = enrollment();
        String field = "identificadorMatricula";
        data.put(field, "Á9 \"ª°º*'()-,.:/&");
        assertThat(validator.validate(new AcademicRecord(Endpoint.ENROLLMENTS, data))).isEmpty();
        for (String bad : List.of("a@b", "a_b", "a+b", "a\tb")) {
            data.put(field, bad);
            assertThat(validator.validate(new AcademicRecord(Endpoint.ENROLLMENTS, data)))
                    .containsExactly(new ValidationIssue(field, "INVALID_VALUE"));
        }
    }

    @Test
    void rejectsRetiredEnrollmentFields() {
        for (String old :
                List.of("identificadorCampus", "formatoOferta", "resultadoHeteroidentificacao")) {
            var data = enrollment();
            data.put(old, 1);
            assertThat(validator.validate(new AcademicRecord(Endpoint.ENROLLMENTS, data)))
                    .extracting(ValidationIssue::field)
                    .containsExactly("schema");
        }
    }

    @Test
    void requiresDistinctDisabilityCodesAndAnOffsetInTheSourceTimestamp() {
        var data = student();
        data.put("tiposDeficiencia", List.of(2, 2));
        data.put("dataAtualizacaoCadastro", "2026-10-29T12:00:00");
        assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data)))
                .extracting(ValidationIssue::field)
                .contains("tiposDeficiencia", "dataAtualizacaoCadastro");
        data.put("tiposDeficiencia", List.of(2, 3));
        data.put("dataAtualizacaoCadastro", "2026-10-29T09:00:00-03:00");
        assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data))).isEmpty();
    }

    @Test
    void rejectsEmptyDisabilityListAndNonTextSourceTimestamp() {
        var data = student();
        data.put("tiposDeficiencia", List.of());
        data.put("dataAtualizacaoCadastro", 123);
        assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data)))
                .extracting(ValidationIssue::field)
                .contains("tiposDeficiencia", "dataAtualizacaoCadastro");
    }

    @Test
    void acceptsDocumentedEnrollment() {
        assertThat(validator.validate(new AcademicRecord(Endpoint.ENROLLMENTS, enrollment())))
                .isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
        "cpfEstudante,11111111111",
        "cpfEstudante,52998224724",
        "cpfEstudante,123",
        "nomeCivilEstudante,Pessoa",
        "nomeCivilEstudante,Pessoa 123",
        "dataNascimentoEstudante,2027-01-01",
        "dataNascimentoEstudante,1896-10-28",
        "dataNascimentoEstudante,2000-02-30",
        "dataNascimentoEstudante,01/01/2000",
        "dataAtualizacaoCadastro,2026-02-30T00:00:00Z",
        "dataAtualizacaoCadastro,2026-10-29T12:30Z",
        "municipioResidenciaEstudante,0000000",
        "municipioResidenciaEstudante,123"
    })
    void rejectsInvalidStudentFields(String field, String value) {
        var data = student();
        data.put(field, value);
        assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data)))
                .extracting(ValidationIssue::field)
                .contains(field);
    }

    @ParameterizedTest
    @CsvSource({"racaCor,-1", "racaCor,6", "tiposDeficiencia,-1", "tiposDeficiencia,13"})
    void rejectsCodesOutsideTheDomain(String field, int value) {
        var data = student();
        data.put(field, field.equals("tiposDeficiencia") ? List.of(value) : value);
        assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data)))
                .extracting(ValidationIssue::field)
                .contains(field);
    }

    @Test
    void rejectsMissingRequiredFieldsAndUnknownFields() {
        assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, Map.of("extra", "x"))))
                .extracting(ValidationIssue::field)
                .contains(
                        "schema",
                        "cpfEstudante",
                        "nomeCivilEstudante",
                        "racaCor",
                        "tiposDeficiencia",
                        "dataAtualizacaoCadastro",
                        "dataNascimentoEstudante");
    }

    @Test
    void rejectsWrongScalarTypesWithoutCoercion() {
        var data = student();
        data.put("racaCor", "1");
        data.put("tiposDeficiencia", 1.5);
        data.put("cpfEstudante", 52998224725L);
        assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data)))
                .extracting(ValidationIssue::field)
                .contains("racaCor", "tiposDeficiencia", "cpfEstudante");
    }

    @Test
    void acceptsOptionalNullAndNamesWithAccentsHyphenAndApostrophe() {
        var data = student();
        data.put("nomeSocialEstudante", "Maria D'Ávila");
        data.put("nomeMae", null);
        data.put("nomeCivilEstudante", "Ana-Maria Silva");
        data.put("municipioResidenciaEstudante", "2408102");
        assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data))).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
        "identificadorCurso,123456789",
        "dataMatricula,1899-12-31",
        "dataMatricula,2027-01-01",
        "dataSituacaoVinculo,2026-10-30"
    })
    void rejectsInvalidEnrollment(String field, String value) {
        var data = enrollment();
        data.put(field, value);
        assertThat(validator.validate(new AcademicRecord(Endpoint.ENROLLMENTS, data)))
                .extracting(ValidationIssue::field)
                .contains(field);
    }

    @Test
    void enforcesConservativeBirthDateComparison() {
        var data = enrollment();
        data.put("dataMatricula", "2000-01-01");
        data.put("dataSituacaoVinculo", "1999-12-31");
        assertThat(
                        validator.validateDates(
                                new AcademicRecord(Endpoint.ENROLLMENTS, data),
                                LocalDate.of(2000, 1, 1)))
                .extracting(ValidationIssue::field)
                .containsExactly("dataMatricula", "dataSituacaoVinculo");
    }

    @Test
    void doesNotExposePersonalDataInToString() {
        assertThat(new AcademicRecord(Endpoint.STUDENTS, student()).toString())
                .doesNotContain("52998224725", "Pessoa Fictícia");
    }

    @Test
    void validatesScalarBoundaryTypesAndSizes() {
        for (Object bad : new Object[] {1, "", "A", "A ".repeat(31)}) {
            var data = student();
            data.put("nomeCivilEstudante", bad);
            assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data)))
                    .extracting(ValidationIssue::field)
                    .contains("nomeCivilEstudante");
        }
        for (Object bad : new Object[] {1, "", "/", ":", "123456789"}) {
            var data = enrollment();
            data.put("identificadorCurso", bad);
            assertThat(validator.validate(new AcademicRecord(Endpoint.ENROLLMENTS, data)))
                    .extracting(ValidationIssue::field)
                    .contains("identificadorCurso");
        }
        for (Object bad : new Object[] {1, " ", "x".repeat(25), "x\ny"}) {
            var data = enrollment();
            data.put("identificadorMatricula", bad);
            assertThat(validator.validate(new AcademicRecord(Endpoint.ENROLLMENTS, data)))
                    .extracting(ValidationIssue::field)
                    .contains("identificadorMatricula");
        }
        for (Object value : new Object[] {0, 0L, (short) 0, (byte) 0}) {
            var data = student();
            data.put("racaCor", value);
            assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data))).isEmpty();
        }
        var data = student();
        data.put("dataNascimentoEstudante", LocalDate.of(2000, 1, 1));
        assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data)))
                .extracting(ValidationIssue::field)
                .contains("dataNascimentoEstudante");
    }

    @Test
    void exactLimitsRemainValidAndCheckDigitZeroIsAccepted() {
        var data = student();
        data.put("nomeCivilEstudante", "A " + "b".repeat(58));
        data.put("dataNascimentoEstudante", "1896-10-29");
        data.put("racaCor", 5);
        data.put("tiposDeficiencia", List.of(12));
        data.put("cpfEstudante", "12345678909");
        assertThat(validator.validate(new AcademicRecord(Endpoint.STUDENTS, data))).isEmpty();
        var enrollment = enrollment();
        enrollment.put("identificadorCurso", "00000001");
        enrollment.put("identificadorMatricula", "x".repeat(24));
        enrollment.put("dataMatricula", "1900-01-01");
        enrollment.put("dataSituacaoVinculo", "2026-10-29");
        enrollment.put("turno", 4);
        enrollment.put("situacaoVinculo", 7);
        enrollment.put("resultadoBiopsicossocial", 2);
        assertThat(validator.validate(new AcademicRecord(Endpoint.ENROLLMENTS, enrollment)))
                .isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
        "turno,-1",
        "turno,5",
        "situacaoVinculo,1",
        "situacaoVinculo,8",
        "resultadoBiopsicossocial,-1",
        "resultadoBiopsicossocial,3"
    })
    void rejectsEnrollmentCodesOutsideDocumentedRanges(String field, int value) {
        var data = enrollment();
        data.put(field, value);
        assertThat(validator.validate(new AcademicRecord(Endpoint.ENROLLMENTS, data)))
                .extracting(ValidationIssue::field)
                .contains(field);
    }
}
