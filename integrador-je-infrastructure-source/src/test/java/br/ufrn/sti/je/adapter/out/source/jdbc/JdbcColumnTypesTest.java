package br.ufrn.sti.je.adapter.out.source.jdbc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.ufrn.sti.je.application.model.OperationException;
import java.sql.SQLException;
import java.sql.Types;
import javax.sql.rowset.RowSetMetaDataImpl;
import org.junit.jupiter.api.Test;

class JdbcColumnTypesTest {
    private static void check(String name, int type) throws SQLException {
        var columns = new RowSetMetaDataImpl();
        columns.setColumnCount(1);
        columns.setColumnLabel(1, name);
        columns.setColumnType(1, type);
        JdbcColumnTypes.validate(columns);
    }

    @Test
    void recognizesTheDriverTypeNameForZonedTimestamps() throws SQLException {
        var columns = new RowSetMetaDataImpl();
        columns.setColumnCount(1);
        columns.setColumnType(1, Types.TIMESTAMP);
        columns.setColumnTypeName(1, "TimestampTZ");
        assertThat(JdbcColumnTypes.zoned(columns, 1)).isTrue();
        columns.setColumnTypeName(1, "timestamp");
        assertThat(JdbcColumnTypes.zoned(columns, 1)).isFalse();
    }

    @Test
    void permitsNativeTypesForReferenceDateAndNullableNames() throws SQLException {
        check("__source_reference", Types.BIGINT);
        check("dataNascimentoEstudante", Types.DATE);
        check("dataAtualizacaoCadastro", Types.TIMESTAMP_WITH_TIMEZONE);
        check("nomeMae", Types.NULL);
    }

    @Test
    void rejectsNumericIdentifiersNamesAndDates() {
        for (String field : new String[] {"cpfEstudante", "nomeMae", "dataMatricula"}) {
            assertThatThrownBy(() -> check(field, Types.INTEGER))
                    .isInstanceOf(OperationException.class)
                    .hasMessageContaining(field);
        }
    }
}
