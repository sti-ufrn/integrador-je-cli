package br.ufrn.sti.je.adapter.out.source.jdbc;

import br.ufrn.sti.je.application.model.OperationException;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Set;

/** Tipos que a extração pode converter sem adivinhar códigos, datas ou fusos. */
final class JdbcColumnTypes {
    private static final Set<Integer> TEXT =
            Set.of(
                    Types.CHAR,
                    Types.VARCHAR,
                    Types.LONGVARCHAR,
                    Types.NCHAR,
                    Types.NVARCHAR,
                    Types.LONGNVARCHAR);
    private static final Set<Integer> INTEGER =
            Set.of(Types.TINYINT, Types.SMALLINT, Types.INTEGER, Types.BIGINT);
    private static final Set<String> CODES =
            Set.of("sexo", "racaCor", "turno", "situacaoVinculo", "resultadoBiopsicossocial");
    private static final Set<String> DATES =
            Set.of("dataNascimentoEstudante", "dataMatricula", "dataSituacaoVinculo");
    private static final Set<String> OPTIONAL_TEXT =
            Set.of("nomeSocialEstudante", "nomeMae", "municipioResidenciaEstudante");

    private JdbcColumnTypes() {}

    static boolean zoned(ResultSetMetaData columns, int index) throws SQLException {
        return columns.getColumnType(index) == Types.TIMESTAMP_WITH_TIMEZONE
                || "timestamptz".equalsIgnoreCase(columns.getColumnTypeName(index));
    }

    // O chamador já conferiu os aliases. Só nomes do contrato aparecem no diagnóstico.
    static void validate(ResultSetMetaData columns) throws SQLException {
        var invalid = new ArrayList<String>();
        for (int index = 1; index <= columns.getColumnCount(); index++) {
            String name = columns.getColumnLabel(index);
            if (!compatible(columns, index, name)) {
                invalid.add(name);
            }
        }
        if (!invalid.isEmpty()) {
            throw new OperationException(
                    "QUERY_TYPES",
                    "Tipos JDBC incompatíveis em " + String.join(", ", invalid) + ".",
                    2);
        }
    }

    private static boolean compatible(ResultSetMetaData columns, int index, String name)
            throws SQLException {
        int type = columns.getColumnType(index);
        if (CODES.contains(name)) {
            return INTEGER.contains(type);
        }
        if (TEXT.contains(type)) {
            return true;
        }
        if ("__source_reference".equals(name)) {
            return true;
        }
        if ("dataAtualizacaoCadastro".equals(name)) {
            return zoned(columns, index);
        }
        return switch (type) {
            case Types.ARRAY -> "tiposDeficiencia".equals(name);
            case Types.DATE -> DATES.contains(name);
            case Types.NULL -> OPTIONAL_TEXT.contains(name);
            default -> false;
        };
    }
}
