package br.ufrn.sti.je.domain.model;

import java.util.List;

/** Destinos suportados e nomes dos campos esperados nas respectivas consultas. */
public enum Endpoint {
    /** Cadastro de estudantes. */
    STUDENTS(
            "estudantes",
            List.of(
                    "cpfEstudante",
                    "nomeCivilEstudante",
                    "nomeSocialEstudante",
                    "nomeMae",
                    "municipioResidenciaEstudante",
                    "racaCor",
                    "sexo",
                    "tiposDeficiencia",
                    "dataAtualizacaoCadastro",
                    "dataNascimentoEstudante")),
    /** Cadastro de matrículas. */
    ENROLLMENTS(
            "matriculas",
            List.of(
                    "cpfEstudante",
                    "identificadorCurso",
                    "identificadorMatricula",
                    "turno",
                    "situacaoVinculo",
                    "resultadoBiopsicossocial",
                    "dataMatricula",
                    "dataSituacaoVinculo"));

    private final String path;
    private final List<String> fields;

    Endpoint(String path, List<String> fields) {
        this.path = path;
        this.fields = List.copyOf(fields);
    }

    /**
     * Informa o caminho usado para enviar ao destino.
     *
     * @return segmento do caminho de recebimento no JE
     */
    public String path() {
        return path;
    }

    /**
     * Informa os campos previstos para os registros do destino.
     *
     * @return nomes dos campos, na ordem adotada pelo contrato local
     */
    public List<String> fields() {
        return fields;
    }
}
