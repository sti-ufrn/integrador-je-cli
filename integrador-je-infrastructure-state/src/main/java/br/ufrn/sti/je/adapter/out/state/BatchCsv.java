package br.ufrn.sti.je.adapter.out.state;

import br.ufrn.sti.je.application.model.BatchState;
import br.ufrn.sti.je.application.model.RunManifest;
import br.ufrn.sti.je.application.port.out.ExecutionStore;
import br.ufrn.sti.je.domain.model.Endpoint;
import java.util.HashMap;
import java.util.Objects;

/** Índice de registros preparados. A chave pessoal usada na associação fica em memória. */
final class BatchCsv {
    private BatchCsv() {}

    static String render(RunManifest run, ExecutionStore store) {
        var out =
                new StringBuilder(
                        "tipo,lote,posicao,referencia,titular,curso,situacao,tentativas,http\r\n");
        var owners = new HashMap<String, String>();
        for (var batch : run.batches()) {
            if (run.syncState() != null && batch.state() == BatchState.ACCEPTED) {
                continue; // O incremental descarta o conteúdo aceito.
            }
            int position = 0;
            String http =
                    batch.receipts().isEmpty()
                            ? ""
                            : Integer.toString(batch.receipts().getLast().httpStatus());
            for (var row : store.payload(run.id(), batch)) {
                if (batch.endpoint() == Endpoint.STUDENTS) {
                    owners.put(row.studentKey(), row.sourceReference());
                }
                PendingCsv.row(
                        out,
                        batch.endpoint().path(),
                        batch.id(),
                        Integer.toString(++position),
                        row.sourceReference(),
                        owners.get(row.studentKey()),
                        Objects.toString(row.values().get("identificadorCurso"), ""),
                        batch.state().name(),
                        Integer.toString(batch.attempts()),
                        http);
            }
        }
        return out.toString();
    }
}
