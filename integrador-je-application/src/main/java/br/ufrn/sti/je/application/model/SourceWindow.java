package br.ufrn.sti.je.application.model;

import java.time.Instant;
import java.util.List;

/**
 * Limites e referências disponibilizados às consultas de uma extração.
 *
 * @param studentsSince limite inferior dos estudantes, ou nulo para carga inicial
 * @param enrollmentsSince limite inferior das matrículas, ou nulo para carga inicial
 * @param currentCutoff limite superior, ou nulo quando não houver seleção incremental
 * @param pendingStudentIds referências pendentes de estudantes
 * @param pendingEnrollmentIds referências pendentes de matrículas
 */
public record SourceWindow(
        Instant studentsSince,
        Instant enrollmentsSince,
        Instant currentCutoff,
        List<String> pendingStudentIds,
        List<String> pendingEnrollmentIds) {
    public SourceWindow {
        pendingStudentIds = List.copyOf(pendingStudentIds);
        pendingEnrollmentIds = List.copyOf(pendingEnrollmentIds);
    }

    /**
     * @return janela sem restrições para consultas completas
     */
    public static SourceWindow full() {
        return new SourceWindow(null, null, null, List.of(), List.of());
    }
}
