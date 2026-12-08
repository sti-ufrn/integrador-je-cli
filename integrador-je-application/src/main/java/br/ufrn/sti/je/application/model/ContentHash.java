package br.ufrn.sti.je.application.model;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Cálculo de impressões de integridade para consultas e lotes persistidos. */
public final class ContentHash {
    private ContentHash() {}

    /**
     * Calcula a impressão SHA-256 dos bytes fornecidos.
     *
     * @param bytes conteúdo a identificar
     * @return impressão hexadecimal em letras minúsculas
     */
    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 indisponível.", exception);
        }
    }
}
