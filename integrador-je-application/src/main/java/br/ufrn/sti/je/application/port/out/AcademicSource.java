package br.ufrn.sti.je.application.port.out;

import br.ufrn.sti.je.application.model.SourceWindow;
import br.ufrn.sti.je.domain.model.AcademicRecord;
import br.ufrn.sti.je.domain.model.Endpoint;
import java.time.Instant;
import java.util.Map;
import java.util.function.Consumer;

/** Origem de um snapshot acadêmico a ser preparado para envio. */
public interface AcademicSource {
    /**
     * Identifica as consultas usadas para extrair os dados.
     *
     * @return impressões das consultas por destino, para auditoria da execução
     */
    Map<Endpoint, String> fingerprints();

    /**
     * Entrega registros ao consumidor, com estudantes antes de matrículas.
     *
     * <p>As duas consultas compartilham uma transação de leitura consistente. Uma falha deve
     * interromper a extração antes do primeiro envio ao destino.
     *
     * @param sink consumidor dos registros extraídos
     */
    void extract(Consumer<AcademicRecord> sink);

    /**
     * @return se as consultas permitem recuperação incremental
     */
    default boolean incremental() {
        return false;
    }

    /**
     * @return impressão não reversível da identidade da fonte
     */
    default String identity() {
        throw new UnsupportedOperationException("Identidade da origem indisponível.");
    }

    /**
     * @return instante obtido no relógio da fonte
     */
    default Instant currentTime() {
        throw new UnsupportedOperationException("Relógio da origem indisponível.");
    }

    /**
     * Extrai registros com parâmetros de seleção, quando suportado pela origem.
     *
     * @param window limites e referências pendentes
     * @param sink consumidor dos registros extraídos
     */
    default void extract(SourceWindow window, Consumer<AcademicRecord> sink) {
        if (!SourceWindow.full().equals(window)) {
            throw new UnsupportedOperationException("A origem não aceita parâmetros de seleção.");
        }
        extract(sink);
    }

    /**
     * Extrai os vínculos antes dos estudantes para reconstrução de pendências.
     *
     * @param window limites e referências pendentes
     * @param sink consumidor dos registros extraídos
     */
    default void extractEnrollmentsFirst(SourceWindow window, Consumer<AcademicRecord> sink) {
        throw new UnsupportedOperationException("Ordem de extração indisponível.");
    }
}
