package br.ufrn.sti.je.application.model;

import java.util.Map;

/**
 * Contagens da validação local sem identificadores pessoais.
 *
 * @param distinctStudents estudantes com pendência no cadastro e CPF válido, sem repetição
 * @param unidentifiedStudents registros de estudantes sem CPF válido para agrupamento
 * @param sexAndUpdate estudantes identificados com erros tanto no sexo quanto na atualização
 * @param errorsByField ocorrências por consulta e campo
 */
public record ValidationSummary(
        long distinctStudents,
        long unidentifiedStudents,
        long sexAndUpdate,
        Map<String, Long> errorsByField) {
    public ValidationSummary {
        errorsByField = Map.copyOf(errorsByField);
    }
}
