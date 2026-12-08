package br.ufrn.sti.je.application.model;

import br.ufrn.sti.je.domain.model.Endpoint;
import java.util.ArrayList;
import java.util.List;

/**
 * Metadados de um lote preparado, sem incluir seus registros.
 *
 * @param id identificador do lote na execução
 * @param endpoint destino dos registros
 * @param count quantidade de registros
 * @param sha256 impressão do conteúdo persistido
 * @param state estado atual
 * @param attempts quantidade de tentativas iniciadas
 * @param receipts resultados disponíveis das tentativas, em ordem
 */
public record BatchDescriptor(
        String id,
        Endpoint endpoint,
        int count,
        String sha256,
        BatchState state,
        int attempts,
        List<Receipt> receipts) {
    public BatchDescriptor {
        receipts = receipts == null ? List.of() : List.copyOf(receipts);
    }

    public BatchDescriptor(
            String id,
            Endpoint endpoint,
            int count,
            String sha256,
            BatchState state,
            int attempts) {
        this(id, endpoint, count, sha256, state, attempts, List.of());
    }

    public BatchDescriptor received(Receipt receipt) {
        var history = new ArrayList<>(receipts);
        history.add(receipt);
        return new BatchDescriptor(id, endpoint, count, sha256, state, attempts, history);
    }

    /** Matrícula pendente sem qualquer tentativa de envio registrada. */
    public boolean untouchedEnrollment() {
        return endpoint == Endpoint.ENROLLMENTS && state == BatchState.PENDING && attempts == 0;
    }

    /**
     * Produz um descritor com o novo estado e conta uma tentativa ao entrar em envio.
     *
     * @param next próximo estado
     * @return novo descritor
     */
    public BatchDescriptor transition(BatchState next) {
        return new BatchDescriptor(
                id,
                endpoint,
                count,
                sha256,
                next,
                attempts + (next == BatchState.IN_FLIGHT ? 1 : 0),
                receipts);
    }
}
