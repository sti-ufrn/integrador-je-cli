package br.ufrn.sti.je.adapter.out.state;

import br.ufrn.sti.je.application.model.BatchDescriptor;
import br.ufrn.sti.je.application.model.BatchState;
import br.ufrn.sti.je.application.model.FieldError;
import br.ufrn.sti.je.application.model.Notice;
import br.ufrn.sti.je.application.model.RunManifest;
import br.ufrn.sti.je.application.port.out.ExecutionStore;
import br.ufrn.sti.je.domain.model.AcademicRecord;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Relatório derivado. Nunca copia valores dos campos nem o corpo da resposta HTTP. */
final class PendingCsv {
    private PendingCsv() {}

    static String render(RunManifest run, ExecutionStore store) {
        var out =
                new StringBuilder(
                        "tipo,escopo,situacao,lote,posicao,referencia,codigo,campos,posicao_erro,motivo\r\n");
        var latest = notices(run, out);
        for (var batch : run.batches()) {
            switch (batch.state()) {
                case REJECTED, UNCERTAIN, IN_FLIGHT, BLOCKED ->
                        batchRows(out, store, run.id(), batch, latest.get(batch.id()));
                default -> {
                    /* Um lote apenas preparado não indica erro de dados. */
                }
            }
        }
        return out.toString();
    }

    private static Map<String, Notice> notices(RunManifest run, StringBuilder out) {
        var latest = new HashMap<String, Notice>();
        for (var notice : run.notices()) {
            String[] parts = notice.reference().split("/", 2);
            if (parts.length == 1) {
                latest.put(notice.reference(), notice);
            } else if (parts[0].equals("estudantes") || parts[0].equals("matriculas")) {
                local(out, parts, notice);
            }
        }
        return latest;
    }

    private static void local(StringBuilder out, String[] parts, Notice notice) {
        String value = parts[1].substring(parts[1].indexOf('-') + 1);
        boolean hasRef = parts[1].startsWith("referencia-");
        row(
                out,
                parts[0],
                "registro",
                notice.code().equals("PREVIOUS_UNCONFIRMED")
                        ? "sem_confirmacao_anterior"
                        : "pendencia_local",
                "",
                hasRef ? "" : value,
                hasRef ? value : "",
                notice.code(),
                String.join("|", notice.fields()),
                "",
                notice.message());
    }

    private static void batchRows(
            StringBuilder out,
            ExecutionStore store,
            String runId,
            BatchDescriptor batch,
            Notice notice) {
        boolean blocked = batch.state() == BatchState.BLOCKED;
        String status =
                switch (batch.state()) {
                    case BLOCKED -> "aguarda_estudante";
                    case REJECTED -> "lote_rejeitado";
                    default -> "sem_confirmacao";
                };
        String code = blocked ? "STUDENT_NOT_ACCEPTED" : batch.state().name();
        if (notice != null && !blocked && batch.state() != BatchState.IN_FLIGHT) {
            code = notice.code();
        }
        records(out, store.payload(runId, batch), batch, status, code, errors(batch, notice));
    }

    private static List<FieldError> errors(BatchDescriptor batch, Notice notice) {
        if (batch.state() == BatchState.UNCERTAIN) {
            return List.of(new FieldError(null, "", "", null));
        }
        if (batch.state() != BatchState.REJECTED) {
            return List.of();
        }
        if (!batch.receipts().isEmpty()) {
            return batch.receipts().getLast().errors();
        }
        // Manifestos anteriores guardavam apenas a indicação de campos para o lote.
        return notice == null
                ? List.of()
                : notice.fields().stream()
                        .map(field -> new FieldError(null, field, "motivo não registrado", null))
                        .toList();
    }

    private static void records(
            StringBuilder out,
            List<AcademicRecord> rows,
            BatchDescriptor batch,
            String status,
            String code,
            List<FieldError> errors) {
        boolean blocked = batch.state() == BatchState.BLOCKED;
        var unassigned = errors.stream().filter(e -> e.position() == null).toList();
        int position = 0;
        for (var item : rows) {
            int number = ++position;
            var specific =
                    errors.stream()
                            .filter(e -> Integer.valueOf(number).equals(e.position()))
                            .toList();
            var relevant = specific.isEmpty() ? unassigned : specific;
            row(
                    out,
                    batch.endpoint().path(),
                    blocked || !specific.isEmpty() ? "registro" : "lote",
                    status,
                    batch.id(),
                    Integer.toString(position),
                    item.sourceReference(),
                    code,
                    String.join("|", relevant.stream().map(e -> e.field()).toList()),
                    relevant.isEmpty() ? "" : relevant.getFirst().location(),
                    String.join("|", relevant.stream().map(e -> e.reason()).toList()));
        }
    }

    static void row(StringBuilder out, String... columns) {
        for (int i = 0; i < columns.length; i++) {
            if (i > 0) {
                out.append(',');
            }
            String value = columns[i] == null ? "" : columns[i];
            out.append('"');
            String trimmed = value.stripLeading();
            if (!trimmed.isEmpty() && "=+-@＝＋－＠".indexOf(trimmed.charAt(0)) >= 0) {
                out.append('\'');
            }
            out.append(value.replace("\"", "\"\"")).append('"');
        }
        out.append("\r\n");
    }
}
