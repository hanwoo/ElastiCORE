package io.elasticore.chartdb;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Blueprints written by hand - the sample modules' own - as diagrams.
 *
 * Drawn anew (no --base), so everything in the diagram is what the DSL says:
 * the pet store's seven tables under its table prefix, and the three bounded
 * contexts of elasticore-template-ddd as three areas.
 */
class BlueprintToDiagramTest {

    private static Map<String, Object> table(Map<String, Object> named, String name) {
        for (Map<String, Object> t : ChartDbIo.maps(named.get("tables"))) {
            if (name.equals(t.get("name"))) return t;
        }
        return null;
    }

    private static Map<String, Object> field(Map<String, Object> table, String name) {
        for (Map<String, Object> f : ChartDbIo.maps(table.get("fields"))) {
            if (name.equals(f.get("name"))) return f;
        }
        return null;
    }

    private static Map<String, Object> named(File json) throws Exception {
        List<String> warnings = new ArrayList<String>();
        Map<String, Object> named = ChartDbIo.named(Json.parseObject(ChartDbConverter.read(json)), warnings);
        assertEquals(new ArrayList<String>(), warnings, "a reference to nothing in the diagram written");
        return named;
    }

    @Test
    void petStore(@TempDir Path work) throws Exception {
        File blueprint = new File(System.getProperty("chartdb.petstore"));
        File json = new File(work.toFile(), "petstore.json");
        ChartDbConverter.Result result = ChartDbConverter.toJson(blueprint, json, null, null, "hexagonal");
        assertEquals(new ArrayList<String>(), result.dslMessages);

        Map<String, Object> named = named(json);
        assertEquals("postgresql", named.get("databaseType"));
        Set<String> tables = new TreeSet<String>();
        for (Map<String, Object> t : ChartDbIo.maps(named.get("tables"))) tables.add(String.valueOf(t.get("name")));
        // env.yml: table.prefix ps_ and ref_; ref_party is the parent of a JOINED hierarchy
        assertEquals("[ps_category, ps_country, ps_customer, ps_item, ps_order_line, ps_product, ps_purchase_order,"
                + " ref_case_note, ref_color_tag, ref_company, ref_party, ref_person, ref_region_code, ref_size_tag,"
                + " ref_status_code]", tables.toString());

        Map<String, Object> order = table(named, "ps_purchase_order");
        // As the DDL: no comment (ddl comments are off by default) and no DEFAULT (@default is the field's initial value).
        assertEquals(null, order.get("comments"));
        assertEquals(null, field(order, "status").get("comments"));
        assertEquals(null, field(order, "total").get("default"));
        // orderId: string(36) @id @genid
        assertEquals("varchar", ChartDbIo.map(field(order, "order_id").get("type")).get("id"));
        assertEquals("36", field(order, "order_id").get("characterMaximumLength"));
        assertEquals(Boolean.TRUE, field(order, "order_id").get("primaryKey"));
        // customer: Customer @ManyToOne, with referenceColumn: short (read by hexagonal)
        assertEquals("bigint", ChartDbIo.map(field(order, "customer_id").get("type")).get("id"));
        // status: OrderStatus - the VARCHAR of its code (code: string(3)), no enum type
        assertEquals("varchar", ChartDbIo.map(field(order, "status").get("type")).get("id"));
        assertEquals("3", field(order, "status").get("characterMaximumLength"));
        // total: money(12.2) @default(0)
        assertEquals("numeric", ChartDbIo.map(field(order, "total").get("type")).get("id"));
        assertEquals(12, field(order, "total").get("precision"));
        // creditCard: CreditCard! @Embedded - its columns, NOT NULL as every holder holds it required
        assertEquals(null, field(order, "credit_card"));
        assertEquals(Boolean.FALSE, field(order, "credit_card_number").get("nullable"));
        // deliveryAddress: Address @Embedded - held optionally here, so nullable in every table
        assertEquals(Boolean.TRUE, field(order, "zipcode").get("nullable"));
        assertEquals(Boolean.TRUE, field(table(named, "ps_customer"), "zipcode").get("nullable"));
        // lines: List<OrderLine> @OneToMany - the other side holds the column
        assertEquals(null, field(order, "lines"));
        // No type the database does not have, and no constraint the DDL does not write.
        assertEquals(0, ChartDbIo.list(named.get("customTypes")).size());
        assertEquals(null, field(table(named, "ps_order_line"), "quantity").get("check"));

        // @Index(name="uk_ps_customer_login", columnList="login", unique="true")
        Map<String, Object> index = ChartDbIo.maps(table(named, "ps_customer").get("indexes")).get(0);
        assertEquals("uk_ps_customer_login", index.get("name"));
        assertEquals(Boolean.TRUE, index.get("unique"));
        assertEquals("[login]", String.valueOf(index.get("fields")));

        Set<String> relationships = new TreeSet<String>();
        for (Map<String, Object> r : ChartDbIo.maps(named.get("relationships"))) {
            relationships.add(r.get("name") + " " + r.get("sourceTable") + "." + r.get("sourceField") + ">"
                    + r.get("targetTable") + "." + r.get("targetField") + " " + r.get("sourceCardinality") + ":"
                    + r.get("targetCardinality"));
        }
        // Many to one: the source holds the key. One to one - a JOINED subclass - the target does, as ChartDB reads it.
        assertTrue(relationships.contains("fk_ps_order_line_order ps_order_line.order_order_id>ps_purchase_order.order_id many:one"),
                relationships.toString());
        assertTrue(relationships.contains("fk_ref_person_parent ref_party.party_id>ref_person.party_id one:one"),
                relationships.toString());
        assertEquals(10, relationships.size(), relationships.toString());
    }

    /** The databases the project's DDL is written for, each in its own words (env guide 9-1). */
    @Test
    void eachDatabaseOfTheDdl(@TempDir Path work) throws Exception {
        File blueprint = new File(System.getProperty("chartdb.petstore"));
        String[][] expected = {
                // database, databaseType, key, name, total, discontinued_at, product_count
                {"postgresql", "postgresql", "bigint", "varchar(30)", "numeric(12,2)", "timestamptz", "bigint"},
                {"h2", "generic", "bigint generated by default as identity", "varchar(30)", "decimal(12,2)", "timestamp with time zone", "bigint"},
                {"oracle", "oracle", "number(19) generated by default on null as identity", "varchar2(30 char)", "number(12,2)", "timestamp(6) with time zone", "number(19)"},
                {"sqlserver", "sql_server", "bigint", "nvarchar(30)", "decimal(12,2)", "datetimeoffset(6)", "bigint"}};
        for (String[] e : expected) {
            ChartDbConverter.Drawing drawing = new ChartDbConverter.Drawing();
            drawing.database = e[0];
            drawing.architecture = "hexagonal";
            Map<String, Object> named = ChartDbConverter.named(blueprint, null, drawing, new ChartDbConverter.Result());
            assertEquals(e[1], named.get("databaseType"), e[0]);
            Map<String, Object> key = field(table(named, "ps_product"), "product_id");
            assertEquals(e[2], typeOf(key), e[0]);
            // The key the database numbers: ChartDB's export says it as the database does.
            assertEquals(Boolean.TRUE, key.get("increment"), e[0]);
            assertEquals(e[3], typeOf(field(table(named, "ps_product"), "name")), e[0]);
            assertEquals(e[4], typeOf(field(table(named, "ps_purchase_order"), "total")), e[0]);
            assertEquals(e[5], typeOf(field(table(named, "ps_product"), "discontinued_at")), e[0]);
            assertEquals(e[6], typeOf(field(table(named, "ps_category"), "product_count")), e[0]);
        }
        // mssql and postgres are the generator's other names for two of them.
        ChartDbConverter.Drawing drawing = new ChartDbConverter.Drawing();
        drawing.database = "mssql";
        assertEquals("sql_server", ChartDbConverter.named(blueprint, null, drawing, new ChartDbConverter.Result()).get("databaseType"));
    }

    /** A column's type as ChartDB's SQL export writes it: the name, and the size the column carries. */
    private static String typeOf(Map<String, Object> f) {
        String name = String.valueOf(ChartDbIo.map(f.get("type")).get("name"));
        if (f.get("characterMaximumLength") != null) return name + "(" + f.get("characterMaximumLength") + ")";
        if (f.get("scale") != null) return name + "(" + f.get("precision") + "," + f.get("scale") + ")";
        return f.get("precision") != null ? name + "(" + f.get("precision") + ")" : name;
    }

    /** What the DDL has only when asked, the diagram has only when asked. */
    @Test
    void commentsDefaultsAndTheOracleVersionAreOptions(@TempDir Path work) throws Exception {
        File blueprint = new File(System.getProperty("chartdb.petstore"));
        ChartDbConverter.Drawing drawing = new ChartDbConverter.Drawing();
        drawing.architecture = "hexagonal";
        drawing.database = "oracle";
        Map<String, Object> plain = ChartDbConverter.named(blueprint, null, drawing, new ChartDbConverter.Result());
        // Below Oracle 23, and unsaid: a boolean is NUMBER(1).
        assertEquals("number(1)", typeOf(field(table(plain, "ref_status_code"), "terminal")));

        drawing.oracleVersion = "23";
        drawing.comments = "true";
        drawing.defaults = "true";
        Map<String, Object> asked = ChartDbConverter.named(blueprint, null, drawing, new ChartDbConverter.Result());
        assertEquals("boolean", typeOf(field(table(asked, "ref_status_code"), "terminal")));
        // ddl { comments = true }: each column's label; an entity's label is not written.
        assertEquals("주문 상태", field(table(asked, "ps_purchase_order"), "status").get("comments"));
        assertEquals(null, table(asked, "ps_purchase_order").get("comments"));
        assertEquals("0", String.valueOf(field(table(asked, "ps_purchase_order"), "total").get("default")));

        drawing.comments = "all";
        Map<String, Object> all = ChartDbConverter.named(blueprint, null, drawing, new ChartDbConverter.Result());
        assertEquals("주문", table(all, "ps_purchase_order").get("comments"));
    }

    @Test
    void aDatabaseWithoutCustomTypesGetsTheColumns(@TempDir Path work) throws Exception {
        File json = new File(work.toFile(), "petstore-mysql.json");
        ChartDbConverter.toJson(new File(System.getProperty("chartdb.petstore")), json, "mysql", "Pet Store");
        Map<String, Object> named = named(json);
        assertEquals("Pet Store", named.get("name"));
        assertEquals(0, ChartDbIo.list(named.get("customTypes")).size());

        Map<String, Object> order = table(named, "ps_purchase_order");
        // the embedded address as its columns, the enum as the code it stores, money as decimal
        assertNotNull(field(order, "zipcode"));
        assertEquals("varchar", ChartDbIo.map(field(order, "status").get("type")).get("id"));
        assertEquals("3", field(order, "status").get("characterMaximumLength"));
        assertEquals("decimal", ChartDbIo.map(field(order, "total").get("type")).get("id"));
        assertEquals("date", ChartDbIo.map(field(order, "order_date").get("type")).get("id"));
    }

    @Test
    void boundedContextsAreAreas(@TempDir Path work) throws Exception {
        File blueprint = new File(System.getProperty("chartdb.ddd"));
        File json = new File(work.toFile(), "ddd.json");
        ChartDbConverter.Result result = ChartDbConverter.toJson(blueprint, json, null, null);
        assertEquals(new ArrayList<String>(), result.dslMessages);

        Map<String, Object> named = named(json);
        List<String> areas = new ArrayList<String>();
        for (Map<String, Object> a : ChartDbIo.maps(named.get("areas"))) areas.add(String.valueOf(a.get("name")));
        assertEquals("[billing, board, catalog, forum, shop]", areas.toString());
        for (Map<String, Object> t : ChartDbIo.maps(named.get("tables"))) {
            // Envers' revision table is no domain's: under the picture, in no area.
            if ("revinfo".equals(t.get("name"))) assertEquals(null, t.get("parentArea"));
            else assertNotNull(t.get("parentArea"), t.get("name") + " is in no area");
        }
        assertTrue(result.tables >= 10, result.tables + " tables");
    }

    /** A diagram written from a blueprint is a diagram like any other: it converts, and comes back. */
    @Test
    void whatWasWrittenConvertsBack(@TempDir Path work) throws Exception {
        for (String sample : new String[]{"chartdb.petstore", "chartdb.ddd"}) {
            File json = new File(work.toFile(), sample + ".json");
            ChartDbConverter.toJson(new File(System.getProperty(sample)), json, null, null);
            ChartDbConverter.Result result = ChartDbConverter.verify(json, new File(work.toFile(), sample));
            assertEquals(new ArrayList<String>(), result.lost, sample);
            assertEquals(new ArrayList<String>(), result.dslMessages, sample);
        }
    }

    /**
     * Any diagrams there are: -Dchartdb.extra=dir. Each must reach a blueprint the loader accepts
     * and come back as it was. Run over ChartDB's own templates while this module was written.
     */
    @Test
    void everyDiagramOfACorpus(@TempDir Path work) throws Exception {
        String dir = System.getProperty("chartdb.extra", "");
        assumeTrue(!dir.isEmpty() && new File(dir).isDirectory(), "no -Dchartdb.extra");
        List<String> failures = new ArrayList<String>();
        // What the blueprint did not carry, by kind: a kind that is there often is a line the DSL could have.
        java.util.Map<String, int[]> kept = new java.util.TreeMap<String, int[]>();
        java.util.Map<String, String> example = new java.util.HashMap<String, String>();
        int n = 0;
        File[] files = new File(dir).listFiles();
        java.util.Arrays.sort(files);
        for (File json : files) {
            if (!json.getName().endsWith(".json")) continue;
            n++;
            try {
                File into = new File(work.toFile(), json.getName());
                ChartDbConverter.Result result = ChartDbConverter.verify(json, into);
                for (String lost : result.lost) failures.add(json.getName() + " LOST " + lost);
                // And to-yaml --base of the same file into that blueprint: nothing to change.
                ChartDbConverter.Result sync = ChartDbConverter.sync(json, new File(into, "blueprint"),
                        new ChartDbConverter.Drawing(), true);
                for (String a : sync.applied) failures.add(json.getName() + " SYNC APPLIED " + a);
                for (String a : sync.notApplied) failures.add(json.getName() + " SYNC NOT APPLIED " + a);
                for (String a : sync.differs) failures.add(json.getName() + " SYNC DIFFERS " + a);
                for (String m : result.dslMessages) failures.add(json.getName() + " DSL " + m);
                for (Map.Entry<String, List<String>> k : result.notCarried.entrySet()) {
                    int[] count = kept.get(k.getKey());
                    if (count == null) kept.put(k.getKey(), count = new int[2]);
                    count[0] += k.getValue().size();
                    count[1]++;
                    example.put(k.getKey(), json.getName() + ": " + k.getValue().get(0));
                }
            } catch (Exception e) {
                failures.add(json.getName() + " " + e);
            }
        }
        System.out.println("[chartdb] corpus: " + n + " diagram(s), " + failures.size() + " problem(s)");
        for (String f : failures) System.out.println("[chartdb]   " + f);
        for (Map.Entry<String, int[]> k : kept.entrySet()) {
            System.out.println("[chartdb] not carried " + k.getKey() + " x" + k.getValue()[0] + " in " + k.getValue()[1]
                    + " diagram(s), e.g. " + example.get(k.getKey()));
        }
        assertEquals(new ArrayList<String>(), failures);
    }
}
