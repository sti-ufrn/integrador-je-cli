package br.ufrn.sti.je.application.model;

/**
 * Contexto associado a uma execução e verificado em operações de recuperação.
 *
 * @param institution identificador institucional
 * @param environment identificação do ambiente
 * @param target origem HTTPS do serviço JE
 * @param contract identificação do contrato adotado
 */
public record RunIdentity(String institution, String environment, String target, String contract) {
    /** Exige tanto o ambiente quanto a origem HTTPS oficial de homologação. */
    public boolean mecHomologation() {
        return "homologation".equals(environment)
                && ("https://hmg-jornadadoestudante.mec.gov.br".equals(target)
                        || "https://hmg-jornadadoestudante.mec.gov.br:443".equals(target));
    }
}
