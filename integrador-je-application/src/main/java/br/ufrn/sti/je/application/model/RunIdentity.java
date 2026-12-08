package br.ufrn.sti.je.application.model;

import java.util.Locale;
import java.util.ResourceBundle;

/**
 * Contexto associado a uma execução e verificado em operações de recuperação.
 *
 * @param institution identificador institucional
 * @param environment identificação do ambiente
 * @param target origem HTTPS configurada ou texto vazio em uma simulação sem destino
 * @param contract identificação do contrato adotado
 */
public record RunIdentity(String institution, String environment, String target, String contract) {
    private static final String MEC_HOMOLOGATION =
            ResourceBundle.getBundle(
                            RunIdentity.class.getPackageName() + ".MecOrigins", Locale.ROOT)
                    .getString("homologation");

    /** Exige tanto o ambiente quanto a origem HTTPS oficial de homologação. */
    public boolean mecHomologation() {
        return "homologation".equals(environment)
                && (MEC_HOMOLOGATION.equals(target) || (MEC_HOMOLOGATION + ":443").equals(target));
    }
}
