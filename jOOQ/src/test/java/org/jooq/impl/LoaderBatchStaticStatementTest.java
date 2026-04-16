package org.jooq.impl;

import static org.jooq.SQLDialect.H2;
import static org.jooq.impl.DSL.*;
import static org.junit.Assert.*;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import org.jooq.*;
import org.jooq.Record;
import org.jooq.conf.Settings;
import org.jooq.conf.StatementType;
import org.jooq.impl.DefaultExecuteListenerProvider;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class LoaderBatchStaticStatementTest {

    private Connection connection;
    private Table<Record> testTable;
    private Field<Integer> idField;
    private Field<String> nameField;

    @Before
    public void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:test;DB_CLOSE_DELAY=-1");
        
        try (Statement stmt = connection.createStatement()) {
            stmt.execute("CREATE TABLE test_table (id INT, name VARCHAR(100))");
        }
        
        testTable = table(name("TEST_TABLE"));
        idField = field(name("ID"), Integer.class);
        nameField = field(name("NAME"), String.class);
    }

    @After
    public void tearDown() throws Exception {
        if (connection != null) {
            try (Statement stmt = connection.createStatement()) {
                stmt.execute("DROP TABLE IF EXISTS test_table");
            }
            connection.close();
        }
    }

    @Test
    public void testLoaderBatchAllWithStaticStatement() throws Exception {
        DSLContext ctx = DSL.using(connection, H2, 
            new Settings().withStatementType(StatementType.STATIC_STATEMENT));
        
        String json = "[{\"id\":1,\"name\":\"Alice\"},{\"id\":2,\"name\":\"Bob\"},{\"id\":3,\"name\":\"Charlie\"}]";

        Loader<Record> result = ctx.loadInto(testTable)
            .batchAll()
            .loadJSON(json)
            .fields(idField, nameField)
            .execute();

        assertTrue(result.errors().isEmpty());
        assertEquals(3, result.processed());
        assertEquals(3, result.stored());
        
        List<String> names = getNames();
        assertTrue("Expected Alice, got: " + names, names.contains("Alice"));
        assertTrue("Expected Bob, got: " + names, names.contains("Bob"));
        assertTrue("Expected Charlie, got: " + names, names.contains("Charlie"));
    }

    @Test
    public void testLoaderBatchAllWithPreparedStatement() throws Exception {
        DSLContext ctx = DSL.using(connection, H2,
            new Settings().withStatementType(StatementType.PREPARED_STATEMENT));
        
        String json = "[{\"id\":1,\"name\":\"Alice\"},{\"id\":2,\"name\":\"Bob\"},{\"id\":3,\"name\":\"Charlie\"}]";

        Loader<Record> result = ctx.loadInto(testTable)
            .batchAll()
            .loadJSON(json)
            .fields(idField, nameField)
            .execute();

        assertTrue(result.errors().isEmpty());
        assertEquals(3, result.processed());
        assertEquals(3, result.stored());
        
        List<String> names = getNames();
        assertTrue(names.contains("Alice"));
        assertTrue(names.contains("Bob"));
        assertTrue(names.contains("Charlie"));
    }

    private List<String> getNames() throws Exception {
        List<String> names = new ArrayList<>();
        try (Statement stmt = connection.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT name FROM test_table ORDER BY id")) {
            while (rs.next()) {
                names.add(rs.getString(1));
            }
        }
        return names;
    }

    private static class SqlCapturingListener implements ExecuteListener {
        final List<String> sqls = new ArrayList<>();

        @Override
        public void renderEnd(ExecuteContext ctx) {
            if (ctx.sql() != null)
                sqls.add(ctx.sql());
        }
    }

    private DSLContext ctxWithListener(StatementType type, SqlCapturingListener listener) {
        return DSL.using(
            DSL.using(connection, H2, new Settings().withStatementType(type))
               .configuration()
               .derive(new DefaultExecuteListenerProvider(listener))
        );
    }

    private String dump(String label, List<String> sqls, List<String> rows) {
        StringBuilder sb = new StringBuilder();
        sb.append("\n").append(label).append("\n");
        for (int i = 0; i < sqls.size(); i++)
            sb.append("  [").append(i).append("]: ").append(sqls.get(i)).append("\n");
        sb.append("rows: ").append(rows);
        return sb.toString();
    }

    @Test
    public void testStaticStatementProducesInlinedSQL() throws Exception {
        SqlCapturingListener listener = new SqlCapturingListener();
        String json = "[{\"id\":1,\"name\":\"Alice\"},{\"id\":2,\"name\":\"Bob\"},{\"id\":3,\"name\":\"Charlie\"}]";

        ctxWithListener(StatementType.STATIC_STATEMENT, listener)
            .loadInto(testTable)
            .batchAll()
            .loadJSON(json)
            .fields(idField, nameField)
            .execute();

        List<String> rows = getNames();
        String info = dump("STATIC_STATEMENT", listener.sqls, rows);
        System.out.println(info);

        assertEquals(info, 3, listener.sqls.size());
        for (String sql : listener.sqls)
            assertFalse(info, sql.contains("?"));
        assertTrue(info, listener.sqls.get(0).contains("'Alice'"));
        assertTrue(info, listener.sqls.get(1).contains("'Bob'"));
        assertTrue(info, listener.sqls.get(2).contains("'Charlie'"));
        assertEquals(info, List.of("Alice", "Bob", "Charlie"), rows);
    }

    @Test
    public void testPreparedStatementProducesPlaceholders() throws Exception {
        SqlCapturingListener listener = new SqlCapturingListener();
        String json = "[{\"id\":1,\"name\":\"Alice\"},{\"id\":2,\"name\":\"Bob\"},{\"id\":3,\"name\":\"Charlie\"}]";

        ctxWithListener(StatementType.PREPARED_STATEMENT, listener)
            .loadInto(testTable)
            .batchAll()
            .loadJSON(json)
            .fields(idField, nameField)
            .execute();

        List<String> rows = getNames();
        String info = dump("PREPARED_STATEMENT", listener.sqls, rows);
        System.out.println(info);

        assertEquals(info, 1, listener.sqls.size());
        assertTrue(info, listener.sqls.get(0).contains("?"));
        assertEquals(info, List.of("Alice", "Bob", "Charlie"), rows);
    }
}
