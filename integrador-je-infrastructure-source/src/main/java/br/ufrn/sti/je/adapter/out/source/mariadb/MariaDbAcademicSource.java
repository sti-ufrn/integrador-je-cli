package br.ufrn.sti.je.adapter.out.source.mariadb;

import br.ufrn.sti.je.adapter.out.source.jdbc.JdbcAcademicSource;
import br.ufrn.sti.je.adapter.out.source.jdbc.SourceDialect;
import br.ufrn.sti.je.adapter.out.source.jdbc.SourceSettings;

/** Origem MariaDB com snapshot consistente e somente leitura. */
public final class MariaDbAcademicSource {
    /** Regras usadas na conexão e na extração. */
    public static final SourceDialect DIALECT = new MariaDbDialect();

    private MariaDbAcademicSource() {}

    /**
     * Cria a origem com as regras MariaDB.
     *
     * @param settings conexão e consultas da origem
     * @return origem JDBC preparada
     */
    public static JdbcAcademicSource create(SourceSettings settings) {
        return new JdbcAcademicSource(settings, DIALECT);
    }
}
