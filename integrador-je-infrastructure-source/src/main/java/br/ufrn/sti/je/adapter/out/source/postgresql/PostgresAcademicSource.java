package br.ufrn.sti.je.adapter.out.source.postgresql;

import br.ufrn.sti.je.adapter.out.source.jdbc.JdbcAcademicSource;
import br.ufrn.sti.je.adapter.out.source.jdbc.SourceDialect;
import br.ufrn.sti.je.adapter.out.source.jdbc.SourceSettings;

/** Origem PostgreSQL com snapshot consistente e somente leitura. */
public final class PostgresAcademicSource {
    /** Regras usadas na conexão e na extração. */
    public static final SourceDialect DIALECT = new PostgresDialect();

    private PostgresAcademicSource() {}

    /**
     * Cria a origem com as regras PostgreSQL.
     *
     * @param settings conexão e consultas da origem
     * @return origem JDBC preparada
     */
    public static JdbcAcademicSource create(SourceSettings settings) {
        return new JdbcAcademicSource(settings, DIALECT);
    }
}
