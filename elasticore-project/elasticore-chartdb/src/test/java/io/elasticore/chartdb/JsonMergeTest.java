package io.elasticore.chartdb;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * to-json --base: the pet store's blueprint brought into a diagram that was arranged in ChartDB. What the
 * blueprint changed is changed in the file; what only ChartDB has - places, colours, notes, a collation,
 * an index's type, a relationship's name, the ids - stays as it was.
 */
class JsonMergeTest {

    private static final String ARCHITECTURE = "hexagonal";

    private static File blueprint(Path work) throws Exception {
        final File to = new File(work.toFile(), "src/main/resources/blueprint");
        File from = new File(System.getProperty("chartdb.petstore"));
        File[] domains = from.listFiles();
        java.util.Arrays.sort(domains);
        for (File domain : domains) {
            if (!new File(domain, "env.yml").isFile()) continue;
            final Path source = domain.toPath(), target = new File(to, domain.getName()).toPath();
            Files.walkFileTree(source, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws java.io.IOException {
                    Files.createDirectories(target.resolve(source.relativize(dir).toString()));
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws java.io.IOException {
                    Files.copy(file, target.resolve(source.relativize(file).toString()));
                    return FileVisitResult.CONTINUE;
                }
            });
        }
        return to;
    }

    private static ChartDbConverter.Drawing drawing() {
        ChartDbConverter.Drawing d = new ChartDbConverter.Drawing();
        d.architecture = ARCHITECTURE;
        return d;
    }

    private static Map<String, Object> table(Map<String, Object> diagram, String name) {
        for (Map<String, Object> t : ChartDbIo.maps(diagram.get("tables"))) if (name.equals(t.get("name"))) return t;
        return null;
    }

    private static Map<String, Object> field(Map<String, Object> table, String name) {
        for (Map<String, Object> f : ChartDbIo.maps(table.get("fields"))) if (name.equals(f.get("name"))) return f;
        return null;
    }

    /** The diagram as ChartDB hands it back after someone arranged it: ChartDB's ids, places, a note, a collation. */
    private static File arranged(File blueprint, Path work) throws Exception {
        File json = new File(work.toFile(), "petstore.json");
        ChartDbConverter.toDiagram(blueprint, json, null, drawing());
        Map<String, Object> file = Json.parseObject(ChartDbConverter.read(json));
        // ChartDB's own ids are no numbers.
        renumber(file);
        Map<String, Object> item = table(file, "ps_item");
        item.put("x", 1234);
        item.put("color", "#ff6b8a");
        field(item, "name").put("collation", "ko-KR-x-icu");
        ChartDbIo.maps(file.get("relationships")).get(0).put("name", "my_own_name");
        Map<String, Object> note = new LinkedHashMap<String, Object>();
        note.put("id", "note-1");
        note.put("content", "check the prices");
        note.put("x", 0);
        note.put("y", 0);
        List<Object> notes = new ArrayList<Object>();
        notes.add(note);
        file.put("notes", notes);
        ChartDbConverter.write(json, Json.write(file));
        return json;
    }

    /** Every id x as "c" + x, and every reference to it. */
    @SuppressWarnings("unchecked")
    private static void renumber(Object node) {
        if (node instanceof Map) {
            for (Map.Entry<String, Object> e : ((Map<String, Object>) node).entrySet()) {
                String k = e.getKey();
                if ("type".equals(k)) continue;           // a type's id is its name, no element's
                if (e.getValue() instanceof String && (k.equals("id") || k.endsWith("Id"))) {
                    e.setValue("c" + e.getValue());
                } else if (k.equals("fieldIds")) {
                    List<Object> ids = new ArrayList<Object>();
                    for (Object id : ChartDbIo.list(e.getValue())) ids.add("c" + id);
                    e.setValue(ids);
                } else {
                    renumber(e.getValue());
                }
            }
        } else if (node instanceof List) {
            for (Object o : (List<Object>) node) renumber(o);
        }
    }

    @Test
    void anUnchangedBlueprintLeavesTheFileAsItIs(@TempDir Path work) throws Exception {
        File blueprint = blueprint(work);
        File json = arranged(blueprint, work);
        String before = ChartDbConverter.read(json);

        ChartDbConverter.Result result = ChartDbConverter.toDiagram(blueprint, json, null, drawing(), json);

        assertEquals(new ArrayList<String>(), result.applied);
        assertEquals(new ArrayList<String>(), result.written, "nothing to write");
        assertEquals(before, ChartDbConverter.read(json));
        // Written elsewhere, it is the same file.
        File copy = new File(work.toFile(), "copy.json");
        ChartDbConverter.toDiagram(blueprint, copy, null, drawing(), json);
        assertEquals(before, ChartDbConverter.read(copy));
    }

    @Test
    void anEditOfTheBlueprintChangesOnlyWhatItChanged(@TempDir Path work) throws Exception {
        File blueprint = blueprint(work);
        File json = arranged(blueprint, work);
        Map<String, Object> before = Json.parseObject(ChartDbConverter.read(json));

        File entity = new File(blueprint, "petstore/model/entity.yml");
        String text = ChartDbConverter.read(entity);
        String edited = text
                // a longer name, a column removed, a column added
                .replaceFirst("(?s)(  Item:.*?)name:        string\\(30\\)", "$1name:        string(60)")
                .replaceFirst("(?m)^      story: .*\\r?\\n", "")
                .replace("      imagePath:   string(100)", "      imagePath:   string(100)\n      barCode:     string(20)")
                // a table added, referring to an item
                + "\n  WishList:\n    meta: entity\n    fields:\n      wishListId: long @id @sequence\n"
                + "      item: Item!\n";
        assertFalse(text.equals(edited));
        ChartDbConverter.write(entity, edited);

        ChartDbConverter.Result result = ChartDbConverter.toDiagram(blueprint, json, null, drawing(), json);

        assertEquals(new ArrayList<String>(), result.dslMessages);
        List<String> applied = result.applied;
        assertEquals(5, applied.size(), applied.toString());
        assertTrue(applied.contains("ps_item.name: varchar(30) NOT NULL -> varchar(60) NOT NULL"), applied.toString());
        assertTrue(applied.contains("ps_category.story removed"), applied.toString());
        assertTrue(applied.contains("ps_item.bar_code added (varchar(20))"), applied.toString());
        assertTrue(applied.contains("table ps_wish_list added"), applied.toString());
        assertTrue(applied.contains("relationship ps_wish_list.item_id>ps_item.item_id added"), applied.toString());

        Map<String, Object> after = Json.parseObject(ChartDbConverter.read(json));
        Map<String, Object> item = table(after, "ps_item"), itemBefore = table(before, "ps_item");
        // What ChartDB had stays: the place, the colour, the collation, the note, the relationship's name, the ids.
        assertEquals(1234, ((Number) item.get("x")).intValue());
        assertEquals("#ff6b8a", item.get("color"));
        assertEquals("ko-KR-x-icu", field(item, "name").get("collation"));
        assertEquals(itemBefore.get("id"), item.get("id"));
        assertEquals(field(itemBefore, "name").get("id"), field(item, "name").get("id"));
        assertEquals(before.get("notes"), after.get("notes"));
        assertEquals(before.get("areas"), after.get("areas"));
        assertEquals("my_own_name", ChartDbIo.maps(after.get("relationships")).get(0).get("name"));
        // The new column after the one it follows in the blueprint.
        List<String> names = new ArrayList<String>();
        for (Map<String, Object> f : ChartDbIo.maps(item.get("fields"))) names.add(String.valueOf(f.get("name")));
        assertEquals(names.indexOf("image_path") + 1, names.indexOf("bar_code"), names.toString());
        // A table the edit did not touch is the file's, as it was.
        assertEquals(table(before, "ps_country"), table(after, "ps_country"));
        // What was added has ids of its own, and the file holds no id twice.
        Map<String, Object> wish = table(after, "ps_wish_list");
        assertNotNull(wish);
        Set<String> ids = new HashSet<String>();
        collectIds(after, ids, new ArrayList<String>());
        List<String> twice = new ArrayList<String>();
        collectIds(after, new HashSet<String>(), twice);
        assertEquals(new ArrayList<String>(), twice);
        // ChartDB reads the file: every reference is to something there.
        List<String> warnings = new ArrayList<String>();
        ChartDbIo.named(after, warnings);
        assertEquals(new ArrayList<String>(), warnings);
        assertNull(field(table(after, "ps_category"), "story"));
    }

    @Test
    void aBlueprintEditedInChartDbGoesBackByLinesAndTheFileKeepsItsPicture(@TempDir Path work) throws Exception {
        File blueprint = blueprint(work);
        File json = arranged(blueprint, work);
        // In ChartDB: a column made longer - and the table moved.
        Map<String, Object> file = Json.parseObject(ChartDbConverter.read(json));
        field(table(file, "ps_item"), "image_path").put("characterMaximumLength", "200");
        table(file, "ps_item").put("x", 99);
        ChartDbConverter.write(json, Json.write(file));

        // to-yaml --base: the one line.
        ChartDbConverter.Result yaml = ChartDbConverter.sync(json, blueprint, drawing(), false);
        assertEquals(1, yaml.applied.size(), yaml.applied.toString());
        assertEquals(new ArrayList<String>(), yaml.differs);
        String entity = ChartDbConverter.read(new File(blueprint, "petstore/model/entity.yml"));
        assertTrue(entity.contains("imagePath:   string(200)"), entity);
        assertFalse(entity.contains("99"), "the picture is not the blueprint's");

        // And back: the file is the blueprint's already.
        String text = ChartDbConverter.read(json);
        ChartDbConverter.Result back = ChartDbConverter.toDiagram(blueprint, json, null, drawing(), json);
        assertEquals(new ArrayList<String>(), back.applied);
        assertEquals(text, ChartDbConverter.read(json));
    }

    @Test
    void aRenameKeepsTheElementAndItsPicture(@TempDir Path work) throws Exception {
        File blueprint = blueprint(work);
        File json = arranged(blueprint, work);
        Map<String, Object> file = Json.parseObject(ChartDbConverter.read(json));
        table(file, "ps_country").put("color", "#123456");
        ChartDbConverter.write(json, Json.write(file));
        Map<String, Object> before = Json.parseObject(ChartDbConverter.read(json));

        File entity = new File(blueprint, "petstore/model/entity.yml");
        String text = ChartDbConverter.read(entity);
        String edited = text
                // a table renamed, a name alike and the same columns - one of them renamed too
                .replace("  Country:\n", "  Countries:\n").replace("  Country:\r\n", "  Countries:\r\n")
                .replace("      printableName: string(80)!", "      printName:     string(80)!")
                // a column renamed to a name nothing like it: the same place, the same type
                .replaceFirst("(?s)(  Item:.*?)description: string\\(3000\\)!", "$1details:     string(3000)!")
                // and a column of the renamed column's table made longer
                .replace("      name:          string(80)! @search(like)", "      name:          string(90)! @search(like)");
        assertFalse(text.equals(edited));
        ChartDbConverter.write(entity, edited);

        ChartDbConverter.Result result = ChartDbConverter.toDiagram(blueprint, json, null, drawing(), json);

        List<String> applied = result.applied;
        assertTrue(applied.contains("table ps_country renamed to ps_countries"), applied.toString());
        assertTrue(applied.contains("ps_country.printable_name renamed to print_name"), applied.toString());
        assertTrue(applied.contains("ps_item.description renamed to details"), applied.toString());
        assertTrue(applied.contains("ps_country.name: varchar(80) NOT NULL -> varchar(90) NOT NULL"), applied.toString());
        assertEquals(4, applied.size(), applied.toString());

        Map<String, Object> after = Json.parseObject(ChartDbConverter.read(json));
        assertNull(table(after, "ps_country"));
        Map<String, Object> countries = table(after, "ps_countries"), country = table(before, "ps_country");
        // The same table: its id, place and colour; the renamed column keeps its id.
        assertEquals(country.get("id"), countries.get("id"));
        assertEquals(country.get("x"), countries.get("x"));
        assertEquals("#123456", countries.get("color"));
        assertEquals(field(country, "printable_name").get("id"), field(countries, "print_name").get("id"));
        Map<String, Object> item = table(after, "ps_item");
        assertEquals(field(table(before, "ps_item"), "description").get("id"), field(item, "details").get("id"));
        assertEquals("ko-KR-x-icu", field(item, "name").get("collation"));
        List<String> warnings = new ArrayList<String>();
        ChartDbIo.named(after, warnings);
        assertEquals(new ArrayList<String>(), warnings);

        // And back to the blueprint: nothing to change.
        ChartDbConverter.Result yaml = ChartDbConverter.sync(json, blueprint, drawing(), true);
        assertEquals(new ArrayList<String>(), yaml.applied);
        assertEquals(new ArrayList<String>(), yaml.differs);
    }

    @Test
    void namesUnlikeAreNoRename(@TempDir Path work) throws Exception {
        File blueprint = blueprint(work);
        File json = arranged(blueprint, work);
        File entity = new File(blueprint, "petstore/model/entity.yml");
        String text = ChartDbConverter.read(entity);
        // Country removed and a table of other columns added under a name nothing like it.
        String edited = text.replaceFirst("(?s)  Country:.*?printableName: string\\(80\\)!\\r?\\n",
                "  Shelf:\n    meta: entity\n    fields:\n      shelfId: long @id @sequence\n      label: string(20)\n");
        assertFalse(text.equals(edited));
        ChartDbConverter.write(entity, edited);

        ChartDbConverter.Result result = ChartDbConverter.toDiagram(blueprint, json, null, drawing(), json);

        assertTrue(result.applied.contains("table ps_country removed"), result.applied.toString());
        assertTrue(result.applied.contains("table ps_shelf added"), result.applied.toString());
    }

    private static void collectIds(Object node, Set<String> seen, List<String> twice) {
        if (node instanceof Map) {
            for (Map.Entry<?, ?> e : ((Map<?, ?>) node).entrySet()) {
                if ("type".equals(e.getKey())) continue;
                if ("id".equals(e.getKey())) {
                    if (!seen.add(String.valueOf(e.getValue()))) twice.add(String.valueOf(e.getValue()));
                } else {
                    collectIds(e.getValue(), seen, twice);
                }
            }
        } else if (node instanceof List) {
            for (Object o : (List<?>) node) collectIds(o, seen, twice);
        }
    }
}
