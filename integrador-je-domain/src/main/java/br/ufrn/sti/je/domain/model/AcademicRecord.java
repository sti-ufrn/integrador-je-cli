package br.ufrn.sti.je.domain.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Registro acadêmico destinado a um endpoint do JE.
 *
 * <p>Os campos são identificados pelos nomes do contrato. O mapa é copiado na criação e pode conter
 * valores nulos para campos opcionais. Sua representação textual omite os dados.
 *
 * @param endpoint destino dos campos
 * @param values campos e valores da consulta de origem
 * @param sourceReference referência interna de origem, legível e opcional
 */
public record AcademicRecord(
        Endpoint endpoint, Map<String, Object> values, String sourceReference) {
    public AcademicRecord {
        values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    /** Cria um registro sem referência de origem. */
    public AcademicRecord(Endpoint endpoint, Map<String, Object> values) {
        this(endpoint, values, null);
    }

    /**
     * Retorna o CPF utilizado para relacionar estudantes e matrículas no snapshot.
     *
     * @return representação textual do campo de CPF
     */
    public String studentKey() {
        return String.valueOf(values.get("cpfEstudante"));
    }

    @Override
    public String toString() {
        return "AcademicRecord[" + endpoint + ", dados omitidos]";
    }
}
