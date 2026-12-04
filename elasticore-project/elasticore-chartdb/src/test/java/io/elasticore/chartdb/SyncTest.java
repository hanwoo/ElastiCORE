package io.elasticore.chartdb;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A blueprint written by hand - the pet store's - drawn as a diagram, edited as ChartDB would edit it,
 * and brought back: the blueprint is as it was but for the lines that declare what was edited.
 */
class SyncTest {

    private static final String ARCHITECTURE = "hexagonal";

    /** A copy of the pet store's two domains, without the guides and generated files beside them. */
    private static File blueprint(Path work) throws Exception {
        return blueprint(work, new File(System.getProperty("chartdb.petstore")));
    }

    /** The domains of a blueprint, where the loader of ports looks for one: under src/main/resources/blueprint. */
    private static File blueprint(Path work, File from) throws Exception {
        File to = new File(work.toFile(), "src/main/resources/blueprint");
        File[] domains = from.listFiles();
        java.util.Arrays.sort(domains);
        for (File domain : domains) {
            if (new File(domain, "env.yml").isFile()) copy(domain.toPath(), new File(to, domain.getName()).toPath());
        }
        return to;
    }

    private static void copy(final Path from, final Path to) throws Exception {
        Files.walkFileTree(from, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws java.io.IOException {
                Files.createDirectories(to.resolve(from.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws java.io.IOException {
                Files.copy(file, to.resolve(from.relativize(file).toString()));
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /** Every file under a directory, by its path, as text. */
    private static Map<String, String> files(final File root) throws Exception {
        final Map<String, String> out = new TreeMap<String, String>();
        Files.walkFileTree(root.toPath(), new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws java.io.IOException {
                out.put(root.toPath().relativize(file).toString().replace('\\', '/'),
                        new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
                return FileVisitResult.CONTINUE;
            }
        });
        return out;
    }

    private static Map<String, Object> diagram(File blueprint) throws Exception {
        return ChartDbConverter.named(blueprint, "postgresql", null, ARCHITECTURE, new ChartDbConverter.Result());
    }

    private static Map<String, Object> table(Map<String, Object> named, String name) {
        for (Map<String, Object> t : ChartDbIo.maps(named.get("tables"))) if (name.equals(t.get("name"))) return t;
        throw new AssertionError(name + " is not in the diagram");
    }

    private static Map<String, Object> field(Map<String, Object> table, String name) {
        for (Map<String, Object> f : ChartDbIo.maps(table.get("fields"))) if (name.equals(f.get("name"))) return f;
        throw new AssertionError(name + " is not in " + table.get("name"));
    }

    /** The lines two texts differ in: "- old" and "+ new", in the order of the files. */
    private static List<String> changedLines(String before, String after) {
        List<String> a = new ArrayList<String>(java.util.Arrays.asList(before.split("\r?\n", -1)));
        List<String> b = new ArrayList<String>(java.util.Arrays.asList(after.split("\r?\n", -1)));
        List<String> out = new ArrayList<String>();
        for (String l : a) if (!b.contains(l)) out.add("- " + l.trim());
        for (String l : b) if (!a.contains(l)) out.add("+ " + l.trim());
        return out;
    }

    @Test
    void aDiagramNobodyEditedChangesNothing(@TempDir Path work) throws Exception {
        File blueprint = blueprint(work);
        Map<String, String> before = files(blueprint);
        // Through the file, as ChartDB would hand it back.
        File json = new File(work.toFile(), "petstore.json");
        ChartDbConverter.toJson(blueprint, json, "postgresql", null, ARCHITECTURE);

        ChartDbConverter.Result result = ChartDbConverter.sync(json, blueprint, ARCHITECTURE, false);

        assertEquals(new ArrayList<String>(), result.applied);
        assertEquals(new ArrayList<String>(), result.notApplied);
        assertEquals(new ArrayList<String>(), result.differs);
        assertEquals(new ArrayList<String>(), result.written);
        // Byte for byte, and no file more: no sidecar for a picture that is the layout's own.
        assertEquals(before, files(blueprint));
    }

    /** For each database of the DDL: the diagram written for it, read back with nothing said but the file. */
    @Test
    void aDiagramOfAnyDatabaseOfTheDdlChangesNothing(@TempDir Path work) throws Exception {
        File blueprint = blueprint(work);
        Map<String, String> before = files(blueprint);
        for (String database : new String[]{"h2", "oracle", "sqlserver"}) {
            ChartDbConverter.Drawing drawing = new ChartDbConverter.Drawing();
            drawing.database = database;
            drawing.architecture = ARCHITECTURE;
            File json = new File(work.toFile(), database + ".json");
            ChartDbConverter.toDiagram(blueprint, json, null, drawing);

            // The database is the diagram's: only the architecture, which no file holds, is said again.
            ChartDbConverter.Result result = ChartDbConverter.sync(json, blueprint, ARCHITECTURE, false);

            assertEquals(new ArrayList<String>(), result.applied, database);
            assertEquals(new ArrayList<String>(), result.notApplied, database);
            assertEquals(new ArrayList<String>(), result.differs, database);
            assertEquals(new ArrayList<String>(), result.written, database);
            assertEquals(before, files(blueprint), database);
        }
    }

    /** A column made NOT NULL and one added in the diagram of another database than PostgreSQL. */
    @Test
    void anEditOfAnOracleDiagram(@TempDir Path work) throws Exception {
        File blueprint = blueprint(work);
        Map<String, String> before = files(blueprint);
        ChartDbConverter.Drawing drawing = new ChartDbConverter.Drawing();
        drawing.database = "oracle";
        drawing.architecture = ARCHITECTURE;
        Map<String, Object> named = ChartDbConverter.named(blueprint, null, drawing, new ChartDbConverter.Result());
        Map<String, Object> item = table(named, "ps_item");
        field(item, "image_path").put("nullable", false);
        Map<String, Object> barcode = new LinkedHashMap<String, Object>(field(item, "image_path"));
        barcode.put("name", "bar_code");
        barcode.put("nullable", true);
        Map<String, Object> type = new LinkedHashMap<String, Object>();
        type.put("id", "varchar2");
        type.put("name", "varchar2(20 char)");
        barcode.put("type", type);
        ChartDbIo.list(item.get("fields")).add(barcode);

        Sync.Outcome outcome = Sync.run(named, 0L, blueprint, drawing, false);

        assertEquals(new ArrayList<String>(), outcome.notApplied);
        assertEquals(new ArrayList<String>(), outcome.remaining);
        List<String> changed = changedLines(before.get("petstore/model/entity.yml"), files(blueprint).get("petstore/model/entity.yml"));
        assertEquals("[- imagePath:   string(100), + imagePath:   string(100)!, + barCode: string(20)]", changed.toString());
    }

    @Test
    void anEditChangesTheLineThatDeclaresIt(@TempDir Path work) throws Exception {
        File blueprint = blueprint(work);
        Map<String, String> before = files(blueprint);
        Map<String, Object> named = diagram(blueprint);

        Map<String, Object> item = table(named, "ps_item");
        // name: string(30)! @search(like)  ->  longer
        field(item, "name").put("characterMaximumLength", "60");
        // imagePath: string(100)  ->  NOT NULL
        field(item, "image_path").put("nullable", false);
        // unitCost: money(10.2)! ...  ->  another precision, the author's word kept
        field(item, "unit_cost").put("precision", 12);
        // a column added, unique
        Map<String, Object> barcode = new LinkedHashMap<String, Object>();
        barcode.put("name", "bar_code");
        Map<String, Object> type = new LinkedHashMap<String, Object>();
        type.put("id", "varchar");
        type.put("name", "varchar");
        barcode.put("type", type);
        barcode.put("primaryKey", false);
        barcode.put("unique", false);
        barcode.put("nullable", true);
        barcode.put("characterMaximumLength", "20");
        ChartDbIo.list(item.get("fields")).add(barcode);
        // a column removed: Category.story
        Map<String, Object> category = table(named, "ps_category");
        ChartDbIo.list(category.get("fields")).remove(field(category, "story"));
        // an index added
        Map<String, Object> index = new LinkedHashMap<String, Object>();
        index.put("name", "ix_ps_item_name");
        index.put("unique", false);
        List<Object> on = new ArrayList<Object>();
        on.add("name");
        index.put("fields", on);
        ChartDbIo.list(item.get("indexes")).add(index);

        Sync.Outcome outcome = Sync.run(named, 0L, blueprint, ARCHITECTURE, false);

        assertEquals(new ArrayList<String>(), outcome.notApplied);
        assertEquals(new ArrayList<String>(), outcome.remaining, "what the blueprint and the diagram still differ in");
        assertEquals(new ArrayList<String>(), outcome.dslMessages);
        Map<String, String> after = files(blueprint);
        String file = "petstore/model/entity.yml";
        List<String> changed = changedLines(before.get(file), after.get(file));
        assertEquals(9, changed.size(), changed.toString());
        // Everything the diagram knows nothing of is still on the line: @search(like), @min, @terms, the label.
        assertTrue(changed.contains("+ name:        string(60)! @search(like)"), changed.toString());
        assertTrue(changed.contains("+ imagePath:   string(100)!"), changed.toString());
        assertTrue(changed.contains("+ unitCost:    money(12.2)! @min(0.01, 'price must be positive') @terms(price, 가격)"
                + " @label(en=Unit cost, ja=単価) -- 단가"), changed.toString());
        assertTrue(changed.contains("+ barCode: string(20)"), changed.toString());
        assertTrue(changed.contains("- story:       clob -- 긴 소개 글 (행 안의 긴 문자열 - PostgreSQL text, Oracle clob)"),
                changed.toString());
        boolean indexed = false;
        for (String c : changed) indexed |= c.startsWith("+ meta: entity @root @editable @expose(pageSize=50")
                && c.contains(" @Index(name=\"ix_ps_item_name\", columnList=\"name\") -- 판매 단위");
        assertTrue(indexed, changed.toString());
        // No other file changed, the line ends of the one that did are as they were, and the picture is kept.
        for (String other : before.keySet()) {
            if (!other.equals(file)) assertEquals(before.get(other), after.get(other), other);
        }
        assertEquals(before.get(file).contains("\r\n"), after.get(file).contains("\r\n"));
        assertFalse(after.get(file).replace("\r\n", "").contains("\r"));
        // The diagram of the blueprint is now the edited one.
        assertEquals(Sync.Structure.lines(named), Sync.Structure.lines(diagram(blueprint)));
    }

    @Test
    void onlyThePictureChangedOnlyTheSidecarIsWritten(@TempDir Path work) throws Exception {
        File blueprint = blueprint(work);
        Map<String, String> before = files(blueprint);
        Map<String, Object> named = diagram(blueprint);
        table(named, "ps_item").put("x", 1234);
        table(named, "ps_item").put("color", "#ff6b8a");

        Sync.Outcome outcome = Sync.run(named, 0L, blueprint, ARCHITECTURE, false);

        assertEquals(new ArrayList<String>(), outcome.applied);
        assertEquals(new ArrayList<String>(), outcome.remaining);
        assertTrue(outcome.pictureChanged);
        Map<String, String> after = files(blueprint);
        assertTrue(after.containsKey(Sidecar.FILE_NAME), after.keySet().toString());
        after.remove(Sidecar.FILE_NAME);
        assertEquals(before, after);
        // The next diagram has the table where it was put.
        Map<String, Object> next = diagram(blueprint);
        assertEquals(1234, ((Number) table(next, "ps_item").get("x")).intValue());
        assertEquals("#ff6b8a", table(next, "ps_item").get("color"));
    }

    @Test
    void whatNoLineDeclaresIsSaidAndLeftAlone(@TempDir Path work) throws Exception {
        File blueprint = blueprint(work);
        Map<String, String> before = files(blueprint);
        Map<String, Object> named = diagram(blueprint);
        // A column of the embedded Address, which ps_purchase_order has too.
        field(table(named, "ps_customer"), "city").put("characterMaximumLength", "80");
        // A column the JOINED subclass has of its parent's key.
        field(table(named, "ref_person"), "party_id").put("characterMaximumLength", "40");
        // A table removed.
        ChartDbIo.list(named.get("tables")).remove(table(named, "ps_country"));

        Sync.Outcome outcome = Sync.run(named, 0L, blueprint, ARCHITECTURE, false);

        assertEquals(new ArrayList<String>(), outcome.applied);
        assertEquals(3, outcome.notApplied.size(), outcome.notApplied.toString());
        String said = outcome.notApplied.toString();
        assertTrue(said.contains("ps_customer.city changed (varchar(50) -> varchar(80)): it is a column of the value Address"), said);
        assertTrue(said.contains("ref_person.party_id changed"), said);
        assertTrue(said.contains("table ps_country removed: remove the entity Country (petstore) yourself"), said);
        assertFalse(outcome.remaining.isEmpty());
        // Nothing was written - the sidecar neither, which would have said what the blueprint does not.
        assertEquals(before, files(blueprint));
    }

    @Test
    void aTableAddedIsAnEntity(@TempDir Path work) throws Exception {
        File blueprint = blueprint(work);
        Map<String, String> before = files(blueprint);
        Map<String, Object> named = diagram(blueprint);
        Map<String, Object> wish = new LinkedHashMap<String, Object>();
        wish.put("name", "ps_wish_list");
        wish.put("x", 0);
        wish.put("y", 0);
        List<Object> fields = new ArrayList<Object>();
        fields.add(column("wish_list_id", "bigint", null, false, true, true));
        fields.add(column("title", "varchar", "80", false, false, false));
        fields.add(column("created_at", "timestamptz", null, true, false, false));
        wish.put("fields", fields);
        wish.put("indexes", new ArrayList<Object>());
        wish.put("color", "#8eb7ff");
        wish.put("isView", false);
        wish.put("order", ChartDbIo.list(named.get("tables")).size());
        ChartDbIo.list(named.get("tables")).add(wish);

        Sync.Outcome outcome = Sync.run(named, 0L, blueprint, ARCHITECTURE, false);

        assertEquals(new ArrayList<String>(), outcome.notApplied);
        assertEquals(new ArrayList<String>(), outcome.remaining);
        assertEquals(new ArrayList<String>(), outcome.dslMessages);
        String entity = files(blueprint).get("petstore/model/entity.yml");
        assertTrue(entity.startsWith(before.get("petstore/model/entity.yml")), "what was there is there, the entity after it");
        String added = entity.substring(before.get("petstore/model/entity.yml").length()).replace("\r\n", "\n");
        assertEquals("\n  WishList:\n    meta: entity\n    fields:\n      wishListId: long @id @sequence\n"
                + "      title: string(80)!\n      createdAt: timestamp\n", added);
    }

    @Test
    void anAuditTableFollowsItsEntity(@TempDir Path work) throws Exception {
        // template-ddd: Product is @audited, so shop_products has shop_products_aud beside it.
        File blueprint = blueprint(work, new File(System.getProperty("chartdb.samples.root"),
                "elasticore-template-ddd/src/main/resources/blueprint"));
        Map<String, String> before = files(blueprint);
        Map<String, Object> named = ChartDbConverter.named(blueprint, "postgresql", null, "ddd", new ChartDbConverter.Result());
        ChartDbIo.list(table(named, "shop_products").get("fields")).add(column("memo_text", "varchar", "300", true, false, false));

        Sync.Outcome outcome = Sync.run(named, 0L, blueprint, "ddd", false);

        assertEquals(1, outcome.applied.size(), outcome.applied.toString());
        assertEquals(new ArrayList<String>(), outcome.notApplied);
        // The audit table has the column too, which nobody drew: that is no difference.
        assertEquals(new ArrayList<String>(), outcome.remaining);
        assertEquals(1, outcome.followed.size(), outcome.followed.toString());
        assertTrue(outcome.followed.get(0).startsWith("shop_products_aud: "), outcome.followed.toString());
        Map<String, String> after = files(blueprint);
        assertEquals("[+ memoText: string(300)]", changedLines(before.get("shop/model/entity.yml"), after.get("shop/model/entity.yml")).toString());
        // And a second time there is nothing left to do.
        Sync.Outcome again = Sync.run(named, 0L, blueprint, "ddd", false);
        assertEquals(new ArrayList<String>(), again.applied);
        assertEquals(new ArrayList<String>(), again.remaining);
    }

    private static Map<String, Object> column(String name, String typeId, String length, boolean nullable, boolean key,
                                              boolean increment) {
        Map<String, Object> c = new LinkedHashMap<String, Object>();
        c.put("name", name);
        Map<String, Object> type = new LinkedHashMap<String, Object>();
        type.put("id", typeId);
        type.put("name", typeId);
        c.put("type", type);
        c.put("primaryKey", key);
        c.put("unique", key);
        c.put("nullable", nullable);
        if (increment) c.put("increment", true);
        if (length != null) c.put("characterMaximumLength", length);
        return c;
    }
}
