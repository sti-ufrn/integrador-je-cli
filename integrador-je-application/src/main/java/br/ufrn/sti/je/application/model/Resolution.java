package br.ufrn.sti.je.application.model;

import java.time.Instant;

/**
 * Registro de uma conferência externa de lote incerto.
 *
 * @param batchId identificador do lote
 * @param sha256 impressão do conteúdo conferido
 * @param decision decisão registrada pelo operador
 * @param operator referência de quem efetuou a conferência
 * @param evidence referência da evidência utilizada
 * @param at instante do registro
 */
public record Resolution(
        String batchId,
        String sha256,
        String decision,
        String operator,
        String evidence,
        Instant at) {}
