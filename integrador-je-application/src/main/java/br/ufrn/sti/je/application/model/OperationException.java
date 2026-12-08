package br.ufrn.sti.je.application.model;

/** Falha operacional com código estável e código de saída do CLI. */
public final class OperationException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final String code;
    private final int exitCode;

    /**
     * Cria uma falha operacional com sua classificação e código de saída.
     *
     * @param code identificador da falha
     * @param message descrição sanitizada para apresentação ao operador
     * @param exitCode código de saída associado
     */
    public OperationException(String code, String message, int exitCode) {
        super(message);
        this.code = code;
        this.exitCode = exitCode;
    }

    /**
     * Identifica a categoria da falha.
     *
     * @return identificador da falha
     */
    public String code() {
        return code;
    }

    /**
     * Informa o código de saída associado à falha.
     *
     * @return código de saída associado
     */
    public int exitCode() {
        return exitCode;
    }
}
