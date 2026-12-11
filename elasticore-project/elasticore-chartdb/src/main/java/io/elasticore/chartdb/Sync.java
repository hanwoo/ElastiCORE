package io.elasticore.chartdb;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Brings a diagram that was edited back into the blueprint it was drawn from.
 *
 * The blueprint is someone's source: annotations the diagram has no element for, comments, the files a
 * diagram never sees. So the blueprint is not written anew. The diagram the blueprint gives now is
 * worked out, the edited diagram is compared with it by name, and each difference is applied to the
 * one line that declares the fact - or, where no single line does, is reported and left alone:
 *
 * <pre>
 * a column added                  a field line at the end of the entity's fields
 * a column removed                its field line removed
 * NOT NULL, size, type            the type word of the field line: string(40)! -> string(60)
 * key, identity, unique           @id, @sequence, @unique on the field line
 * a table added                   an entity at the end of a model file of its domain
 * an index added or removed       @Index(...) on the entity's meta line
 * </pre>
 *
 * A column of an embedded value, an inherited column, a column or table the generated code makes on its
 * own (a join, audit or outbox table, a blind index), a removed table and a foreign key on columns that
 * stay are not applied. Afterwards the blueprint is read again and compared with the diagram once more:
 * what still differs is what was not applied, whatever the reason.
 *
 * Nothing differs: no file is written. What only the picture says - positions, colours, areas, notes -
 * is no difference: the blueprint does not carry it, and nothing is written beside it.
 */
final class Sync {

    static final class Outcome {
        /** Edits made, one a line: file:line, what. */
        final List<String> applied = new ArrayList<String>();
        /** Differences of the model that no line was changed for, and why. */
        final List<String> notApplied = new ArrayList<String>();
        /** What the diagram and the blueprint still differ in after the edits ({@link Structure}). */
        final List<String> remaining = new ArrayList<String>();
        final List<String> written = new ArrayList<String>();
        final List<String> dslMessages = new ArrayList<String>();
        /** Tables the generated code makes of an entity - audit tables - that follow an edit of it. */
        final List<String> followed = new ArrayList<String>();
    }

    private final File blueprintRoot;
    private final String architecture;
    private final ChartDbConverter.Drawing drawing;
    private Dialect dialect;
    private final Outcome outcome = new Outcome();
    private YamlModel yaml;
    private DslReader reader;
    private String database;

    private Sync(File blueprintRoot, ChartDbConverter.Drawing drawing) {
        this.blueprintRoot = blueprintRoot;
        this.architecture = drawing.architecture;
        this.drawing = drawing;
    }

    /**
     * @param named        the edited diagram ({@link ChartDbIo#named})
     * @param architecture the project's architecture and language, as for {@link DslReader#read}
     * @param dryRun       work out the edits and report them, write nothing
     */
    static Outcome run(Map<String, Object> named, long stamp, File blueprintRoot, String architecture, boolean dryRun)
            throws IOException {
        ChartDbConverter.Drawing drawing = new ChartDbConverter.Drawing();
        drawing.architecture = architecture;
        return run(named, stamp, blueprintRoot, drawing, dryRun);
    }

    /** @param drawing the options the diagram was written with (to-json); unsaid, the database is the diagram's */
    static Outcome run(Map<String, Object> named, long stamp, File blueprintRoot, ChartDbConverter.Drawing drawing,
                       boolean dryRun) throws IOException {
        Sync sync = new Sync(blueprintRoot, drawing);
        sync.apply(named, stamp, dryRun);
        return sync.outcome;
    }

    private void apply(Map<String, Object> incoming, long stamp, boolean dryRun) throws IOException {
        // The way the blueprint was drawn: what the command says, else the one the diagram differs least from -
        // for its database as a DDL is, or as the diagram a blueprint to-yaml wrote was.
        // The diagram is compared as a blueprint would hold it - to-yaml of it, read back - so what the
        // blueprint has no word for, or says in words of its own (varchar for character varying), is no edit.
        List<String> warnings = new ArrayList<String>();
        File said = null;
        try {
            said = java.nio.file.Files.createTempDirectory("chartdb-said").toFile();
            DslWriter.Options options = new DslWriter.Options();
            options.domain = "said";
            DslWriter writer = new DslWriter(incoming, options);
            writer.write();
            for (Map.Entry<String, String> e : writer.files.entrySet()) {
                ChartDbConverter.write(new File(said, e.getKey()), e.getValue());
            }
        } catch (RuntimeException e) {
            if (said != null) ChartDbConverter.deleteTree(said);
            said = null;
        }
        Map<String, Object> drawnAs = incoming;
        int fewest = Integer.MAX_VALUE;
        try {
            for (Dialect candidate : ChartDbConverter.dialects(drawing, incoming.get("databaseType"))) {
                DslReader r = DslReader.read(blueprintRoot, candidate, new ArrayList<String>(), null, architecture);
                Map<String, Object> as = incoming;
                if (said != null) {
                    try {
                        as = effective(r.diagram(), incoming,
                                DslReader.read(said, candidate, new ArrayList<String>(), null, architecture).diagram());
                    } catch (RuntimeException e) {
                        as = incoming;
                    }
                }
                int n = Structure.differences(Structure.lines(r.diagram()), Structure.lines(as)).size();
                if (n < fewest) {
                    fewest = n;
                    dialect = candidate;
                    reader = r;
                    drawnAs = as;
                }
            }
        } finally {
            if (said != null) ChartDbConverter.deleteTree(said);
        }
        incoming = drawnAs;
        database = dialect.chartDbType();
        Map<String, Object> base = reader.diagram();
        yaml = YamlModel.read(blueprintRoot);

        if (!Structure.lines(base).equals(Structure.lines(incoming))) {
            tables(base, incoming);
            if (!dryRun) {
                for (YamlModel.Source s : yaml.sources) {
                    if (!s.dirty) continue;
                    s.write();
                    outcome.written.add(s.file.getPath());
                }
            }
        }

        // Read again, as the generator will: what still differs was not applied.
        Map<String, Object> after = base;
        DslReader again = reader;
        if (!outcome.written.isEmpty()) {
            again = DslReader.read(blueprintRoot, dialect, warnings, null, architecture);
            after = again.diagram();
        }
        outcome.dslMessages.addAll(again.dslMessages);
        incoming = settled(incoming, after, again);
        outcome.remaining.addAll(Structure.differences(Structure.lines(after), Structure.lines(incoming)));
    }

    /**
     * The diagram with the tables no entity declares as the blueprint now gives them. An audit table has
     * the columns of its entity: a column added to the entity is one more in it, which nobody drew.
     * That is no difference to report, and nothing to keep - so those tables are taken
     * from the blueprint, where they were drawn kept where they were.
     */
    private Map<String, Object> settled(Map<String, Object> incoming, Map<String, Object> after, DslReader again) {
        Map<String, Map<String, Object>> drawn = byKey(incoming), made = byKey(after);
        List<Object> tables = new ArrayList<Object>();
        Set<String> redrawn = new LinkedHashSet<String>();
        for (Map.Entry<String, Map<String, Object>> e : drawn.entrySet()) {
            Map<String, Object> t = e.getValue(), now = made.get(e.getKey());
            if (now != null && !again.tableEntity.containsKey(e.getKey()) && !structure(t).equals(structure(now))) {
                Map<String, Object> copy = new LinkedHashMap<String, Object>(t);
                copy.put("fields", now.get("fields"));
                copy.put("indexes", now.get("indexes"));
                t = copy;
                redrawn.add(e.getKey());
            }
            tables.add(t);
        }
        for (Map.Entry<String, Map<String, Object>> e : made.entrySet()) {
            if (drawn.containsKey(e.getKey()) || again.tableEntity.containsKey(e.getKey())) continue;
            tables.add(e.getValue());
            redrawn.add(e.getKey());
        }
        if (redrawn.isEmpty()) return incoming;
        for (String key : redrawn) {
            outcome.followed.add(key + ": the generated code makes this table; it is as the blueprint now gives it");
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>(incoming);
        out.put("tables", tables);
        // The foreign keys of a table that is new here come with it.
        List<Object> relationships = new ArrayList<Object>(ChartDbIo.list(incoming.get("relationships")));
        for (Map<String, Object> r : ChartDbIo.maps(after.get("relationships"))) {
            boolean ofNew = false;
            for (String side : new String[]{"sourceTable", "targetTable"}) {
                String key = Names.key(r.get(side.replace("Table", "Schema")), String.valueOf(r.get(side)));
                ofNew |= redrawn.contains(key) && !drawn.containsKey(key);
            }
            if (ofNew) relationships.add(r);
        }
        out.put("relationships", relationships);
        return out;
    }

    private static Set<String> structure(Map<String, Object> table) {
        Set<String> out = new TreeSet<String>();
        for (Map<String, Object> f : ChartDbIo.maps(table.get("fields"))) out.add(f.get("name") + " " + Structure.column(f));
        out.addAll(Structure.indexes(table).keySet());
        return out;
    }

    // ---- tables --------------------------------------------------------------------------------

    private void tables(Map<String, Object> base, Map<String, Object> incoming) {
        Map<String, Map<String, Object>> before = byKey(base), now = byKey(incoming);
        for (String key : before.keySet()) {
            if (now.containsKey(key)) {
                // A table the generated code makes of an entity follows that entity; see settled().
                if (!reader.tableEntity.containsKey(key)) continue;
                columns(key, before.get(key), now.get(key));
                indexes(key, before.get(key), now.get(key));
            } else {
                String[] entity = reader.tableEntity.get(key);
                outcome.notApplied.add("table " + key + " removed: " + (entity == null
                        ? "the generated code makes this table, no entity declares it"
                        : "remove the entity " + entity[1] + " (" + entity[0] + ") yourself - other entities, DTOs"
                        + " and rules may name it"));
            }
        }
        for (String key : now.keySet()) if (!before.containsKey(key)) added(key, now.get(key), incoming);
    }

    private static Map<String, Map<String, Object>> byKey(Map<String, Object> diagram) {
        Map<String, Map<String, Object>> out = new LinkedHashMap<String, Map<String, Object>>();
        for (Map<String, Object> t : ChartDbIo.maps(diagram.get("tables"))) {
            out.put(Names.key(t.get("schema"), String.valueOf(t.get("name"))), t);
        }
        return out;
    }

    private static Map<String, Map<String, Object>> fields(Map<String, Object> table) {
        Map<String, Map<String, Object>> out = new LinkedHashMap<String, Map<String, Object>>();
        for (Map<String, Object> f : ChartDbIo.maps(table.get("fields"))) out.put(String.valueOf(f.get("name")), f);
        return out;
    }

    // ---- columns -------------------------------------------------------------------------------

    private void columns(String key, Map<String, Object> before, Map<String, Object> now) {
        Map<String, Map<String, Object>> was = fields(before), is = fields(now);
        Map<String, String[]> origin = reader.origin.get(key);
        String[] own = reader.tableEntity.get(key);
        for (Map.Entry<String, Map<String, Object>> e : was.entrySet()) {
            String column = e.getKey();
            String at = key + "." + column;
            String[] from = origin == null ? null : origin.get(column);
            if (!is.containsKey(column)) {
                YamlModel.EntityLines lines = editable(at, from, "removed");
                if (lines == null) continue;
                int line = lines.fields.get(from[2]);
                String text = lines.source.lines.remove(line);
                lines.source.dirty = true;
                outcome.applied.add(where(lines, line) + " removed: " + text.trim());
                yaml.reindex(lines.source);
                continue;
            }
            Map<String, Object> a = e.getValue(), b = is.get(column);
            if (Structure.column(a).equals(Structure.column(b))) continue;
            YamlModel.EntityLines lines = editable(at, from, "changed (" + Structure.column(a) + " -> " + Structure.column(b) + ")");
            if (lines == null) continue;
            int line = lines.fields.get(from[2]);
            YamlModel.FieldLine f = YamlModel.field(lines.source.lines.get(line));
            if (f == null || !f.plain) {
                outcome.notApplied.add(at + " changed: its line is one quoted value, edit it yourself");
                continue;
            }
            String old = f.type + f.tail;
            boolean reference = "reference".equals(from[3]);
            if (!same(a, b, "nullable")) f.type = YamlModel.required(f.type, Boolean.FALSE.equals(b.get("nullable")));
            if (!Structure.type(a).equals(Structure.type(b))) {
                if (reference) {
                    outcome.notApplied.add(at + ": the type of a reference's column is its target's key's ("
                            + Structure.type(a) + " -> " + Structure.type(b) + ")");
                } else {
                    retype(at, f, a, b);
                }
            }
            if (!reference) {
                if (!same(a, b, "primaryKey")) f.tail = flag(f.tail, "id", Boolean.TRUE.equals(b.get("primaryKey")));
                if (!same(a, b, "increment")) f.tail = flag(f.tail, "sequence", Boolean.TRUE.equals(b.get("increment")));
            }
            boolean key2 = Boolean.TRUE.equals(b.get("primaryKey"));
            if (!key2 && !same(a, b, "unique")) f.tail = flag(f.tail, "unique", Boolean.TRUE.equals(b.get("unique")));
            if (!old.equals(f.type + f.tail)) {
                lines.source.lines.set(line, f.text());
                lines.source.dirty = true;
                outcome.applied.add(where(lines, line) + " " + from[1] + "." + from[2] + ": " + old.trim() + "  ->  "
                        + (f.type + f.tail).trim());
            }
        }
        for (Map.Entry<String, Map<String, Object>> e : is.entrySet()) {
            if (was.containsKey(e.getKey())) continue;
            String at = key + "." + e.getKey();
            YamlModel.EntityLines lines = own == null ? null : yaml.entity(own[0], own[1]);
            if (lines == null || lines.lastField < 0) {
                outcome.notApplied.add(at + " added: " + (own == null ? "the generated code makes this table, no entity"
                        + " declares it" : "the entity " + own[1] + " was not found in the model files"));
                continue;
            }
            String text = lines.fieldIndent + fieldLine(e.getValue(), null);
            lines.source.lines.add(lines.lastField + 1, text);
            lines.source.dirty = true;
            outcome.applied.add(where(lines, lines.lastField + 1) + " added: " + text.trim());
            yaml.reindex(lines.source);
        }
    }

    private static boolean same(Map<String, Object> a, Map<String, Object> b, String key) {
        return Boolean.TRUE.equals(a.get(key)) == Boolean.TRUE.equals(b.get(key));
    }

    private static String flag(String tail, String annotation, boolean on) {
        return on ? YamlModel.with(tail, annotation) : YamlModel.without(tail, annotation);
    }

    /** The entity lines a column's own field is on, or null with the reason reported. */
    private YamlModel.EntityLines editable(String at, String[] from, String what) {
        if (from == null) {
            outcome.notApplied.add(at + " " + what + ": the generated code makes this column, no field declares it");
            return null;
        }
        if ("embedded".equals(from[3])) {
            outcome.notApplied.add(at + " " + what + ": it is a column of the value " + from[1] + ", in every table that"
                    + " embeds one - change " + from[1] + "." + from[2] + " yourself");
            return null;
        }
        if ("inherited".equals(from[4])) {
            outcome.notApplied.add(at + " " + what + ": it is inherited from " + from[1] + ", as in every table that"
                    + " extends it - change " + from[1] + "." + from[2] + " yourself");
            return null;
        }
        YamlModel.EntityLines lines = yaml.entity(from[0], from[1]);
        if (lines == null || !lines.fields.containsKey(from[2])) {
            outcome.notApplied.add(at + " " + what + ": the line of " + from[1] + "." + from[2] + " was not found");
            return null;
        }
        return lines;
    }

    private static String where(YamlModel.EntityLines lines, int line) {
        return lines.source.file.getParentFile().getParentFile().getName() + "/model/" + lines.source.file.getName()
                + ":" + (line + 1);
    }

    /** Another type or size on a field line: the DSL's word for it where it has one. */
    private void retype(String at, YamlModel.FieldLine f, Map<String, Object> a, Map<String, Object> b) {
        String[] word = dslWord(b);
        if (word == null) {
            outcome.notApplied.add(at + ": " + Structure.type(a) + " -> " + Structure.type(b) + " - the DSL has no"
                    + " type for it; say it with @columnDef yourself");
            return;
        }
        String idA = SqlTypes.normalize(String.valueOf(ChartDbIo.map(a.get("type")).get("id")));
        String idB = SqlTypes.normalize(String.valueOf(ChartDbIo.map(b.get("type")).get("id")));
        if (idA.equals(idB)) {
            // The same type, another size: the word the author wrote stays (money, quantity, an enum's name).
            f.type = YamlModel.sized(f.type, word[1]);
        } else {
            f.type = YamlModel.named(f.type, word[0], word[1]);
        }
    }

    /** {type word, size or null} for a column, or null where the database's type is none the DSL names. */
    private String[] dslWord(Map<String, Object> column) {
        // A diagram of another of the DDL's databases: the DSL type the generator declares exactly so.
        if (dialect.ddl != null && dialect.ddl != io.elasticore.base.model.pub.rules.schema.Database.POSTGRESQL) {
            return Boolean.TRUE.equals(column.get("isArray")) ? null : dialect.dslWord(column);
        }
        String id = SqlTypes.normalize(String.valueOf(ChartDbIo.map(column.get("type")).get("id")));
        if (Boolean.TRUE.equals(column.get("isArray"))) return null;
        String dsl = SqlTypes.dslOf(database, id);
        if (dsl == null || !SqlTypes.normalize(SqlTypes.canonical(database, dsl)).equals(id)) return null;
        String size = null;
        if (SqlTypes.STRING.equals(dsl) && column.get("characterMaximumLength") != null) {
            size = String.valueOf(column.get("characterMaximumLength"));
        } else if (SqlTypes.DECIMAL.equals(dsl) && column.get("precision") != null) {
            size = column.get("precision") + "." + (column.get("scale") == null ? 0 : column.get("scale"));
        }
        return new String[]{dsl, size};
    }

    /** A value field's line for a column: {@code name: type(size)! @id @sequence @unique}. */
    private String fieldLine(Map<String, Object> column, String comment) {
        String name = String.valueOf(column.get("name"));
        String field = Names.field(name);
        String[] word = dslWord(column);
        StringBuilder line = new StringBuilder(field).append(": ");
        if (word == null) {
            // A type the DSL does not name: the nearest word, and the column's definition beside it.
            line.append("string");
        } else {
            line.append(word[0]).append(word[1] == null ? "" : "(" + word[1] + ")");
        }
        boolean key = Boolean.TRUE.equals(column.get("primaryKey"));
        if (Boolean.FALSE.equals(column.get("nullable")) && !key) line.append('!');
        if (word == null) line.append(" @columnDef('").append(Structure.type(column).toLowerCase()).append("')");
        if (key) line.append(" @id");
        if (Boolean.TRUE.equals(column.get("increment"))) line.append(" @sequence");
        if (!Names.snake(field).equals(name)) line.append(" @Column(name=\"").append(name).append("\")");
        if (Boolean.TRUE.equals(column.get("unique")) && !key) line.append(" @unique");
        return line.toString();
    }

    // ---- indexes -------------------------------------------------------------------------------

    private void indexes(String key, Map<String, Object> before, Map<String, Object> now) {
        Map<String, Map<String, Object>> was = Structure.indexes(before), is = Structure.indexes(now);
        String[] own = reader.tableEntity.get(key);
        YamlModel.EntityLines lines = own == null ? null : yaml.entity(own[0], own[1]);
        for (Map.Entry<String, Map<String, Object>> e : is.entrySet()) {
            if (was.containsKey(e.getKey())) continue;
            Map<String, Object> ix = e.getValue();
            List<Object> columns = ChartDbIo.list(ix.get("fields"));
            boolean unique = Boolean.TRUE.equals(ix.get("unique"));
            String name = String.valueOf(ix.get("name"));
            // A unique index on one column is what @unique on its field makes; the field's line says that.
            if (unique && columns.size() == 1 && Boolean.TRUE.equals(fields(now).get(String.valueOf(columns.get(0))).get("unique"))
                    && name.equals(io.elasticore.base.model.pub.rules.schema.Table.constraintName("uk_",
                    String.valueOf(now.get("name")), String.valueOf(columns.get(0))))) continue;
            if (lines == null || lines.meta < 0 || name.isEmpty() || !name.matches("[A-Za-z0-9_]+")) {
                outcome.notApplied.add("index " + e.getKey() + " of " + key + " added: "
                        + (lines == null ? "no entity declares this table" : "an index needs a plain name to be declared"));
                continue;
            }
            StringBuilder list = new StringBuilder();
            for (Object c : columns) list.append(list.length() > 0 ? "," : "").append(c);
            String annotation = " @Index(name=\"" + name + "\", columnList=\"" + list + "\"" + (unique ? ", unique=\"true\"" : "") + ")";
            String meta = lines.source.lines.get(lines.metaEnd);
            // Before the label: -- starts it, and what follows is no annotation.
            int label = meta.indexOf(" -- ");
            lines.source.lines.set(lines.metaEnd, label < 0 ? meta + annotation : meta.substring(0, label) + annotation + meta.substring(label));
            lines.source.dirty = true;
            outcome.applied.add(where(lines, lines.metaEnd) + " " + own[1] + ":" + annotation);
        }
        for (Map.Entry<String, Map<String, Object>> e : was.entrySet()) {
            if (is.containsKey(e.getKey())) continue;
            String name = String.valueOf(e.getValue().get("name"));
            boolean done = false;
            for (int i = lines == null || lines.meta < 0 ? 1 : lines.meta; lines != null && i <= lines.metaEnd; i++) {
                String meta = lines.source.lines.get(i);
                String without = meta.replaceAll("\\s+@(?i:Index|idx)\\(\\s*name\\s*=\\s*\"" + java.util.regex.Pattern.quote(name) + "\"[^)]*\\)", "");
                if (without.equals(meta)) continue;
                lines.source.lines.set(i, without);
                lines.source.dirty = true;
                outcome.applied.add(where(lines, i) + " " + own[1] + ": @Index " + name + " removed");
                done = true;
            }
            if (!done) {
                outcome.notApplied.add("index " + e.getKey() + " of " + key + " removed: no @Index line declares it"
                        + " - it comes of @unique, @login or a one-to-one reference");
            }
        }
    }

    // ---- a table added -------------------------------------------------------------------------

    private void added(String key, Map<String, Object> table, Map<String, Object> incoming) {
        // In the domain the diagram draws it in - an area named as a domain - or the first there is.
        String domain = null;
        Object area = table.get("parentArea");
        List<Map<String, Object>> areas = ChartDbIo.maps(incoming.get("areas"));
        if (area instanceof Number && ((Number) area).intValue() < areas.size()) {
            String name = String.valueOf(areas.get(((Number) area).intValue()).get("name"));
            if (reader.prefixes.containsKey(name)) domain = name;
        }
        String name = String.valueOf(table.get("name"));
        if (domain == null) {
            // The domain whose table prefix the name has, the longest first.
            for (Map.Entry<String, String> p : reader.prefixes.entrySet()) {
                if (!p.getValue().isEmpty() && name.startsWith(p.getValue())
                        && (domain == null || p.getValue().length() > reader.prefixes.get(domain).length())) domain = p.getKey();
            }
        }
        if (domain == null && !reader.prefixes.isEmpty()) domain = reader.prefixes.keySet().iterator().next();
        YamlModel.Source target = null;
        YamlModel.EntityLines like = null;
        for (YamlModel.EntityLines e : yaml.entities.values()) {
            if (e.domain.equals(domain)) {
                target = e.source;
                like = e;
            }
        }
        if (target == null) {
            outcome.notApplied.add("table " + key + " added: no model file with an entity to put it beside");
            return;
        }
        String prefix = reader.prefixes.get(domain);
        String bare = name.startsWith(prefix) ? name.substring(prefix.length()) : name;
        String entity = Names.pascal(bare);
        if (yaml.entity(domain, entity) != null) {
            outcome.notApplied.add("table " + key + " added: the domain " + domain + " already has an entity " + entity);
            return;
        }
        String header = like.source.lines.get(like.header);
        String entityIndent = header.substring(0, header.length() - header.replaceAll("^\\s+", "").length());
        String inner = like.meta >= 0 ? indentOf(like.source.lines.get(like.meta)) : entityIndent + "  ";
        String fieldIndent = like.fieldIndent != null ? like.fieldIndent : inner + "  ";
        StringBuilder meta = new StringBuilder("meta: entity");
        if (!Names.snake(entity).equals(bare)) meta.append(" @table(").append(bare).append(')');
        if (table.get("schema") != null) meta.append(" @schema(").append(table.get("schema")).append(')');
        for (Map<String, Object> ix : Structure.indexes(table).values()) {
            StringBuilder list = new StringBuilder();
            for (Object c : ChartDbIo.list(ix.get("fields"))) list.append(list.length() > 0 ? "," : "").append(c);
            if (String.valueOf(ix.get("name")).matches("[A-Za-z0-9_]+")) {
                meta.append(" @Index(name=\"").append(ix.get("name")).append("\", columnList=\"").append(list).append('"')
                        .append(Boolean.TRUE.equals(ix.get("unique")) ? ", unique=\"true\"" : "").append(')');
            }
        }
        List<String> block = new ArrayList<String>();
        // A blank line between entities, as the file has them.
        if (!target.lines.isEmpty() && !target.lines.get(target.lines.size() - 1).trim().isEmpty()) block.add("");
        block.add(entityIndent + entity + ":");
        block.add(inner + meta);
        block.add(inner + "fields:");
        for (Map<String, Object> column : ChartDbIo.maps(table.get("fields"))) {
            block.add(fieldIndent + fieldLine(column, null));
        }
        int at = target.lines.size();
        target.lines.addAll(block);
        target.dirty = true;
        outcome.applied.add(domain + "/model/" + target.file.getName() + ":" + (at + 1) + " added: entity " + entity
                + " (" + ChartDbIo.maps(table.get("fields")).size() + " field(s))");
        yaml.reindex(target);
    }

    private static String indentOf(String line) {
        return line.substring(0, line.length() - line.replaceAll("^\\s+", "").length());
    }

    /** The structural facts of a diagram, a line each, for two diagrams to be compared by. */
    /**
     * The edited diagram as far as it is the blueprint's business. Each element is the diagram's - but one
     * the blueprint already says as it would say the diagram's ({@code said}: the diagram to-yaml, read
     * back) is the blueprint's, being no edit; and one the blueprint cannot hold at all is left out.
     *
     * @param blueprint the diagram the blueprint gives now
     * @param drawn     the diagram as it was edited
     * @param said      the edited diagram as a blueprint would hold it
     */
    static Map<String, Object> effective(Map<String, Object> blueprint, Map<String, Object> drawn,
                                         Map<String, Object> said) {
        // An unquoted name is no other for its case: ChartDB's User is the blueprint's user.
        Map<String, Map<String, Object>> mine = folded(byKey(blueprint)), as = folded(byKey(said));
        List<Object> tables = new ArrayList<Object>();
        for (Map<String, Object> t : ChartDbIo.maps(drawn.get("tables"))) {
            String key = Names.key(t.get("schema"), String.valueOf(t.get("name")));
            Map<String, Object> bt = mine.get(key), st = as.get(key);
            if (bt == null) {
                if (st != null) tables.add(t);          // a table added the blueprint can hold
                continue;
            }
            Map<String, Object> copy = new LinkedHashMap<String, Object>(t);
            copy.put("name", bt.get("name"));
            copy.put("schema", bt.get("schema"));
            Map<String, Map<String, Object>> bf = fieldsByName(bt), sf = st == null
                    ? new LinkedHashMap<String, Map<String, Object>>() : fieldsByName(st);
            List<Object> fields = new ArrayList<Object>();
            for (Map<String, Object> f : ChartDbIo.maps(t.get("fields"))) {
                String name = String.valueOf(f.get("name"));
                Map<String, Object> b = bf.get(name), x = sf.get(name);
                if (b == null) {
                    if (st == null || x != null) fields.add(f);
                } else if (Structure.column(f).equals(Structure.column(b))) {
                    fields.add(b);
                } else if (x != null && Structure.column(x).equals(Structure.column(b))) {
                    fields.add(b);
                } else {
                    Map<String, Object> edited = new LinkedHashMap<String, Object>(f);
                    edited.put("name", b.get("name"));
                    fields.add(edited);
                }
            }
            copy.put("fields", fields);
            Map<String, Map<String, Object>> drawnIndexes = Structure.indexes(t), blueprintIndexes = Structure.indexes(bt);
            Map<String, Map<String, Object>> saidIndexes = st == null
                    ? new LinkedHashMap<String, Map<String, Object>>() : Structure.indexes(st);
            List<Object> indexes = new ArrayList<Object>();
            for (Map<String, Object> i : ChartDbIo.maps(t.get("indexes"))) {
                if (Boolean.TRUE.equals(i.get("isPrimaryKey"))) indexes.add(i);
            }
            for (Map.Entry<String, Map<String, Object>> e : drawnIndexes.entrySet()) {
                if (blueprintIndexes.containsKey(e.getKey()) || st == null || saidIndexes.containsKey(e.getKey())) {
                    indexes.add(e.getValue());
                }
            }
            for (Map.Entry<String, Map<String, Object>> e : blueprintIndexes.entrySet()) {
                if (!drawnIndexes.containsKey(e.getKey()) && saidIndexes.containsKey(e.getKey())) indexes.add(e.getValue());
            }
            copy.put("indexes", indexes);
            tables.add(copy);
        }
        Set<String> blueprintRelations = relationLines(blueprint), saidRelations = relationLines(said);
        List<Object> relationships = new ArrayList<Object>();
        Set<String> drawnRelations = new java.util.TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        Map<String, Map<String, Object>> blueprintByLine =
                new java.util.TreeMap<String, Map<String, Object>>(String.CASE_INSENSITIVE_ORDER);
        for (Map<String, Object> r : ChartDbIo.maps(blueprint.get("relationships"))) blueprintByLine.put(relationLine(r), r);
        for (Map<String, Object> r : ChartDbIo.maps(drawn.get("relationships"))) {
            String line = relationLine(r);
            drawnRelations.add(line);
            if (blueprintRelations.contains(line)) relationships.add(blueprintByLine.get(line));
            else if (saidRelations.contains(line)) relationships.add(r);
        }
        for (Map<String, Object> r : ChartDbIo.maps(blueprint.get("relationships"))) {
            String line = relationLine(r);
            if (!drawnRelations.contains(line) && saidRelations.contains(line)) relationships.add(r);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>(drawn);
        out.put("tables", tables);
        out.put("relationships", relationships);
        return out;
    }

    private static Map<String, Map<String, Object>> folded(Map<String, Map<String, Object>> byKey) {
        Map<String, Map<String, Object>> out = new java.util.TreeMap<String, Map<String, Object>>(String.CASE_INSENSITIVE_ORDER);
        out.putAll(byKey);
        return out;
    }

    private static Map<String, Map<String, Object>> fieldsByName(Map<String, Object> table) {
        Map<String, Map<String, Object>> out = new java.util.TreeMap<String, Map<String, Object>>(String.CASE_INSENSITIVE_ORDER);
        for (Map<String, Object> f : ChartDbIo.maps(table.get("fields"))) out.put(String.valueOf(f.get("name")), f);
        return out;
    }

    private static Set<String> relationLines(Map<String, Object> named) {
        Set<String> out = new java.util.TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (Map<String, Object> r : ChartDbIo.maps(named.get("relationships"))) out.add(relationLine(r));
        return out;
    }

    private static String relationLine(Map<String, Object> r) {
        Map<String, Object> one = new LinkedHashMap<String, Object>();
        List<Object> list = new ArrayList<Object>();
        list.add(r);
        one.put("relationships", list);
        return Structure.lines(one).iterator().next();
    }

    static final class Structure {

        private Structure() {
        }

        /** A column's type as text: varchar(40), numeric(12,2), timestamptz. */
        static String type(Map<String, Object> f) {
            String id = SqlTypes.normalize(String.valueOf(ChartDbIo.map(f.get("type")).get("id")));
            StringBuilder type = new StringBuilder(id);
            if (f.get("characterMaximumLength") != null) {
                type.append('(').append(f.get("characterMaximumLength")).append(')');
            } else if (f.get("scale") != null) {
                type.append('(').append(f.get("precision")).append(',').append(f.get("scale")).append(')');
            } else if (f.get("precision") != null) {
                type.append('(').append(f.get("precision")).append(')');
            }
            else {
                // A size ChartDB's export would drop is in the type's name: varchar2(50 char), datetime2(6).
                String name = Dialect.withoutIdentity(String.valueOf(ChartDbIo.map(f.get("type")).get("name")).toLowerCase());
                if (name.indexOf('(') > 0) type.append(name.substring(name.indexOf('(')));
            }
            if (Boolean.TRUE.equals(f.get("isArray"))) type.append("[]");
            return type.toString();
        }

        /** What of a column is the model's: its type and size, NOT NULL, key, identity, unique. */
        static String column(Map<String, Object> f) {
            boolean key = Boolean.TRUE.equals(f.get("primaryKey"));
            return type(f) + (Boolean.TRUE.equals(f.get("increment")) ? " identity" : "")
                    + (Boolean.FALSE.equals(f.get("nullable")) || key ? " not null" : "") + (key ? " key" : "")
                    + (!key && Boolean.TRUE.equals(f.get("unique")) ? " unique" : "");
        }

        /** The indexes of a table that are not its key's, by what they are: "unique (a, b)". */
        static Map<String, Map<String, Object>> indexes(Map<String, Object> table) {
            Map<String, Map<String, Object>> out = new LinkedHashMap<String, Map<String, Object>>();
            for (Map<String, Object> i : ChartDbIo.maps(table.get("indexes"))) {
                if (Boolean.TRUE.equals(i.get("isPrimaryKey"))) continue;
                out.put((Boolean.TRUE.equals(i.get("unique")) ? "unique " : "") + i.get("name") + " "
                        + ChartDbIo.list(i.get("fields")), i);
            }
            return out;
        }

        static Set<String> lines(Map<String, Object> named) {
            Set<String> out = new TreeSet<String>();
            for (Map<String, Object> t : ChartDbIo.maps(named.get("tables"))) {
                String table = Names.key(t.get("schema"), String.valueOf(t.get("name")));
                out.add("table " + table);
                for (Map<String, Object> f : ChartDbIo.maps(t.get("fields"))) {
                    out.add("column " + table + "." + f.get("name") + " " + column(f));
                }
                for (String index : indexes(t).keySet()) out.add("index " + table + " " + index);
            }
            for (Map<String, Object> r : ChartDbIo.maps(named.get("relationships"))) {
                boolean manyToOne = "many".equals(r.get("sourceCardinality")) && "one".equals(r.get("targetCardinality"));
                if ("many".equals(r.get("sourceCardinality")) && "many".equals(r.get("targetCardinality"))) {
                    out.add("many to many " + r.get("sourceTable") + "." + r.get("sourceField") + " - " + r.get("targetTable")
                            + "." + r.get("targetField"));
                    continue;
                }
                // As ChartDB's SQL export reads a relationship: the many side holds the key, else the target.
                String holder = String.valueOf(r.get(manyToOne ? "sourceTable" : "targetTable"));
                String to = String.valueOf(r.get(manyToOne ? "targetTable" : "sourceTable"));
                out.add("foreign key " + holder + "." + r.get(manyToOne ? "sourceField" : "targetField") + " -> " + to
                        + "." + r.get(manyToOne ? "targetField" : "sourceField"));
            }
            return out;
        }

        /** "- line": in the blueprint only. "+ line": in the diagram only. */
        static List<String> differences(Set<String> blueprint, Set<String> diagram) {
            List<String> out = new ArrayList<String>();
            for (String l : blueprint) if (!diagram.contains(l)) out.add("- " + l);
            for (String l : diagram) if (!blueprint.contains(l)) out.add("+ " + l);
            return out;
        }
    }
}
