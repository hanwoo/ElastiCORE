package io.elasticore.chartdb;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The diagram of a sample's blueprint has the tables of the sample's committed
 * schema-postgresql.sql: every table, every column with its type, size, NOT NULL and identity,
 * every key, foreign key and index.
 *
 * The converter reads the model, not the generated entities the DDL is read off, so this is the
 * test that it works out what the generator does - a table prefix, the column of a reference, the
 * columns of an embedded value, the VARCHAR of an enumeration, the parent of a JOINED hierarchy.
 */
class SchemaSqlTest {

    private static File sample(String name) {
        File dir = new File(System.getProperty("chartdb.samples.root"), name);
        assertTrue(dir.isDirectory(), dir + " is not there");
        return dir;
    }

    /** What the sample's diagram and its DDL differ in. */
    static List<String> differences(String sample, String architecture) throws Exception {
        File dir = sample(sample);
        ChartDbConverter.Result result = new ChartDbConverter.Result();
        Map<String, Object> named = ChartDbConverter.named(
                new File(dir, "src/main/resources/blueprint"), "postgresql", null, architecture, result);
        String ddl = SchemaLines.read(new File(dir, "src/main/resources/db/schema-postgresql.sql"));
        List<String> differences = SchemaLines.differences(SchemaLines.ofDdl(ddl), SchemaLines.ofDiagram(named));
        if (differences.isEmpty()) differences.addAll(SchemaLines.orderDifferences(ddl, named));
        return differences;
    }

    private static void assertSame(String sample, String architecture) throws Exception {
        List<String> differences = differences(sample, architecture);
        StringBuilder all = new StringBuilder();
        for (String d : differences) all.append('\n').append(d);
        System.out.println("[chartdb] " + sample + ": " + differences.size() + " difference(s)" + all);
        assertEquals(new ArrayList<String>(), differences, sample + ": '-' is in the DDL only, '+' in the diagram only");
    }

    @Test
    void thePetStore() throws Exception {
        assertSame("elasticore-sample-petstore", "hexagonal");
    }

    @Test
    void theHexagonalTemplate() throws Exception {
        assertSame("elasticore-template-ddd", "hexagonal");
    }

    @Test
    void theLayeredTemplate() throws Exception {
        assertSame("elasticore-template", "layered");
    }

    @Test
    void theKotlinTemplate() throws Exception {
        assertSame("elasticore-template-kt", "layered/kotlin");
    }
}
