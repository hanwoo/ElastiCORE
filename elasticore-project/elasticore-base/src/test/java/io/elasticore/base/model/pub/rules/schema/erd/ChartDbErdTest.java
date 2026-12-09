package io.elasticore.base.model.pub.rules.schema.erd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.elasticore.base.model.pub.rules.schema.Column;
import io.elasticore.base.model.pub.rules.schema.ColumnType;
import io.elasticore.base.model.pub.rules.schema.Database;
import io.elasticore.base.model.pub.rules.schema.Schema;
import io.elasticore.base.model.pub.rules.schema.Table;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A schema as a ChartDB diagram: what each part of the schema becomes, how
 * the elements are numbered, where the tables are placed, and what is taken
 * from a diagram exported from ChartDB - its layout and nothing else.
 */
public class ChartDbErdTest {

    private static final Map<String, String> NO_DOMAINS = Collections.<String, String>emptyMap();

    /** An order, its items (many), its one detail (the key is the foreign key), and a ledger in a schema. */
    private static Schema shop() {
        Schema s = new Schema();
        Table order = new Table("shop_order", "io.acme.shop.entity.Order");
        order.column(Column.of("order_id", ColumnType.BIGINT).nullable(false).identity(true));
        order.column(Column.of("order_no", ColumnType.TEXT).length(20).nullable(false));
        order.column(Column.of("amount", ColumnType.DECIMAL).decimal(12, 2));
        order.column(Column.of("ordered_at", ColumnType.TIMESTAMP_TZ));
        order.primaryKey("order_id");
        order.index(new Table.Index("uk_shop_order_no", Collections.singletonList("order_no"), true));
        order.index(new Table.Index("ix_shop_order_at", Arrays.asList("ordered_at", "gone"), false));
        s.table(order);

        Table item = new Table("shop_order_item", "io.acme.shop.entity.OrderItem");
        item.column(Column.of("item_id", ColumnType.BIGINT).nullable(false).nativeKey(true));
        item.column(Column.of("order_order_id", ColumnType.BIGINT));
        item.primaryKey("item_id");
        item.foreignKey(new Table.ForeignKey(
                "fk_item_order",
                Collections.singletonList("order_order_id"),
                "shop_order",
                Collections.singletonList("order_id")));
        s.table(item);

        Table detail = new Table("shop_order_detail", "io.acme.shop.entity.OrderDetail");
        detail.column(Column.of("order_id", ColumnType.BIGINT).nullable(false));
        detail.column(Column.of("memo", ColumnType.LONG_TEXT).comment("What the buyer wrote"));
        detail.primaryKey("order_id");
        detail.foreignKey(new Table.ForeignKey(
                "fk_detail_order",
                Collections.singletonList("order_id"),
                "shop_order",
                Collections.singletonList("order_id")));
        s.table(detail);

        Table ledger = new Table("acct.ledger", "io.acme.acct.entity.Ledger");
        ledger.column(Column.of("book", ColumnType.TEXT).length(10).nullable(false));
        ledger.column(Column.of("line", ColumnType.INTEGER).nullable(false));
        ledger.column(Column.of("order_no", ColumnType.TEXT).length(20));
        ledger.primaryKey("book", "line");
        ledger.index(new Table.Index("uk_ledger_order", Collections.singletonList("order_no"), true));
        ledger.foreignKey(new Table.ForeignKey(
                "fk_ledger_order",
                Collections.singletonList("order_no"),
                "shop_order",
                Collections.singletonList("order_no")));
        s.table(ledger);

        Table entry = new Table("acct.entry", "io.acme.acct.entity.Entry");
        entry.column(Column.of("entry_id", ColumnType.UUID).nullable(false));
        entry.column(Column.of("book", ColumnType.TEXT).length(10));
        entry.column(Column.of("line", ColumnType.INTEGER));
        entry.primaryKey("entry_id");
        entry.foreignKey(new Table.ForeignKey(
                "fk_entry_ledger", Arrays.asList("book", "line"), "acct.ledger", Arrays.asList("book", "line")));
        s.table(entry);
        return s;
    }

    private static JsonNode diagram(Schema s, Database db, Map<String, String> domains, Map<String, Object> layout)
            throws Exception {
        return new ObjectMapper().readTree(ChartDbErd.write("shop", s, db, domains, layout));
    }

    private static JsonNode table(JsonNode diagram, String name) {
        for (JsonNode t : diagram.path("tables")) if (t.path("name").asText().equals(name)) return t;
        throw new AssertionError(name + " is not in the diagram");
    }

    private static JsonNode field(JsonNode table, String name) {
        for (JsonNode f : table.path("fields")) if (f.path("name").asText().equals(name)) return f;
        throw new AssertionError(name + " is not in " + table.path("name").asText());
    }

    private static JsonNode relationship(JsonNode diagram, String name, int nth) {
        int n = 0;
        for (JsonNode r : diagram.path("relationships")) {
            if (r.path("name").asText().equals(name) && n++ == nth) return r;
        }
        throw new AssertionError(name + " is not in the diagram");
    }

    @Test
    public void theDiagramSaysWhatItIsOf() throws Exception {
        JsonNode d = diagram(shop(), Database.POSTGRESQL, NO_DOMAINS, null);
        assertEquals("0", d.path("id").asText());
        assertEquals("shop", d.path("name").asText());
        assertEquals("postgresql", d.path("databaseType").asText());
        assertEquals(0, d.path("dependencies").size());
        assertEquals(0, d.path("customTypes").size());
        assertEquals(0, d.path("notes").size());
        assertEquals(0, d.path("areas").size());
        assertEquals(
                "oracle",
                diagram(shop(), Database.ORACLE, NO_DOMAINS, null)
                        .path("databaseType")
                        .asText());
        assertEquals(
                "sql_server",
                diagram(shop(), Database.SQLSERVER, NO_DOMAINS, null)
                        .path("databaseType")
                        .asText());
        assertEquals(
                "generic",
                diagram(shop(), Database.H2, NO_DOMAINS, null)
                        .path("databaseType")
                        .asText());
    }

    @Test
    public void aTableHasItsNameItsSchemaAndItsColumnsInOrder() throws Exception {
        JsonNode d = diagram(shop(), Database.POSTGRESQL, NO_DOMAINS, null);
        assertEquals(5, d.path("tables").size());
        JsonNode order = table(d, "shop_order");
        assertFalse(order.has("schema"));
        assertEquals("#8eb7ff", order.path("color").asText());
        assertFalse(order.path("isView").asBoolean(true));
        assertEquals(0, order.path("order").asInt(-1));
        assertEquals(0, order.path("createdAt").asLong(-1));
        assertFalse(order.has("parentAreaId"));
        assertFalse(order.has("parentArea"));
        List<String> names = new ArrayList<String>();
        for (JsonNode f : order.path("fields")) names.add(f.path("name").asText());
        assertEquals("[order_id, order_no, amount, ordered_at]", names.toString());

        JsonNode ledger = table(d, "ledger");
        assertEquals("acct", ledger.path("schema").asText());
        assertEquals(3, ledger.path("order").asInt());
    }

    @Test
    public void aColumnIsAsTheDdlDeclaresIt() throws Exception {
        JsonNode d = diagram(shop(), Database.POSTGRESQL, NO_DOMAINS, null);
        JsonNode id = field(table(d, "shop_order"), "order_id");
        assertEquals("bigint", id.path("type").path("id").asText());
        assertEquals("bigint", id.path("type").path("name").asText());
        assertTrue(id.path("primaryKey").asBoolean());
        assertTrue(id.path("unique").asBoolean());
        assertFalse(id.path("nullable").asBoolean(true));
        assertTrue(id.path("increment").asBoolean());
        assertEquals(0, id.path("createdAt").asLong(-1));
        assertFalse(id.has("characterMaximumLength"));
        assertFalse(id.has("precision"));

        JsonNode no = field(table(d, "shop_order"), "order_no");
        assertEquals("varchar", no.path("type").path("id").asText());
        assertTrue(no.path("characterMaximumLength").isTextual());
        assertEquals("20", no.path("characterMaximumLength").asText());
        assertFalse(no.path("primaryKey").asBoolean(true));
        // A unique index of the one column.
        assertTrue(no.path("unique").asBoolean());
        assertFalse(no.has("increment"));

        JsonNode amount = field(table(d, "shop_order"), "amount");
        assertEquals("numeric", amount.path("type").path("id").asText());
        assertEquals(12, amount.path("precision").asInt());
        assertEquals(2, amount.path("scale").asInt());
        assertTrue(amount.path("nullable").asBoolean());
        assertFalse(amount.path("unique").asBoolean(true));
        assertFalse(amount.has("characterMaximumLength"));

        JsonNode at = field(table(d, "shop_order"), "ordered_at");
        assertEquals("timestamptz", at.path("type").path("id").asText());
        assertEquals("timestamp with time zone", at.path("type").path("name").asText());
        assertEquals(6, at.path("precision").asInt());
        assertFalse(at.has("scale"));

        // A key of two columns: each is of the key, neither is unique alone.
        JsonNode book = field(table(d, "ledger"), "book");
        assertTrue(book.path("primaryKey").asBoolean());
        assertFalse(book.path("unique").asBoolean(true));
        assertEquals(
                "int", field(table(d, "ledger"), "line").path("type").path("id").asText());
        assertEquals(
                "integer",
                field(table(d, "ledger"), "line").path("type").path("name").asText());
    }

    @Test
    public void aNativeKeyIsAnIdentityColumnOnlyWhereTheDatabasePrefersOne() throws Exception {
        assertFalse(field(table(diagram(shop(), Database.POSTGRESQL, NO_DOMAINS, null), "shop_order_item"), "item_id")
                .has("increment"));
        assertTrue(field(table(diagram(shop(), Database.H2, NO_DOMAINS, null), "shop_order_item"), "item_id")
                .path("increment")
                .asBoolean());
    }

    @Test
    public void aCommentIsDrawnOnlyWithTheDdlsCommentsOn() throws Exception {
        Schema s = shop();
        assertFalse(field(table(diagram(s, Database.POSTGRESQL, NO_DOMAINS, null), "shop_order_detail"), "memo")
                .has("comments"));
        s.table("shop_order_detail").comments(true);
        JsonNode d = diagram(s, Database.POSTGRESQL, NO_DOMAINS, null);
        assertEquals(
                "What the buyer wrote",
                field(table(d, "shop_order_detail"), "memo").path("comments").asText());
        assertFalse(field(table(d, "shop_order_detail"), "order_id").has("comments"));
    }

    @Test
    public void theTypesAreTheDatabases() throws Exception {
        JsonNode oracle = diagram(shop(), Database.ORACLE, NO_DOMAINS, null);
        JsonNode no = field(table(oracle, "shop_order"), "order_no");
        assertEquals("varchar2", no.path("type").path("id").asText());
        assertEquals("20", no.path("characterMaximumLength").asText());
        JsonNode id = field(table(oracle, "shop_order"), "order_id");
        assertEquals("number", id.path("type").path("id").asText());
        assertEquals(19, id.path("precision").asInt());
        assertFalse(id.has("characterMaximumLength"));
        assertEquals(
                "timestamp_with_time_zone",
                field(table(oracle, "shop_order"), "ordered_at")
                        .path("type")
                        .path("id")
                        .asText());
        assertEquals(
                "clob",
                field(table(oracle, "shop_order_detail"), "memo")
                        .path("type")
                        .path("id")
                        .asText());
        JsonNode uuid = field(table(oracle, "entry"), "entry_id");
        assertEquals("raw", uuid.path("type").path("id").asText());
        assertEquals("16", uuid.path("characterMaximumLength").asText());

        JsonNode mssql = diagram(shop(), Database.SQLSERVER, NO_DOMAINS, null);
        JsonNode memo = field(table(mssql, "shop_order_detail"), "memo");
        assertEquals("nvarchar", memo.path("type").path("id").asText());
        assertEquals("max", memo.path("characterMaximumLength").asText());
        assertEquals(
                "int",
                field(table(mssql, "ledger"), "line").path("type").path("id").asText());

        Schema s = new Schema();
        s.table(new Table("t", "x.T")
                .column(Column.of("a", ColumnType.UNBOUNDED_TEXT))
                .column(Column.of("b", ColumnType.DOUBLE)));
        JsonNode h2 = diagram(s, Database.H2, NO_DOMAINS, null);
        assertEquals(
                "varchar", field(table(h2, "t"), "a").path("type").path("id").asText());
        assertEquals(
                "character varying",
                field(table(h2, "t"), "a").path("type").path("name").asText());
        assertEquals(
                "double_precision",
                field(table(h2, "t"), "b").path("type").path("id").asText());
        assertEquals(
                "double precision",
                field(table(h2, "t"), "b").path("type").path("name").asText());
    }

    @Test
    public void anIndexNamesItsColumnsByTheirIds() throws Exception {
        JsonNode order = table(diagram(shop(), Database.POSTGRESQL, NO_DOMAINS, null), "shop_order");
        assertEquals(2, order.path("indexes").size());
        JsonNode unique = order.path("indexes").get(0);
        assertEquals("uk_shop_order_no", unique.path("name").asText());
        assertTrue(unique.path("unique").asBoolean());
        assertEquals(0, unique.path("createdAt").asLong(-1));
        assertEquals(1, unique.path("fieldIds").size());
        assertEquals(
                field(order, "order_no").path("id").asText(),
                unique.path("fieldIds").get(0).asText());
        // A column the table does not have is said elsewhere (the index check): it is not drawn.
        JsonNode plain = order.path("indexes").get(1);
        assertFalse(plain.path("unique").asBoolean(true));
        assertEquals(1, plain.path("fieldIds").size());
        assertEquals(
                field(order, "ordered_at").path("id").asText(),
                plain.path("fieldIds").get(0).asText());
    }

    @Test
    public void aRelationshipGoesFromTheTableReferencedToTheTableThatHoldsTheKey() throws Exception {
        JsonNode d = diagram(shop(), Database.POSTGRESQL, NO_DOMAINS, null);
        assertEquals(5, d.path("relationships").size());
        JsonNode r = relationship(d, "fk_item_order", 0);
        assertEquals(
                table(d, "shop_order").path("id").asText(),
                r.path("sourceTableId").asText());
        assertEquals(
                field(table(d, "shop_order"), "order_id").path("id").asText(),
                r.path("sourceFieldId").asText());
        assertEquals(
                table(d, "shop_order_item").path("id").asText(),
                r.path("targetTableId").asText());
        assertEquals(
                field(table(d, "shop_order_item"), "order_order_id").path("id").asText(),
                r.path("targetFieldId").asText());
        assertEquals("one", r.path("sourceCardinality").asText());
        assertEquals("many", r.path("targetCardinality").asText());
        assertEquals(0, r.path("createdAt").asLong(-1));
        assertFalse(r.has("sourceSchema"));
        assertFalse(r.has("targetSchema"));
    }

    @Test
    public void aKeyThatIsTheTablesKeyOrUniqueIsOneToOne() throws Exception {
        JsonNode d = diagram(shop(), Database.POSTGRESQL, NO_DOMAINS, null);
        // The child of a JOINED hierarchy, a one-to-one by a shared key: the key is the foreign key.
        assertEquals(
                "one",
                relationship(d, "fk_detail_order", 0).path("targetCardinality").asText());
        // A unique index of the key's column.
        JsonNode byNo = relationship(d, "fk_ledger_order", 0);
        assertEquals("one", byNo.path("targetCardinality").asText());
        assertEquals("acct", byNo.path("targetSchema").asText());
        assertFalse(byNo.has("sourceSchema"));
    }

    @Test
    public void aKeyOfSeveralColumnsIsARelationshipForEach() throws Exception {
        JsonNode d = diagram(shop(), Database.POSTGRESQL, NO_DOMAINS, null);
        JsonNode book = relationship(d, "fk_entry_ledger", 0);
        JsonNode line = relationship(d, "fk_entry_ledger", 1);
        assertEquals("acct", book.path("sourceSchema").asText());
        assertEquals("acct", book.path("targetSchema").asText());
        assertEquals(
                field(table(d, "ledger"), "book").path("id").asText(),
                book.path("sourceFieldId").asText());
        assertEquals(
                field(table(d, "entry"), "book").path("id").asText(),
                book.path("targetFieldId").asText());
        assertEquals(
                field(table(d, "ledger"), "line").path("id").asText(),
                line.path("sourceFieldId").asText());
        assertEquals(
                field(table(d, "entry"), "line").path("id").asText(),
                line.path("targetFieldId").asText());
        // Neither of the entry's two columns is its key, nor unique together.
        assertEquals("many", book.path("targetCardinality").asText());
    }

    @Test
    public void theElementsAreNumberedTableByTableThenTheRest() throws Exception {
        Map<String, String> domains = new HashMap<String, String>();
        domains.put("shop_order", "shop");
        String text = ChartDbErd.write("shop", shop(), Database.POSTGRESQL, domains, null);
        JsonNode d = new ObjectMapper().readTree(text);
        // shop_order 1, its four fields 2-5, its two indexes 6-7; shop_order_item 8 ...
        assertEquals("1", table(d, "shop_order").path("id").asText());
        assertEquals("2", field(table(d, "shop_order"), "order_id").path("id").asText());
        assertEquals("5", field(table(d, "shop_order"), "ordered_at").path("id").asText());
        assertEquals(
                "6", table(d, "shop_order").path("indexes").get(0).path("id").asText());
        assertEquals(
                "7", table(d, "shop_order").path("indexes").get(1).path("id").asText());
        assertEquals("8", table(d, "shop_order_item").path("id").asText());
        // ... 5 tables, 14 fields and 3 indexes are 1-22; the five relationships 23-27; the area 28.
        assertEquals("23", d.path("relationships").get(0).path("id").asText());
        assertEquals("27", d.path("relationships").get(4).path("id").asText());
        assertEquals("28", d.path("areas").get(0).path("id").asText());
        assertEquals("28", table(d, "shop_order").path("parentAreaId").asText());
        // The same schema is the same file.
        assertEquals(text, ChartDbErd.write("shop", shop(), Database.POSTGRESQL, domains, null));
        assertTrue(text.endsWith("}\n"));
        assertTrue(text.startsWith(
                "{\n  \"id\": \"0\",\n  \"name\": \"shop\",\n  \"databaseType\": \"postgresql\",\n  \"tables\": ["));
    }

    // ---- where the tables are ----------------------------------------------------------------

    private static Schema three() {
        Schema s = new Schema();
        s.table(new Table("a_one", "x.A")
                .column(Column.of("id", ColumnType.BIGINT))
                .column(Column.of("name", ColumnType.TEXT)));
        s.table(new Table("b_one", "x.B").column(Column.of("id", ColumnType.BIGINT)));
        s.table(new Table("b_two", "x.B2").column(Column.of("id", ColumnType.BIGINT)));
        s.table(new Table("revinfo", "Envers").column(Column.of("rev", ColumnType.INTEGER)));
        return s;
    }

    @Test
    public void eachDomainIsAnAreaWithItsTablesInside() throws Exception {
        Map<String, String> domains = new LinkedHashMap<String, String>();
        domains.put("a_one", "alpha");
        domains.put("b_one", "beta");
        domains.put("b_two", "beta");
        JsonNode d = diagram(three(), Database.POSTGRESQL, domains, null);
        assertEquals(2, d.path("areas").size());
        JsonNode alpha = d.path("areas").get(0);
        assertEquals("alpha", alpha.path("name").asText());
        assertEquals(0, alpha.path("x").asInt(-1));
        assertEquals(0, alpha.path("y").asInt(-1));
        assertEquals(417, alpha.path("width").asInt());
        assertEquals(218, alpha.path("height").asInt());
        assertEquals("#b067e9", alpha.path("color").asText());
        JsonNode beta = d.path("areas").get(1);
        assertEquals("beta", beta.path("name").asText());
        assertEquals(537, beta.path("x").asInt());
        assertEquals(0, beta.path("y").asInt(-1));
        assertEquals(814, beta.path("width").asInt());
        assertEquals(186, beta.path("height").asInt());
        assertEquals("#8eb7ff", beta.path("color").asText());

        assertEquals(40, table(d, "a_one").path("x").asInt());
        assertEquals(70, table(d, "a_one").path("y").asInt());
        assertEquals(
                alpha.path("id").asText(),
                table(d, "a_one").path("parentAreaId").asText());
        // Two tables of a domain: side by side.
        assertEquals(577, table(d, "b_one").path("x").asInt());
        assertEquals(70, table(d, "b_one").path("y").asInt());
        assertEquals(974, table(d, "b_two").path("x").asInt());
        assertEquals(70, table(d, "b_two").path("y").asInt());
        assertEquals(
                beta.path("id").asText(), table(d, "b_two").path("parentAreaId").asText());
        // A table of no domain: under the areas, in none.
        assertEquals(40, table(d, "revinfo").path("x").asInt());
        assertEquals(408, table(d, "revinfo").path("y").asInt());
        assertFalse(table(d, "revinfo").has("parentAreaId"));
    }

    @Test
    public void theAreasGoInRowsAndTheTablesOfOneInColumns() throws Exception {
        Schema s = new Schema();
        Map<String, String> domains = new LinkedHashMap<String, String>();
        for (String domain : new String[] {"d1", "d2", "d3"}) {
            s.table(new Table(domain + "_t", "x." + domain).column(Column.of("id", ColumnType.BIGINT)));
            domains.put(domain + "_t", domain);
        }
        // Seven tables of one domain: three columns, the shortest first; twelve fields are drawn as eleven lines.
        Table tall = new Table("d3_tall", "x.Tall");
        for (int i = 0; i < 12; i++) tall.column(Column.of("c" + i, ColumnType.BIGINT));
        s.table(tall);
        domains.put("d3_tall", "d3");
        for (int i = 0; i < 5; i++) {
            s.table(new Table("d3_more" + i, "x.More" + i).column(Column.of("id", ColumnType.BIGINT)));
            domains.put("d3_more" + i, "d3");
        }
        JsonNode d = diagram(s, Database.POSTGRESQL, domains, null);
        assertEquals(3, d.path("areas").size());
        // The third area starts the second row, under the taller of the first two (186 + 120).
        JsonNode third = d.path("areas").get(2);
        assertEquals(0, third.path("x").asInt(-1));
        assertEquals(306, third.path("y").asInt());
        assertEquals("#4dee8a", third.path("color").asText());
        assertEquals(417 + 120, d.path("areas").get(1).path("x").asInt());
        assertEquals(80 + 3 * 337 + 2 * 60, third.path("width").asInt());
        // d3_t in the first column, the tall one in the second, then the third, then the shortest again.
        assertEquals(40, table(d, "d3_t").path("x").asInt());
        assertEquals(376, table(d, "d3_t").path("y").asInt());
        assertEquals(437, table(d, "d3_tall").path("x").asInt());
        assertEquals(834, table(d, "d3_more0").path("x").asInt());
        assertEquals(40, table(d, "d3_more1").path("x").asInt());
        assertEquals(376 + 76 + 60, table(d, "d3_more1").path("y").asInt());
        assertEquals(834, table(d, "d3_more2").path("x").asInt());
        // The tall table takes 44 + 32 x 11, and the area ends 40 under the longest column.
        assertEquals(40, table(d, "d3_more3").path("x").asInt());
        assertEquals(834, table(d, "d3_more4").path("x").asInt());
        assertEquals(70 + (44 + 32 * 11) + 40, third.path("height").asInt());
    }

    @Test
    public void tablesOfNoDomainAreSetOutFromTheTop() throws Exception {
        JsonNode d = diagram(three(), Database.POSTGRESQL, NO_DOMAINS, null);
        assertEquals(0, d.path("areas").size());
        assertEquals(40, table(d, "a_one").path("x").asInt());
        assertEquals(70, table(d, "a_one").path("y").asInt());
        assertEquals(437, table(d, "b_one").path("x").asInt());
        assertEquals(40 + 3 * 397, table(d, "revinfo").path("x").asInt());
        assertEquals(70, table(d, "revinfo").path("y").asInt());
    }

    // ---- the layout of a diagram exported from ChartDB ------------------------------------------

    private static Map<String, Object> exported(String... tables) {
        return ChartDbJson.parseObject("{\"name\": \"drawn by hand\", \"databaseType\": \"mysql\","
                + "\"tables\": [" + String.join(",", tables) + "],"
                + "\"relationships\": [{\"id\": \"r\", \"name\": \"fk_made_up\"}],"
                + "\"areas\": [{\"id\": \"a1\", \"name\": \"Orders\", \"x\": 1, \"y\": 2, \"width\": 300, \"height\": 400,"
                + " \"color\": \"#111111\", \"order\": {\"evil\": true}, \"extra\": \"no\"}, \"junk\"],"
                + "\"notes\": [{\"id\": \"n1\", \"content\": \"Ask the owner\", \"x\": 9.5, \"y\": 8, \"width\": 100,"
                + " \"height\": 50, \"color\": \"#222222\", \"script\": \"no\"}]}");
    }

    @Test
    public void aTableIsWhereTheExportedDiagramHasIt() throws Exception {
        Map<String, Object> layout = exported(
                "{\"id\": \"t9\", \"name\": \"a_one\", \"x\": 500.5, \"y\": 20, \"color\": \"#ff0000\","
                        + " \"parentAreaId\": \"a1\", \"fields\": [{\"name\": \"made_up\"}]}",
                "{\"id\": \"t8\", \"name\": \"gone\", \"x\": 1, \"y\": 1}",
                "{\"id\": \"t7\", \"name\": \"b_two\", \"x\": \"left\", \"y\": 3}");
        Map<String, String> domains = new HashMap<String, String>();
        domains.put("a_one", "alpha");
        JsonNode d = diagram(three(), Database.POSTGRESQL, domains, layout);
        // The layout's name, database, tables and relationships are not the diagram's.
        assertEquals("shop", d.path("name").asText());
        assertEquals("postgresql", d.path("databaseType").asText());
        assertEquals(4, d.path("tables").size());
        assertEquals(0, d.path("relationships").size());
        assertEquals("[\"id\",\"name\"]", fieldNames(table(d, "a_one")));

        JsonNode a = table(d, "a_one");
        assertEquals(500.5, a.path("x").asDouble(), 0.0);
        assertEquals(20, a.path("y").asInt());
        assertEquals("#ff0000", a.path("color").asText());
        // The areas are the exported diagram's, not the domains'.
        assertEquals(1, d.path("areas").size());
        JsonNode area = d.path("areas").get(0);
        assertEquals("Orders", area.path("name").asText());
        assertEquals(1, area.path("x").asInt());
        assertEquals(2, area.path("y").asInt());
        assertEquals(300, area.path("width").asInt());
        assertEquals(400, area.path("height").asInt());
        assertEquals("#111111", area.path("color").asText());
        assertFalse(area.has("order"));
        assertFalse(area.has("extra"));
        assertEquals(area.path("id").asText(), a.path("parentAreaId").asText());
        // 4 tables and 5 fields are 1-9; the area 10, the note 11.
        assertEquals("10", area.path("id").asText());

        assertEquals(1, d.path("notes").size());
        JsonNode note = d.path("notes").get(0);
        assertEquals("11", note.path("id").asText());
        assertEquals("Ask the owner", note.path("content").asText());
        assertEquals(9.5, note.path("x").asDouble(), 0.0);
        assertEquals(8, note.path("y").asInt());
        assertEquals(100, note.path("width").asInt());
        assertEquals(50, note.path("height").asInt());
        assertEquals("#222222", note.path("color").asText());
        assertFalse(note.has("script"));

        // Tables the exported diagram has not, or has without a place: in a row under the picture -
        // under the area, which ends lower (2 + 400) than the table (20 + 108).
        assertEquals(500, table(d, "b_one").path("x").asInt());
        assertEquals(522, table(d, "b_one").path("y").asInt());
        assertEquals("#8eb7ff", table(d, "b_one").path("color").asText());
        assertFalse(table(d, "b_one").has("parentAreaId"));
        assertEquals(897, table(d, "b_two").path("x").asInt());
        assertEquals(522, table(d, "b_two").path("y").asInt());
        assertEquals(1294, table(d, "revinfo").path("x").asInt());
    }

    @Test
    public void aTableIsFoundByItsSchemaToo() throws Exception {
        Map<String, Object> layout = ChartDbJson.parseObject("{\"tables\": ["
                + "{\"name\": \"ledger\", \"schema\": \"acct\", \"x\": -300, \"y\": 700, \"color\": 7, \"parentAreaId\": \"none\"},"
                + "{\"name\": \"entry\", \"schema\": \"\", \"x\": 11, \"y\": 12},"
                + "{\"name\": \"shop_order\", \"x\": 100, \"y\": 900}]}");
        JsonNode d = diagram(shop(), Database.POSTGRESQL, NO_DOMAINS, layout);
        assertEquals(-300, table(d, "ledger").path("x").asInt());
        assertEquals(700, table(d, "ledger").path("y").asInt());
        // A colour that is no text, an area the diagram has not: left as they were.
        assertEquals("#8eb7ff", table(d, "ledger").path("color").asText());
        assertFalse(table(d, "ledger").has("parentAreaId"));
        assertEquals(100, table(d, "shop_order").path("x").asInt());
        // acct.entry is not "entry": new, from the leftmost table, under the lowest (900 + 44 + 32 x 4).
        assertEquals(-300, table(d, "shop_order_item").path("x").asInt());
        assertEquals(900 + 172 + 120, table(d, "shop_order_item").path("y").asInt());
        assertEquals(97, table(d, "shop_order_detail").path("x").asInt());
        assertEquals(494, table(d, "entry").path("x").asInt());
        assertEquals(0, d.path("areas").size());
        assertEquals(0, d.path("notes").size());
    }

    @Test
    public void withNoTablePlacedTheTablesStartAtTheTop() throws Exception {
        JsonNode d = diagram(three(), Database.POSTGRESQL, NO_DOMAINS, ChartDbJson.parseObject("{\"tables\": 3}"));
        assertEquals(0, table(d, "a_one").path("x").asInt(-1));
        assertEquals(0, table(d, "a_one").path("y").asInt(-1));
        assertEquals(397, table(d, "b_one").path("x").asInt());
        assertEquals(0, table(d, "b_one").path("y").asInt(-1));

        // Under an area alone, with no gap to a table: there is none.
        JsonNode under = diagram(
                three(),
                Database.POSTGRESQL,
                NO_DOMAINS,
                ChartDbJson.parseObject(
                        "{\"areas\": [{\"id\": \"a\", \"y\": 10, \"height\": 90}, {\"id\": \"b\", \"y\": \"x\"}]}"));
        assertEquals(100, table(under, "a_one").path("y").asInt());
        assertEquals(2, under.path("areas").size());
    }

    private static String fieldNames(JsonNode table) {
        List<String> names = new ArrayList<String>();
        for (JsonNode f : table.path("fields")) names.add("\"" + f.path("name").asText() + "\"");
        return "[" + String.join(",", names) + "]";
    }

    // ---- the JSON ----------------------------------------------------------------------------

    @Test
    public void theJsonIsWrittenAsChartDbWritesIt() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("b", "text");
        m.put("a", Arrays.<Object>asList(1, 2L, 3.0, 2.5, true, null));
        m.put("none", new LinkedHashMap<String, Object>());
        m.put("empty", new ArrayList<Object>());
        m.put("other", new StringBuilder("as text"));
        assertEquals(
                "{\n  \"b\": \"text\",\n  \"a\": [\n    1,\n    2,\n    3,\n    2.5,\n    true,\n    null\n  ],\n"
                        + "  \"none\": {},\n  \"empty\": [],\n  \"other\": \"as text\"\n}",
                ChartDbJson.write(m));
    }

    @Test
    public void aTextIsEscaped() {
        assertEquals(
                "\"a\\\"b\\\\c\\nd\\re\\tf\\u0001g\\u001fh i한\"",
                ChartDbJson.write("a\"b\\c\nd\re\tf\u0001g\u001fh i한"));
    }

    @Test
    public void aNumberIsAsJavaScriptPrintsIt() {
        assertEquals("100", ChartDbJson.number(100.0));
        assertEquals("-3", ChartDbJson.number(-3.0f));
        assertEquals("7", ChartDbJson.number(7));
        assertEquals("9000000000", ChartDbJson.number(9000000000L));
        assertEquals("0.5", ChartDbJson.number(0.5));
        assertEquals("1234.25", ChartDbJson.number(1234.25));
        assertEquals("null", ChartDbJson.number(Double.NaN));
        assertEquals("null", ChartDbJson.number(Double.POSITIVE_INFINITY));
        assertEquals("1000000000000000", ChartDbJson.number(1e15));
        assertEquals("999999999999999", ChartDbJson.number(999999999999999.0));
    }

    @Test
    public void aTextThatIsNoJsonObjectIsSaid() {
        IllegalArgumentException e =
                assertThrows(IllegalArgumentException.class, () -> ChartDbJson.parseObject("CREATE TABLE t (id INT);"));
        assertTrue(e.getMessage().startsWith("not a JSON object: "), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> ChartDbJson.parseObject("[1, 2]"));
        Map<String, Object> read = ChartDbJson.parseObject("{\"z\": 1, \"a\": {\"k\": [true]}}");
        assertEquals("[z, a]", read.keySet().toString());
        assertNull(read.get("missing"));
    }

    // ---- the types ---------------------------------------------------------------------------

    @Test
    public void aTypeOfTheDdlIsTakenApart() {
        ChartDbTypes.Type t = ChartDbTypes.of(Database.ORACLE, "VARCHAR2(40 CHAR)");
        assertEquals("varchar2", t.id);
        assertEquals("varchar2", t.name);
        assertEquals("40", t.length);
        assertNull(t.precision);
        assertNull(t.scale);

        t = ChartDbTypes.of(Database.POSTGRESQL, "NUMERIC(38, 2)");
        assertEquals("numeric", t.id);
        assertNull(t.length);
        assertEquals(Integer.valueOf(38), t.precision);
        assertEquals(Integer.valueOf(2), t.scale);

        t = ChartDbTypes.of(Database.SQLSERVER, "DATETIMEOFFSET(6)");
        assertEquals("datetimeoffset", t.id);
        assertNull(t.length);
        assertEquals(Integer.valueOf(6), t.precision);
        assertNull(t.scale);

        t = ChartDbTypes.of(Database.SQLSERVER, "VARBINARY(MAX)");
        assertEquals("varbinary", t.id);
        assertEquals("max", t.length);
        assertNull(t.precision);

        t = ChartDbTypes.of(Database.POSTGRESQL, "JSONB");
        assertEquals("jsonb", t.id);
        assertEquals("jsonb", t.name);
        assertNull(t.length);
        assertNull(t.precision);
        assertNull(t.scale);

        // PostgreSQL's own id for a timestamp with its zone; another database's is the name.
        assertEquals("timestamptz", ChartDbTypes.of(Database.POSTGRESQL, "TIMESTAMP(6) WITH TIME ZONE").id);
        assertEquals("timestamp_with_time_zone", ChartDbTypes.of(Database.H2, "TIMESTAMP WITH TIME ZONE").id);
        assertEquals("timestamp with time zone", ChartDbTypes.of(Database.H2, "TIMESTAMP WITH TIME ZONE").name);
        assertEquals("int", ChartDbTypes.of(Database.H2, "INTEGER").id);
    }
}
