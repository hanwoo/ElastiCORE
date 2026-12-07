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
        return differences(sample, architecture, "postgresql", null);
    }

    /** @param db one of the databases the generator writes the project's DDL for: h2, postgresql, oracle, sqlserver */
    static List<String> differences(String sample, String architecture, String db, String oracleVersion) throws Exception {
        File dir = sample(sample);
        ChartDbConverter.Result result = new ChartDbConverter.Result();
        ChartDbConverter.Drawing drawing = new ChartDbConverter.Drawing();
        drawing.database = db;
        drawing.architecture = architecture;
        drawing.oracleVersion = oracleVersion;
        Map<String, Object> named = ChartDbConverter.named(new File(dir, "src/main/resources/blueprint"), null, drawing, result);
        String ddl = SchemaLines.read(new File(dir, "src/main/resources/db/schema-" + db + ".sql"));
        List<String> differences = SchemaLines.differences(SchemaLines.ofDdl(ddl, db), SchemaLines.ofDiagram(named, db));
        if (differences.isEmpty()) differences.addAll(SchemaLines.orderDifferences(ddl, named));
        // The DDL has no DEFAULT and, with ddl comments off, no comment: nor has the diagram.
        for (Map<String, Object> t : ChartDbIo.maps(named.get("tables"))) {
            if (t.get("comments") != null) differences.add("+ comment of " + t.get("name"));
            for (Map<String, Object> f : ChartDbIo.maps(t.get("fields"))) {
                if (f.get("default") != null) differences.add("+ " + t.get("name") + "." + f.get("name") + " DEFAULT " + f.get("default"));
                if (f.get("comments") != null) differences.add("+ comment of " + t.get("name") + "." + f.get("name"));
                for (String key : f.keySet()) if (key.startsWith("$")) differences.add("+ " + key + " left on " + f.get("name"));
            }
        }
        return differences;
    }

    /** The diagram for each database the sample's DDL is written for is held to that database's DDL. */
    private static void assertSame(String sample, String architecture) throws Exception {
        // The pet store's tables are for Oracle 23 (ddl { oracleVersion = 23 }): its booleans are BOOLEAN.
        String oracleVersion = oracleVersionOf(sample);
        StringBuilder failed = new StringBuilder();
        for (String db : new String[]{"postgresql", "h2", "oracle", "sqlserver"}) {
            List<String> differences = differences(sample, architecture, db, "oracle".equals(db) ? oracleVersion : null);
            StringBuilder all = new StringBuilder();
            for (String d : differences) all.append('\n').append(d);
            System.out.println("[chartdb] " + sample + " " + db + ": " + differences.size() + " difference(s)" + all);
            if (!differences.isEmpty()) failed.append('\n').append(db).append(": ").append(differences.size()).append(all);
        }
        assertEquals("", failed.toString(), sample + ": '-' is in the DDL only, '+' in the diagram only");
    }

    /** ddl { oracleVersion = 23 } of the sample's build.gradle, or null. */
    private static String oracleVersionOf(String sample) throws Exception {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("oracleVersion\\s*=\\s*(\\d+)")
                .matcher(SchemaLines.read(new File(sample(sample), "build.gradle")));
        return m.find() ? m.group(1) : null;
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
        // elasticore { output = 'v2' }: the 2.x code, whose inverse side of a one-to-one has a column of its own.
        assertSame("elasticore-template", "layered/v2");
    }

    @Test
    void theKotlinTemplate() throws Exception {
        assertSame("elasticore-template-kt", "layered/kotlin");
    }
}
