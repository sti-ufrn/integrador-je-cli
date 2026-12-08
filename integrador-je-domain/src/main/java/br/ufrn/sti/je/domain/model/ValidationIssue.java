package br.ufrn.sti.je.domain.model;

/**
 * Ocorrência de validação identificada sem incluir o valor do campo.
 *
 * @param field nome do campo ou do grupo afetado
 * @param code código estável da regra violada
 */
public record ValidationIssue(String field, String code) {}
