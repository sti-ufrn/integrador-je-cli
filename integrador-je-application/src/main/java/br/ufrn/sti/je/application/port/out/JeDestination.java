package br.ufrn.sti.je.application.port.out;

import br.ufrn.sti.je.application.model.DeliveryResult;
import br.ufrn.sti.je.domain.model.AcademicRecord;
import br.ufrn.sti.je.domain.model.Endpoint;
import java.util.List;

/** Porta para autenticação e envio dos lotes preparados ao JE. */
public interface JeDestination {
    /** Obtém uma credencial válida para o envio, reutilizando-a quando possível. */
    void authenticate();

    /**
     * Envia um lote de um único endpoint e classifica o resultado observado.
     *
     * <p>Uma resposta inconclusiva exige reconciliação; o chamador não deve presumir que o envio
     * deixou de ser aplicado nem repeti-lo automaticamente.
     *
     * @param endpoint destino do lote
     * @param records registros preparados, limitados a 100 itens
     * @return classificação do lote, status HTTP e ocorrências sanitizadas
     */
    DeliveryResult send(Endpoint endpoint, List<AcademicRecord> records);
}
