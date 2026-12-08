package br.ufrn.sti.je.application.command;

import br.ufrn.sti.je.application.model.BatchDescriptor;
import br.ufrn.sti.je.application.model.Notice;
import br.ufrn.sti.je.application.model.OperationException;
import br.ufrn.sti.je.application.model.RunManifest;
import br.ufrn.sti.je.application.model.ValidationSummary;
import br.ufrn.sti.je.application.port.out.ExecutionStore;
import br.ufrn.sti.je.domain.model.AcademicRecord;
import br.ufrn.sti.je.domain.model.Endpoint;
import br.ufrn.sti.je.domain.model.ValidationIssue;
import br.ufrn.sti.je.domain.validation.RecordValidator;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class Preparation {
    private final ExecutionStore store;
    private final RecordValidator validator;
    private final String runId;
    private final int batchSize;
    private final boolean incremental;
    private final Map<Endpoint, Set<String>> seen = new EnumMap<>(Endpoint.class);
    private final Map<Endpoint, List<String>> invalid = new EnumMap<>(Endpoint.class);
    private final Map<Endpoint, List<AcademicRecord>> buffers = new EnumMap<>(Endpoint.class);
    private final Map<String, LocalDate> births = new HashMap<>();
    private final Set<String> enrollmentKeys = new HashSet<>();
    private final Map<Endpoint, Long> read = new EnumMap<>(Endpoint.class);
    private final Map<Endpoint, Long> rejected = new EnumMap<>(Endpoint.class);
    private final List<BatchDescriptor> batches = new ArrayList<>();
    private final Map<String, Long> errorsByField = new HashMap<>();
    private final Map<String, Set<String>> studentIssues = new HashMap<>();
    private long unidentifiedStudents;
    private final List<Notice> notices = new ArrayList<>();

    Preparation(ExecutionStore store, RecordValidator validator, String runId, int batchSize) {
        this(store, validator, runId, batchSize, false);
    }

    Preparation(
            ExecutionStore store,
            RecordValidator validator,
            String runId,
            int batchSize,
            boolean incremental) {
        this.store = store;
        this.validator = validator;
        this.runId = runId;
        this.batchSize = batchSize;
        this.incremental = incremental;
        for (Endpoint endpoint : Endpoint.values()) {
            buffers.put(endpoint, new ArrayList<>());
            seen.put(endpoint, new HashSet<>());
            invalid.put(endpoint, new ArrayList<>());
        }
    }

    void accept(AcademicRecord record) {
        validateReference(record);
        long position = read.merge(record.endpoint(), 1L, Long::sum);
        List<ValidationIssue> issues = new ArrayList<>(validator.validate(record));
        if (issues.isEmpty()) {
            validateRelationship(record, issues);
        }
        if (!issues.isEmpty()) {
            recordIssues(record, position, issues);
            return;
        }
        List<AcademicRecord> buffer = buffers.get(record.endpoint());
        buffer.add(record);
        if (buffer.size() == batchSize) {
            flush(record.endpoint());
        }
    }

    void hold(AcademicRecord record, String originalBatch) {
        validateReference(record);
        read.merge(record.endpoint(), 1L, Long::sum);
        notices.add(
                new Notice(
                        record.endpoint().path() + "/referencia-" + record.sourceReference(),
                        "PREVIOUS_UNCONFIRMED",
                        "Registro retido por envio sem confirmação em " + originalBatch + ".",
                        "Consultar o relatório da execução indicada e acompanhar no chamado"
                                + " institucional."));
    }

    private void validateReference(AcademicRecord record) {
        if ((incremental || record.sourceReference() != null)
                && (record.sourceReference() == null
                        || !seen.get(record.endpoint()).add(record.sourceReference()))) {
            throw new OperationException(
                    "SOURCE_REFERENCE",
                    "A referência de origem deve ser única por consulta e é obrigatória no modo"
                            + " incremental.",
                    2);
        }
    }

    private void recordIssues(AcademicRecord record, long position, List<ValidationIssue> issues) {
        rejected.merge(record.endpoint(), 1L, Long::sum);
        if (incremental) {
            invalid.get(record.endpoint()).add(record.sourceReference());
        }
        if (record.endpoint() == Endpoint.STUDENTS) {
            groupStudentIssues(record, issues);
        }
        for (ValidationIssue issue : issues) {
            errorsByField.merge(record.endpoint().path() + "/" + issue.field(), 1L, Long::sum);
            notices.add(
                    new Notice(
                            record.endpoint().path()
                                    + (record.sourceReference() == null
                                            ? "/registro-" + position
                                            : "/referencia-" + record.sourceReference()),
                            issue.code(),
                            "Dado inválido no campo " + issue.field() + ".",
                            "Corrigir a consulta/origem e preparar nova execução.",
                            List.of(issue.field())));
        }
    }

    private void groupStudentIssues(AcademicRecord record, List<ValidationIssue> issues) {
        if (issues.stream()
                .anyMatch(
                        issue ->
                                issue.field().equals("cpfEstudante")
                                        && !issue.code().equals("DUPLICATE_STUDENT"))) {
            unidentifiedStudents++;
            return;
        }
        var fields = studentIssues.computeIfAbsent(record.studentKey(), key -> new HashSet<>());
        issues.forEach(issue -> fields.add(issue.field()));
    }

    Map<Endpoint, List<String>> invalidReferences() {
        return invalid;
    }

    Map<Endpoint, Set<String>> seenReferences() {
        return seen;
    }

    private void validateRelationship(AcademicRecord record, List<ValidationIssue> issues) {
        if (record.endpoint() == Endpoint.STUDENTS) {
            LocalDate birth =
                    LocalDate.parse((String) record.values().get("dataNascimentoEstudante"));
            if (births.putIfAbsent(record.studentKey(), birth) != null) {
                issues.add(new ValidationIssue("cpfEstudante", "DUPLICATE_STUDENT"));
            }
            return;
        }
        LocalDate birth = births.get(record.studentKey());
        if (birth == null) {
            issues.add(new ValidationIssue("cpfEstudante", "STUDENT_NOT_IN_SNAPSHOT"));
        } else {
            issues.addAll(validator.validateDates(record, birth));
        }
        String key = record.studentKey() + "/" + record.values().get("identificadorMatricula");
        if (!enrollmentKeys.add(key)) {
            issues.add(new ValidationIssue("identificadorMatricula", "DUPLICATE_ENROLLMENT"));
        }
    }

    void finish() {
        for (Endpoint endpoint : Endpoint.values()) {
            flush(endpoint);
        }
    }

    private void flush(Endpoint endpoint) {
        List<AcademicRecord> buffer = buffers.get(endpoint);
        if (!buffer.isEmpty()) {
            batches.add(store.prepare(runId, endpoint, batches.size() + 1, List.copyOf(buffer)));
            buffer.clear();
        }
    }

    RunManifest apply(RunManifest manifest, java.time.Instant now) {
        List<BatchDescriptor> ordered =
                batches.stream()
                        .sorted(java.util.Comparator.comparing(BatchDescriptor::endpoint))
                        .toList();
        long both =
                studentIssues.values().stream()
                        .filter(
                                fields ->
                                        fields.contains("sexo")
                                                && fields.contains("dataAtualizacaoCadastro"))
                        .count();
        var summary =
                new ValidationSummary(
                        studentIssues.size(), unidentifiedStudents, both, errorsByField);
        return manifest.preparation(ordered, read, rejected, notices, summary, now);
    }
}
