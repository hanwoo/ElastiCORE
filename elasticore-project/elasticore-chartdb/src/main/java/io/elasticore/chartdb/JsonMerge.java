package io.elasticore.chartdb;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * A blueprint's diagram brought into a diagram file that already exists (to-json --base).
 *
 * The file is someone's diagram: where its tables are, their colours, its areas and notes, the ids
 * ChartDB gave its elements, and what a database knows that the DSL has no word for - an index's type,
 * a collation, a check constraint, a relationship's name. So it is not written anew. The diagram the
 * blueprint gives now is compared with it by name, and only what the model changed is changed in it:
 *
 * <pre>
 * a table, column, index, relationship the blueprint added      added (a new table under the picture)
 * one it no longer has                                          removed
 * a column's type, size, NOT NULL, key, identity, unique        changed on that column
 * an index's columns or uniqueness, a relationship's cardinality changed on it
 * a comment or a DEFAULT, where the blueprint is drawn with them   changed
 * </pre>
 *
 * Everything else of the file - and the file's own order of tables and columns - stays as it is. With
 * nothing changed the merge gives the file back unchanged.
 *
 * A table or column the blueprint renamed is renamed in the file ({@link Renames}): it keeps its id, its
 * place, its colour and its relationships, and what else changed of it is changed as of any other.
 *
 * Only what the blueprint changed is a change. The blueprint cannot say all a diagram says, nor say it in
 * ChartDB's words - timestamp_with_time_zone is timestamptz to it, a many-to-many relationship a join
 * table. So the file is also read as a blueprint would hold it (to-yaml, then read back: "the file as the
 * blueprint says it"), and an element the blueprint gives as it would give the file's is unchanged: the
 * file's stays, in the file's words. An element the blueprint cannot hold at all - one the file as the
 * blueprint says it does not have either - is the file's alone and stays too.
 *
 * Without that reading, what says one fact in two ways is still no change: serial and an int with
 * identity, a key column's UNIQUE, a column's UNIQUE and the unique index the blueprint gives it, ChartDB's
 * primary key index, a view's key (a view has none; the DSL needs one), and a many-to-many relationship
 * and the join table the blueprint gives it.
 */
final class JsonMerge {

    /** What the model says of a column: taken from the blueprint, put or removed. */
    static final List<String> FIELD_MODEL = Arrays.asList("type", "primaryKey", "unique", "nullable", "increment",
            "isArray", "characterMaximumLength", "precision", "scale");
    /** What the blueprint says of a column only when it is drawn with it (comments, defaults): put, never removed. */
    static final List<String> FIELD_OPTIONAL = Arrays.asList("default", "comments");
    static final List<String> TABLE_OPTIONAL = Arrays.asList("comments", "isView");
    private static final List<String> FLAGS = Arrays.asList("primaryKey", "unique", "increment", "isArray");

    static final class Outcome {
        Map<String, Object> diagram;
        /** What was changed, one a line. Empty: the file is the blueprint's already. */
        final List<String> changes = new ArrayList<String>();
    }

    private final Map<String, Object> base;
    private Map<String, Object> derived;
    private final long stamp;
    private final Outcome outcome = new Outcome();
    private final Set<String> usedIds = new HashSet<String>();
    private long nextId = 1;

    // The derived file's ids, by what they name.
    private final Map<String, String> derivedTableKey = new HashMap<String, String>();
    private final Map<String, String> derivedFieldName = new HashMap<String, String>();
    // The result's: table key -> id, table key + '\n' + field -> id.
    // Names are matched as they are written, case and all.
    private final Map<String, String> tableId = new TreeMap<String, String>(Keys.NAMES);
    private final Map<String, String> fieldId = new TreeMap<String, String>(Keys.NAMES);
    private final Map<String, String> baseTableKey = new HashMap<String, String>();
    private final Map<String, String> baseFieldName = new HashMap<String, String>();
    private final Map<String, String> baseTableOfField = new HashMap<String, String>();

    /** The file as the blueprint says it: by table key, and its fields' and tables' names by id. Null: not read. */
    private final Map<String, Object> said;
    private final Map<String, Map<String, Object>> saidTables =
            new TreeMap<String, Map<String, Object>>(Keys.NAMES);
    private final Map<String, String> saidTableKey = new HashMap<String, String>();
    private final Map<String, String> saidFieldName = new HashMap<String, String>();

    private final Map<String, Object> derivedNamedOriginal;

    private JsonMerge(Map<String, Object> base, Map<String, Object> derivedNamed, Map<String, Object> saidNamed,
                      long stamp) {
        this.base = base;
        this.derivedNamedOriginal = derivedNamed;
        this.derived = ChartDbIo.diagram(derivedNamed, stamp);
        this.said = saidNamed == null ? null : ChartDbIo.diagram(saidNamed, stamp);
        this.stamp = stamp;
    }

    /**
     * @param base         the diagram file as it is (raw, with its ids)
     * @param derivedNamed what the blueprint gives now ({@link DslReader#diagram}, named)
     * @param stamp        the createdAt of what is added
     */
    static Outcome merge(Map<String, Object> base, Map<String, Object> derivedNamed, long stamp) {
        return merge(base, derivedNamed, null, stamp);
    }

    /**
     * @param saidNamed the file as the blueprint says it: what a blueprint to-yaml wrote of the file gives
     *                  ({@link DslReader#diagram}, named), or null
     */
    static Outcome merge(Map<String, Object> base, Map<String, Object> derivedNamed, Map<String, Object> saidNamed,
                         long stamp) {
        JsonMerge m = new JsonMerge(base, derivedNamed, saidNamed, stamp);
        m.run();
        return m.outcome;
    }

    private void run() {
        collectIds(base);
        if (said != null) {
            for (Map<String, Object> t : ChartDbIo.maps(said.get("tables"))) saidTables.put(Names.key(t.get("schema"), t.get("name")), t);
        }
        Renames renames = renames();
        if (!renames.isEmpty()) derived = renamedBack(derived, renames);
        for (Map<String, Object> t : ChartDbIo.maps(derived.get("tables"))) {
            String key = Names.key(t.get("schema"), t.get("name"));
            derivedTableKey.put(String.valueOf(t.get("id")), key);
            for (Map<String, Object> f : ChartDbIo.maps(t.get("fields"))) {
                derivedFieldName.put(String.valueOf(f.get("id")), String.valueOf(f.get("name")));
            }
        }
        if (said != null) {
            for (Map<String, Object> t : ChartDbIo.maps(said.get("tables"))) {
                String key = Names.key(t.get("schema"), t.get("name"));
                saidTables.put(key, t);
                saidTableKey.put(String.valueOf(t.get("id")), key);
                for (Map<String, Object> f : ChartDbIo.maps(t.get("fields"))) {
                    saidFieldName.put(String.valueOf(f.get("id")), String.valueOf(f.get("name")));
                }
            }
        }
        for (Map<String, Object> t : ChartDbIo.maps(base.get("tables"))) {
            baseTableKey.put(String.valueOf(t.get("id")), Names.key(t.get("schema"), t.get("name")));
            for (Map<String, Object> f : ChartDbIo.maps(t.get("fields"))) {
                baseFieldName.put(String.valueOf(f.get("id")), String.valueOf(f.get("name")));
                baseTableOfField.put(String.valueOf(f.get("id")), Names.key(t.get("schema"), t.get("name")));
            }
        }

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        List<Object> tables = tables();
        List<String> added = new ArrayList<String>();
        for (Object t : tables) if (Boolean.TRUE.equals(ChartDbIo.map(t).remove("$new"))) added.add(tableKey(t));
        for (Map.Entry<String, Object> e : base.entrySet()) {
            String k = e.getKey();
            if ("tables".equals(k)) out.put(k, tables);
            else if ("relationships".equals(k)) out.put(k, relationships());
            else if ("dependencies".equals(k)) out.put(k, dependencies());
            else if ("customTypes".equals(k)) out.put(k, customTypes(tables));
            else out.put(k, e.getValue());
        }
        if (!out.containsKey("tables")) out.put("tables", tables);
        if (!out.containsKey("relationships") && !ChartDbIo.list(derived.get("relationships")).isEmpty()) {
            out.put("relationships", relationships());
        }
        if (!added.isEmpty()) place(out, added);
        if (!renames.isEmpty()) out.put("tables", renamed(ChartDbIo.list(out.get("tables")), renames));
        outcome.diagram = out;
    }

    // ---- renames -----------------------------------------------------------------------------

    /** The tables and columns the blueprint renamed: of those the file has and the blueprint not, by name. */
    private Renames renames() {
        String database = String.valueOf(base.get("databaseType"));
        Map<String, Map<String, Object>> baseByKey = new LinkedHashMap<String, Map<String, Object>>();
        for (Map<String, Object> t : ChartDbIo.maps(base.get("tables"))) baseByKey.put(Names.key(t.get("schema"), t.get("name")), t);
        Map<String, Map<String, Object>> derivedByKey = new LinkedHashMap<String, Map<String, Object>>();
        for (Map<String, Object> t : ChartDbIo.maps(derived.get("tables"))) derivedByKey.put(Names.key(t.get("schema"), t.get("name")), t);
        List<Renames.Table> removed = new ArrayList<Renames.Table>(), added = new ArrayList<Renames.Table>();
        List<Renames.Table[]> kept = new ArrayList<Renames.Table[]>();
        for (Map.Entry<String, Map<String, Object>> e : baseByKey.entrySet()) {
            Map<String, Object> dt = derivedByKey.get(e.getKey());
            if (dt != null) {
                kept.add(new Renames.Table[]{renameable(e.getKey(), e.getValue(), dt, database, true),
                        renameable(e.getKey(), dt, e.getValue(), database, false)});
            } else if (said == null || saidTables.containsKey(e.getKey())) {
                removed.add(renameable(e.getKey(), e.getValue(), null, database, true));
            }
        }
        for (Map.Entry<String, Map<String, Object>> e : derivedByKey.entrySet()) {
            if (baseByKey.containsKey(e.getKey()) || saidTables.containsKey(e.getKey())) continue;
            added.add(renameable(e.getKey(), e.getValue(), null, database, false));
        }
        return Renames.find(removed, added, kept);
    }

    /**
     * A table for {@link Renames}: of the file's, the columns the blueprint can hold; of the blueprint's,
     * those that are no word of its for a column of the file. Both with their columns' types as the
     * blueprint names them, so a file's character varying is the blueprint's varchar.
     */
    private Renames.Table renameable(String key, Map<String, Object> t, Map<String, Object> other, String database,
                                     boolean ofFile) {
        Renames.Table out = new Renames.Table(key, t.get("schema"), t.get("name"));
        Set<String> otherHas = new HashSet<String>();
        if (other != null) for (Map<String, Object> f : ChartDbIo.maps(other.get("fields"))) otherHas.add(String.valueOf(f.get("name")));
        for (Map<String, Object> f : ChartDbIo.maps(t.get("fields"))) {
            String name = String.valueOf(f.get("name"));
            if (!otherHas.contains(name) && said != null && saidTables.containsKey(key)) {
                boolean saidHas = saidField(key, name) != null;
                if (ofFile != saidHas) continue;
            }
            out.column(name, typeWord(database, f));
        }
        return out;
    }

    private static String typeWord(String database, Map<String, Object> f) {
        return Renames.typeWord(database, f);
    }

    /** The blueprint's diagram with what it renamed under the file's names, for the two to be matched. */
    private Map<String, Object> renamedBack(Map<String, Object> diagram, Renames renames) {
        Map<String, Map<String, Object>> baseByKey = new HashMap<String, Map<String, Object>>();
        for (Map<String, Object> t : ChartDbIo.maps(base.get("tables"))) baseByKey.put(Names.key(t.get("schema"), t.get("name")), t);
        List<Object> tables = new ArrayList<Object>();
        for (Map<String, Object> t : ChartDbIo.maps(diagram.get("tables"))) {
            String key = Names.key(t.get("schema"), t.get("name"));
            String old = renames.tables.containsKey(key) ? renames.tables.get(key) : key;
            Map<String, String> columns = renames.columns.get(old);
            if (old.equals(key) && columns == null) {
                tables.add(t);
                continue;
            }
            Map<String, Object> copy = new LinkedHashMap<String, Object>(t);
            if (!old.equals(key)) {
                copy.put("name", baseByKey.get(old).get("name"));
                copy.put("schema", baseByKey.get(old).get("schema"));
            }
            if (columns != null) copy.put("fields", renamedFields(ChartDbIo.maps(t.get("fields")), columns));
            tables.add(copy);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>(diagram);
        out.put("tables", tables);
        return out;
    }

    /** The merged tables with what the blueprint renamed under its new names. */
    private List<Object> renamed(List<Object> tables, Renames renames) {
        Map<String, String> newKey = new HashMap<String, String>();
        for (Map.Entry<String, String> e : renames.tables.entrySet()) newKey.put(e.getValue(), e.getKey());
        Map<String, Map<String, Object>> derivedByKey = new HashMap<String, Map<String, Object>>();
        for (Map<String, Object> t : ChartDbIo.maps(ChartDbIo.diagram(derivedNamedOriginal, stamp).get("tables"))) {
            derivedByKey.put(Names.key(t.get("schema"), t.get("name")), t);
        }
        List<Object> out = new ArrayList<Object>();
        for (Object o : tables) {
            Map<String, Object> t = ChartDbIo.map(o);
            String key = Names.key(t.get("schema"), t.get("name"));
            Map<String, String> columns = renames.columns.get(key);
            if (!newKey.containsKey(key) && columns == null) {
                out.add(o);
                continue;
            }
            Map<String, Object> copy = new LinkedHashMap<String, Object>(t);
            if (columns != null) {
                Map<String, String> forward = new LinkedHashMap<String, String>();
                for (Map.Entry<String, String> e : columns.entrySet()) {
                    forward.put(e.getValue(), e.getKey());
                    outcome.changes.add(key + "." + e.getValue() + " renamed to " + e.getKey());
                }
                copy.put("fields", renamedFields(ChartDbIo.maps(t.get("fields")), forward));
            }
            if (newKey.containsKey(key)) {
                Map<String, Object> dt = derivedByKey.get(newKey.get(key));
                copy.put("name", dt.get("name"));
                if (dt.get("schema") != null || copy.get("schema") != null) copy.put("schema", dt.get("schema"));
                outcome.changes.add("table " + key + " renamed to " + newKey.get(key));
            }
            out.add(copy);
        }
        return out;
    }

    /** Fields with some of them under other names: {@code names} from -> to. */
    private static List<Object> renamedFields(List<Map<String, Object>> fields, Map<String, String> names) {
        List<Object> out = new ArrayList<Object>();
        for (Map<String, Object> f : fields) {
            String to = names.get(String.valueOf(f.get("name")));
            if (to == null) {
                out.add(f);
                continue;
            }
            Map<String, Object> copy = new LinkedHashMap<String, Object>(f);
            copy.put("name", to);
            out.add(copy);
        }
        return out;
    }

    // ---- tables ------------------------------------------------------------------------------

    private List<Object> tables() {
        List<Map<String, Object>> baseTables = ChartDbIo.maps(base.get("tables"));
        List<Map<String, Object>> derivedTables = ChartDbIo.maps(derived.get("tables"));
        List<String> baseKeys = Keys.keys(baseTables, Keys.TABLE);
        List<String> derivedKeys = Keys.keys(derivedTables, Keys.TABLE);
        List<Object> out = new ArrayList<Object>();
        for (int i = 0; i < baseTables.size(); i++) {
            int at = derivedKeys.indexOf(baseKeys.get(i));
            if (at < 0 && said != null && !saidTables.containsKey(baseKeys.get(i))) {
                // A table the blueprint cannot hold: the file's alone.
                out.add(keep(baseKeys.get(i), baseTables.get(i)));
                continue;
            }
            if (at < 0) {
                outcome.changes.add("table " + baseKeys.get(i) + " removed");
                continue;
            }
            out.add(table(baseKeys.get(i), baseTables.get(i), derivedTables.get(at)));
        }
        for (int j = 0; j < derivedTables.size(); j++) {
            if (baseKeys.contains(derivedKeys.get(j))) continue;
            if (saidTables.containsKey(derivedKeys.get(j))) continue;      // the blueprint's word for one of the file's
            if (joinOfManyToMany(derivedTables.get(j))) continue;
            out.add(newTable(derivedKeys.get(j), derivedTables.get(j)));
            outcome.changes.add("table " + derivedKeys.get(j) + " added");
        }
        return out;
    }

    /** A table of the file the blueprint has no word for, as it is. */
    private Map<String, Object> keep(String key, Map<String, Object> bt) {
        tableId.put(key, String.valueOf(bt.get("id")));
        for (Map<String, Object> f : ChartDbIo.maps(bt.get("fields"))) {
            fieldId.put(key + "\n" + f.get("name"), String.valueOf(f.get("id")));
        }
        return bt;
    }

    private Map<String, Object> saidField(String table, Object name) {
        Map<String, Object> t = saidTables.get(table);
        if (t == null) return null;
        for (Map<String, Object> f : ChartDbIo.maps(t.get("fields"))) if (String.valueOf(name).equals(String.valueOf(f.get("name")))) return f;
        return null;
    }

    private Map<String, Object> table(String key, Map<String, Object> bt, Map<String, Object> dt) {
        Map<String, Object> t = new LinkedHashMap<String, Object>(bt);
        tableId.put(key, String.valueOf(t.get("id")));
        for (String k : TABLE_OPTIONAL) {
            Map<String, Object> st = saidTables.get(key);
            if (dt.containsKey(k) && !Keys.same(dt.get(k), bt.get(k)) && !(st != null && Keys.same(dt.get(k), st.get(k)))) {
                t.put(k, dt.get(k));
                outcome.changes.add(key + ": " + k + " " + text(bt.get(k)) + " -> " + text(dt.get(k)));
            }
        }

        // Columns: the file's own, in its order; the blueprint's new ones after the column they follow there.
        Map<String, Map<String, Object>> derivedFields = byName(ChartDbIo.maps(dt.get("fields")));
        List<Map<String, Object>> fields = new ArrayList<Map<String, Object>>();
        Set<String> kept = new java.util.TreeSet<String>(Keys.NAMES);
        for (Map<String, Object> bf : ChartDbIo.maps(bt.get("fields"))) {
            String name = String.valueOf(bf.get("name"));
            Map<String, Object> df = derivedFields.get(name);
            if (df == null && said != null && saidTables.containsKey(key) && saidField(key, name) == null
                    && !kept.contains(name)) {
                // A column the blueprint cannot hold: the file's alone.
                kept.add(name);
                fields.add(bf);
                continue;
            }
            if (df == null || kept.contains(name)) {
                outcome.changes.add(key + "." + name + " removed");
                continue;
            }
            kept.add(name);
            fields.add(field(key, bf, df, saidField(key, name), Boolean.TRUE.equals(bt.get("isView"))));
        }
        List<Map<String, Object>> order = ChartDbIo.maps(dt.get("fields"));
        for (int j = 0; j < order.size(); j++) {
            String name = String.valueOf(order.get(j).get("name"));
            if (kept.contains(name)) continue;
            if (saidField(key, name) != null) continue;          // the blueprint's word for columns of the file
            Map<String, Object> f = new LinkedHashMap<String, Object>(order.get(j));
            f.put("id", freshId());
            f.put("createdAt", stamp);
            int at = 0;
            for (int p = j - 1; p >= 0; p--) {
                int i = indexOf(fields, String.valueOf(order.get(p).get("name")));
                if (i >= 0) {
                    at = i + 1;
                    break;
                }
            }
            fields.add(at, f);
            kept.add(name);
            outcome.changes.add(key + "." + name + " added (" + describe(f) + ")");
        }
        for (Map<String, Object> f : fields) fieldId.put(key + "\n" + f.get("name"), String.valueOf(f.get("id")));
        t.put("fields", new ArrayList<Object>(fields));
        t.put("indexes", indexes(key, ChartDbIo.maps(bt.get("indexes")), ChartDbIo.maps(dt.get("indexes")),
                byName(ChartDbIo.maps(bt.get("fields")))));
        return t;
    }

    private Map<String, Object> field(String table, Map<String, Object> bf, Map<String, Object> df,
                                     Map<String, Object> sf, boolean view) {
        Map<String, Object> f = new LinkedHashMap<String, Object>(bf);
        List<String> changed = new ArrayList<String>();
        for (String k : FIELD_MODEL) {
            // A view has no key: the one the DSL needs for its entity is not the view's.
            if (view && ("primaryKey".equals(k) || "unique".equals(k) || "nullable".equals(k))) continue;
            // A key column's UNIQUE: the key says it; ChartDB marks a column of a key of several either way.
            if ("unique".equals(k) && Boolean.TRUE.equals(bf.get("primaryKey"))
                    && Boolean.TRUE.equals(df.get("primaryKey"))) continue;
            Object d = df.get(k);
            // Unchanged where the blueprint says it as it says the file's.
            if (sameAttribute(k, bf.get(k), d) || sf != null && sameAttribute(k, sf.get(k), d)) continue;
            if (d == null) f.remove(k);
            else f.put(k, d);
            changed.add(k);
        }
        for (String k : FIELD_OPTIONAL) {
            if (df.containsKey(k) && !Keys.same(df.get(k), bf.get(k)) && !(sf != null && Keys.same(df.get(k), sf.get(k)))) {
                f.put(k, df.get(k));
                changed.add(k);
            }
        }
        if (!changed.isEmpty()) {
            outcome.changes.add(table + "." + bf.get("name") + ": " + describe(bf) + " -> " + describe(f));
        }
        return f;
    }

    private static boolean sameAttribute(String k, Object b, Object d) {
        if ("type".equals(k)) return sameType(b, d);
        if ("nullable".equals(k)) return !Boolean.FALSE.equals(b) == !Boolean.FALSE.equals(d);
        if (FLAGS.contains(k)) return Boolean.TRUE.equals(b) == Boolean.TRUE.equals(d);
        return b == null ? d == null : d != null && String.valueOf(b).equals(String.valueOf(d));
    }

    /** Derived relationships of a join table the file draws as a many-to-many relationship: not added. */
    private final Set<String> joinRelationships = new HashSet<String>();

    /**
     * A table the blueprint gives that only joins two tables the file joins by a many-to-many relationship -
     * ChartDB's way to say what the DSL says with @ManyToMany and the generator with a join table.
     */
    private boolean joinOfManyToMany(Map<String, Object> dt) {
        String id = String.valueOf(dt.get("id"));
        List<Map<String, Object>> mine = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> r : ChartDbIo.maps(derived.get("relationships"))) {
            if (id.equals(String.valueOf(r.get("sourceTableId"))) || id.equals(String.valueOf(r.get("targetTableId")))) mine.add(r);
        }
        if (mine.size() != 2) return false;
        Set<String> ends = new HashSet<String>();
        for (Map<String, Object> r : mine) {
            String other = id.equals(String.valueOf(r.get("sourceTableId"))) ? String.valueOf(r.get("targetTableId"))
                    : String.valueOf(r.get("sourceTableId"));
            ends.add(derivedTableKey.get(other));
        }
        for (Map<String, Object> r : ChartDbIo.maps(base.get("relationships"))) {
            if (!"many".equals(r.get("sourceCardinality")) || !"many".equals(r.get("targetCardinality"))) continue;
            Set<String> pair = new HashSet<String>();
            pair.add(baseTableKey.get(String.valueOf(r.get("sourceTableId"))));
            pair.add(baseTableKey.get(String.valueOf(r.get("targetTableId"))));
            if (pair.equals(ends)) {
                for (Map<String, Object> m : mine) joinRelationships.add(String.valueOf(m.get("id")));
                manyToMany.add(String.valueOf(r.get("id")));
                return true;
            }
        }
        return false;
    }

    /** The file's many-to-many relationships the blueprint gives a join table for: kept as they are. */
    private final Set<String> manyToMany = new HashSet<String>();

    private Map<String, Object> newTable(String key, Map<String, Object> dt) {
        Map<String, Object> t = new LinkedHashMap<String, Object>(dt);
        String id = freshId();
        t.put("id", id);
        tableId.put(key, id);
        Map<String, String> ids = new HashMap<String, String>();
        List<Object> fields = new ArrayList<Object>();
        for (Map<String, Object> df : ChartDbIo.maps(dt.get("fields"))) {
            Map<String, Object> f = new LinkedHashMap<String, Object>(df);
            f.put("id", freshId());
            ids.put(String.valueOf(df.get("id")), String.valueOf(f.get("id")));
            fieldId.put(key + "\n" + f.get("name"), String.valueOf(f.get("id")));
            fields.add(f);
        }
        t.put("fields", fields);
        List<Object> indexes = new ArrayList<Object>();
        for (Map<String, Object> dx : ChartDbIo.maps(dt.get("indexes"))) {
            Map<String, Object> ix = new LinkedHashMap<String, Object>(dx);
            ix.put("id", freshId());
            List<Object> fieldIds = new ArrayList<Object>();
            for (Object fid : ChartDbIo.list(dx.get("fieldIds"))) fieldIds.add(ids.get(String.valueOf(fid)));
            ix.put("fieldIds", fieldIds);
            indexes.add(ix);
        }
        if (dt.containsKey("indexes")) t.put("indexes", indexes);
        // In the area of its domain, where the file has one by that name.
        String area = areaOf(dt);
        if (area != null) t.put("parentAreaId", area);
        else if (t.containsKey("parentAreaId")) t.put("parentAreaId", null);
        t.put("$new", true);
        return t;
    }

    private String areaOf(Map<String, Object> dt) {
        Object derivedArea = dt.get("parentAreaId");
        if (derivedArea == null) return null;
        String name = null;
        for (Map<String, Object> a : ChartDbIo.maps(derived.get("areas"))) {
            if (String.valueOf(a.get("id")).equals(String.valueOf(derivedArea))) name = String.valueOf(a.get("name"));
        }
        for (Map<String, Object> a : ChartDbIo.maps(base.get("areas"))) {
            if (name != null && name.equals(String.valueOf(a.get("name")))) return String.valueOf(a.get("id"));
        }
        return null;
    }

    // ---- indexes -----------------------------------------------------------------------------

    private List<Object> indexes(String table, List<Map<String, Object>> baseIndexes,
                                 List<Map<String, Object>> derivedIndexes, Map<String, Map<String, Object>> baseFields) {
        List<String> baseKeys = Keys.keys(named(baseIndexes, baseFieldName), Keys.INDEX);
        List<String> derivedKeys = Keys.keys(named(derivedIndexes, derivedFieldName), Keys.INDEX);
        List<Map<String, Object>> saidIndexes = named(ChartDbIo.maps(ChartDbIo.map(saidTables.get(table)).get("indexes")),
                saidFieldName);
        List<String> saidKeys = Keys.keys(saidIndexes, Keys.INDEX);
        // The file's columns of this table the blueprint removed: an index the file alone has loses them.
        Set<String> removed = new HashSet<String>();
        for (Map.Entry<String, String> e : baseFieldName.entrySet()) {
            if (baseTableOfField.containsKey(e.getKey()) && table.equals(baseTableOfField.get(e.getKey()))
                    && !fieldId.containsKey(table + "\n" + e.getValue())) removed.add(e.getKey());
        }
        List<Object> out = new ArrayList<Object>();
        for (int i = 0; i < baseIndexes.size(); i++) {
            int at = derivedKeys.indexOf(baseKeys.get(i));
            if (at < 0 && said != null && !saidKeys.contains(baseKeys.get(i))) {
                // An index the blueprint cannot hold: the file's alone, on the columns it still has.
                Map<String, Object> ix = new LinkedHashMap<String, Object>(baseIndexes.get(i));
                List<Object> on = new ArrayList<Object>();
                for (Object id : ChartDbIo.list(ix.get("fieldIds"))) if (!removed.contains(String.valueOf(id))) on.add(id);
                if (on.isEmpty() && !ChartDbIo.list(ix.get("fieldIds")).isEmpty()) {
                    outcome.changes.add(table + " index " + baseKeys.get(i) + " removed (its columns are)");
                    continue;
                }
                ix.put("fieldIds", on);
                out.add(ix);
                continue;
            }
            if (at < 0 && Boolean.TRUE.equals(baseIndexes.get(i).get("isPrimaryKey"))) {
                // ChartDB's index of the primary key: the key's columns say it.
                out.add(baseIndexes.get(i));
                continue;
            }
            if (at < 0) {
                outcome.changes.add(table + " index " + baseKeys.get(i) + " removed");
                continue;
            }
            Map<String, Object> ix = new LinkedHashMap<String, Object>(baseIndexes.get(i));
            Map<String, Object> dx = derivedIndexes.get(at);
            int s = saidKeys.indexOf(baseKeys.get(i));
            if (s >= 0 && sameIndex(saidIndexes.get(s), named(derivedIndexes.subList(at, at + 1), derivedFieldName).get(0))) {
                out.add(ix);                 // as the blueprint says the file's
                continue;
            }
            List<Object> fields = fieldIds(table, dx);
            boolean changed = false;
            if (!sameIds(ChartDbIo.list(ix.get("fieldIds")), fields)) {
                ix.put("fieldIds", fields);
                changed = true;
            }
            for (String k : new String[]{"unique", "isPrimaryKey"}) {
                if (Boolean.TRUE.equals(ix.get(k)) != Boolean.TRUE.equals(dx.get(k))) {
                    ix.put(k, Boolean.TRUE.equals(dx.get(k)));
                    changed = true;
                }
            }
            if (changed) outcome.changes.add(table + " index " + baseKeys.get(i) + " changed");
            out.add(ix);
        }
        Set<String> indexed = new HashSet<String>();
        for (Map<String, Object> ix : named(baseIndexes, baseFieldName)) {
            if (ChartDbIo.list(ix.get("fields")).size() == 1) indexed.add(String.valueOf(ChartDbIo.list(ix.get("fields")).get(0)));
        }
        for (int j = 0; j < derivedIndexes.size(); j++) {
            if (baseKeys.contains(derivedKeys.get(j))) continue;
            if (saidKeys.contains(derivedKeys.get(j))) continue;      // the blueprint's word for the file's
            // The unique index of a column the file has as UNIQUE: one fact, said by the column.
            List<Object> on = ChartDbIo.list(named(derivedIndexes.subList(j, j + 1), derivedFieldName).get(0).get("fields"));
            if (Boolean.TRUE.equals(derivedIndexes.get(j).get("unique")) && on.size() == 1
                    && !indexed.contains(String.valueOf(on.get(0)))
                    && Boolean.TRUE.equals(ChartDbIo.map(baseFields.get(String.valueOf(on.get(0)))).get("unique"))) {
                continue;
            }
            Map<String, Object> ix = new LinkedHashMap<String, Object>(derivedIndexes.get(j));
            ix.put("id", freshId());
            ix.put("fieldIds", fieldIds(table, derivedIndexes.get(j)));
            out.add(ix);
            outcome.changes.add(table + " index " + derivedKeys.get(j) + " added");
        }
        return out;
    }

    private static boolean sameIndex(Map<String, Object> a, Map<String, Object> b) {
        return Keys.same(a.get("fields"), b.get("fields"))
                && Boolean.TRUE.equals(a.get("unique")) == Boolean.TRUE.equals(b.get("unique"));
    }

    private List<Object> fieldIds(String table, Map<String, Object> derivedIndex) {
        List<Object> out = new ArrayList<Object>();
        for (Object fid : ChartDbIo.list(derivedIndex.get("fieldIds"))) {
            String id = fieldId.get(table + "\n" + derivedFieldName.get(String.valueOf(fid)));
            if (id != null) out.add(id);
        }
        return out;
    }

    private static boolean sameIds(List<Object> a, List<Object> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!String.valueOf(a.get(i)).equals(String.valueOf(b.get(i)))) return false;
        return true;
    }

    /** Indexes with the names of their fields, as {@link Keys#INDEX} keys them. */
    private static List<Map<String, Object>> named(List<Map<String, Object>> indexes, Map<String, String> names) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> ix : indexes) {
            Map<String, Object> n = new LinkedHashMap<String, Object>(ix);
            List<Object> fields = new ArrayList<Object>();
            for (Object fid : ChartDbIo.list(ix.get("fieldIds"))) fields.add(names.get(String.valueOf(fid)));
            n.put("fields", fields);
            out.add(n);
        }
        return out;
    }

    // ---- relationships, dependencies, custom types -------------------------------------------

    private List<Object> relationships() {
        List<Map<String, Object>> baseList = ChartDbIo.maps(base.get("relationships"));
        List<Map<String, Object>> derivedList = ChartDbIo.maps(derived.get("relationships"));
        List<String> baseKeys = Keys.keys(namedRelationships(baseList, baseTableKey, baseFieldName), Keys.RELATIONSHIP);
        List<String> derivedKeys = Keys.keys(namedRelationships(derivedList, derivedTableKey, derivedFieldName),
                Keys.RELATIONSHIP);
        List<Map<String, Object>> saidList = namedRelationships(
                said == null ? new ArrayList<Map<String, Object>>() : ChartDbIo.maps(said.get("relationships")),
                saidTableKey, saidFieldName);
        List<String> saidKeys = Keys.keys(saidList, Keys.RELATIONSHIP);
        List<Map<String, Object>> derivedNamed = namedRelationships(derivedList, derivedTableKey, derivedFieldName);
        List<Object> out = new ArrayList<Object>();
        for (int i = 0; i < baseList.size(); i++) {
            Map<String, Object> r = baseList.get(i);
            if (manyToMany.contains(String.valueOf(r.get("id")))) {
                out.add(r);
                continue;
            }
            int at = derivedKeys.indexOf(baseKeys.get(i));
            if (at < 0 && said != null && !saidKeys.contains(baseKeys.get(i)) && resolves(r, baseTableKey, baseFieldName)) {
                // A relationship the blueprint cannot hold: the file's alone.
                Map<String, Object> copy = new LinkedHashMap<String, Object>(r);
                out.add(copy);
                continue;
            }
            if (at < 0 || !resolves(r, baseTableKey, baseFieldName)) {
                outcome.changes.add("relationship " + baseKeys.get(i) + " removed");
                continue;
            }
            Map<String, Object> copy = new LinkedHashMap<String, Object>(r);
            Map<String, Object> d = derivedList.get(at);
            int s = saidKeys.indexOf(baseKeys.get(i));
            if (s >= 0 && sameCardinality(saidList.get(s), derivedNamed.get(at))) {
                out.add(copy);               // as the blueprint says the file's
                continue;
            }
            // The cardinalities, in the direction the file draws it.
            boolean same = String.valueOf(baseTableKey.get(String.valueOf(r.get("sourceTableId"))))
                    .equals(derivedTableKey.get(String.valueOf(d.get("sourceTableId"))))
                    && String.valueOf(baseFieldName.get(String.valueOf(r.get("sourceFieldId"))))
                    .equals(derivedFieldName.get(String.valueOf(d.get("sourceFieldId"))));
            Object source = same ? d.get("sourceCardinality") : d.get("targetCardinality");
            Object target = same ? d.get("targetCardinality") : d.get("sourceCardinality");
            if (!Keys.same(source, r.get("sourceCardinality")) || !Keys.same(target, r.get("targetCardinality"))) {
                copy.put("sourceCardinality", source);
                copy.put("targetCardinality", target);
                outcome.changes.add("relationship " + baseKeys.get(i) + ": " + r.get("sourceCardinality") + "-"
                        + r.get("targetCardinality") + " -> " + source + "-" + target);
            }
            copy.put("sourceTableId", tableId.get(baseTableKey.get(String.valueOf(r.get("sourceTableId")))));
            copy.put("targetTableId", tableId.get(baseTableKey.get(String.valueOf(r.get("targetTableId")))));
            out.add(copy);
        }
        for (int j = 0; j < derivedList.size(); j++) {
            if (baseKeys.contains(derivedKeys.get(j))) continue;
            if (saidKeys.contains(derivedKeys.get(j))) continue;      // the blueprint's word for the file's
            Map<String, Object> d = derivedList.get(j);
            if (joinRelationships.contains(String.valueOf(d.get("id")))) continue;
            Map<String, Object> r = new LinkedHashMap<String, Object>(d);
            r.put("id", freshId());
            for (String side : new String[]{"source", "target"}) {
                String table = derivedTableKey.get(String.valueOf(d.get(side + "TableId")));
                r.put(side + "TableId", tableId.get(table));
                r.put(side + "FieldId", fieldId.get(table + "\n"
                        + derivedFieldName.get(String.valueOf(d.get(side + "FieldId")))));
            }
            out.add(r);
            outcome.changes.add("relationship " + derivedKeys.get(j) + " added");
        }
        return out;
    }

    /** The cardinality of each end, whichever end each draws first. */
    private static boolean sameCardinality(Map<String, Object> a, Map<String, Object> b) {
        String aEnds = a.get("sourceTable") + "." + a.get("sourceField") + "=" + a.get("sourceCardinality");
        String bSource = b.get("sourceTable") + "." + b.get("sourceField") + "=" + b.get("sourceCardinality");
        String bTarget = b.get("targetTable") + "." + b.get("targetField") + "=" + b.get("targetCardinality");
        String aTarget = a.get("targetTable") + "." + a.get("targetField") + "=" + a.get("targetCardinality");
        return aEnds.equals(bSource) && aTarget.equals(bTarget) || aEnds.equals(bTarget) && aTarget.equals(bSource);
    }

    /** A relationship of the file whose tables and columns are all still there. */
    private boolean resolves(Map<String, Object> r, Map<String, String> tables, Map<String, String> fields) {
        for (String side : new String[]{"source", "target"}) {
            String table = tables.get(String.valueOf(r.get(side + "TableId")));
            String field = fields.get(String.valueOf(r.get(side + "FieldId")));
            if (table == null || field == null || !fieldId.containsKey(table + "\n" + field)) return false;
        }
        return true;
    }

    private static List<Map<String, Object>> namedRelationships(List<Map<String, Object>> list,
                                                                Map<String, String> tables, Map<String, String> fields) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> r : list) {
            Map<String, Object> n = new LinkedHashMap<String, Object>(r);
            for (String side : new String[]{"source", "target"}) {
                n.put(side + "Table", tables.get(String.valueOf(r.get(side + "TableId"))));
                n.put(side + "Field", fields.get(String.valueOf(r.get(side + "FieldId"))));
            }
            out.add(n);
        }
        return out;
    }

    private List<Object> dependencies() {
        List<Object> out = new ArrayList<Object>();
        for (Map<String, Object> d : ChartDbIo.maps(base.get("dependencies"))) {
            String table = baseTableKey.get(String.valueOf(d.get("tableId")));
            String dependent = baseTableKey.get(String.valueOf(d.get("dependentTableId")));
            if (tableId.containsKey(table) && tableId.containsKey(dependent)) out.add(d);
        }
        return out;
    }

    /** The file's custom types; one the blueprint adds is added, one no column uses any more and the blueprint does not have is removed. */
    private List<Object> customTypes(List<Object> tables) {
        Set<String> used = new HashSet<String>();
        for (Object t : tables) {
            for (Map<String, Object> f : ChartDbIo.maps(ChartDbIo.map(t).get("fields"))) used.add(typeId(f.get("type")));
        }
        Map<String, Map<String, Object>> derivedTypes = byName(ChartDbIo.maps(derived.get("customTypes")));
        List<Object> out = new ArrayList<Object>();
        Set<String> have = new HashSet<String>();
        for (Map<String, Object> c : ChartDbIo.maps(base.get("customTypes"))) {
            String name = String.valueOf(c.get("name"));
            Map<String, Object> d = derivedTypes.get(name);
            if (d == null && !used.contains(name.toLowerCase(Locale.ROOT))) {
                outcome.changes.add("custom type " + name + " removed");
                continue;
            }
            have.add(name);
            Map<String, Object> copy = new LinkedHashMap<String, Object>(c);
            if (d != null) {
                for (String k : new String[]{"kind", "values", "fields"}) {
                    if (d.containsKey(k) && !Keys.same(d.get(k), c.get(k))) {
                        copy.put(k, d.get(k));
                        outcome.changes.add("custom type " + name + ": " + k + " changed");
                    }
                }
            }
            out.add(copy);
        }
        for (Map<String, Object> d : ChartDbIo.maps(derived.get("customTypes"))) {
            String name = String.valueOf(d.get("name"));
            if (have.contains(name)) continue;
            Map<String, Object> c = new LinkedHashMap<String, Object>(d);
            c.put("id", freshId());
            out.add(c);
            outcome.changes.add("custom type " + name + " added");
        }
        return out;
    }

    // ---- placement ---------------------------------------------------------------------------

    /** The tables added, under the picture: the file's own stay where they are. */
    private static void place(Map<String, Object> diagram, List<String> added) {
        Map<String, Object> named = ChartDbIo.named(diagram, new ArrayList<String>());
        List<String> placed = new ArrayList<String>();
        for (Map<String, Object> t : ChartDbIo.maps(named.get("tables"))) {
            String key = Names.key(t.get("schema"), t.get("name"));
            if (!added.contains(key)) placed.add(key);
        }
        Layout.placeNew(named, placed);
        Map<String, Map<String, Object>> at = new HashMap<String, Map<String, Object>>();
        for (Map<String, Object> t : ChartDbIo.maps(named.get("tables"))) at.put(Names.key(t.get("schema"), t.get("name")), t);
        for (Map<String, Object> t : ChartDbIo.maps(diagram.get("tables"))) {
            String key = Names.key(t.get("schema"), t.get("name"));
            if (!added.contains(key)) continue;
            t.put("x", at.get(key).get("x"));
            t.put("y", at.get(key).get("y"));
        }
    }

    // ---- helpers -----------------------------------------------------------------------------

    private void collectIds(Object node) {
        if (node instanceof Map) {
            for (Map.Entry<?, ?> e : ((Map<?, ?>) node).entrySet()) {
                if ("id".equals(e.getKey()) && e.getValue() != null) {
                    String id = String.valueOf(e.getValue());
                    usedIds.add(id);
                    try {
                        nextId = Math.max(nextId, Long.parseLong(id) + 1);
                    } catch (NumberFormatException ignored) {
                        // ChartDB's own ids are no numbers: the counter starts after the file's numbers.
                    }
                } else {
                    collectIds(e.getValue());
                }
            }
        } else if (node instanceof List) {
            for (Object o : (List<?>) node) collectIds(o);
        }
    }

    private String freshId() {
        String id;
        do {
            id = String.valueOf(nextId++);
        } while (usedIds.contains(id));
        usedIds.add(id);
        return id;
    }

    private static String tableKey(Object t) {
        return Names.key(ChartDbIo.map(t).get("schema"), ChartDbIo.map(t).get("name"));
    }

    private static Map<String, Map<String, Object>> byName(List<Map<String, Object>> list) {
        Map<String, Map<String, Object>> out = new TreeMap<String, Map<String, Object>>(Keys.NAMES);
        for (Map<String, Object> e : list) {
            String name = String.valueOf(e.get("name"));
            if (!out.containsKey(name)) out.put(name, e);
        }
        return out;
    }

    private static int indexOf(List<Map<String, Object>> fields, String name) {
        for (int i = 0; i < fields.size(); i++) if (name.equals(String.valueOf(fields.get(i).get("name")))) return i;
        return -1;
    }

    /** serial is an int with identity, bigserial a bigint with it: the identity is said on its own. */
    private static boolean sameType(Object a, Object b) {
        return integer(typeId(a)).equals(integer(typeId(b)));
    }

    private static String integer(String id) {
        if ("serial".equals(id) || "serial4".equals(id) || "int4".equals(id) || "integer".equals(id)) return "int";
        if ("bigserial".equals(id) || "serial8".equals(id) || "int8".equals(id)) return "bigint";
        if ("smallserial".equals(id) || "serial2".equals(id) || "int2".equals(id)) return "smallint";
        return id;
    }

    private static String typeId(Object type) {
        Map<String, Object> t = ChartDbIo.map(type);
        Object id = t.containsKey("id") ? t.get("id") : t.get("name");
        return id == null ? "" : String.valueOf(id).toLowerCase(Locale.ROOT);
    }

    /** A column as a DDL would say it: varchar(50) NOT NULL PK UNIQUE IDENTITY. */
    static String describe(Map<String, Object> f) {
        Map<String, Object> type = ChartDbIo.map(f.get("type"));
        StringBuilder b = new StringBuilder(String.valueOf(type.containsKey("name") ? type.get("name") : type.get("id")));
        if (f.get("characterMaximumLength") != null) {
            b.append('(').append(f.get("characterMaximumLength")).append(')');
        } else if (f.get("precision") != null) {
            b.append('(').append(f.get("precision"));
            if (f.get("scale") != null) b.append(',').append(f.get("scale"));
            b.append(')');
        }
        if (Boolean.TRUE.equals(f.get("isArray"))) b.append("[]");
        if (Boolean.FALSE.equals(f.get("nullable"))) b.append(" NOT NULL");
        if (Boolean.TRUE.equals(f.get("primaryKey"))) b.append(" PK");
        if (Boolean.TRUE.equals(f.get("unique"))) b.append(" UNIQUE");
        if (Boolean.TRUE.equals(f.get("increment"))) b.append(" IDENTITY");
        if (f.get("default") != null) b.append(" DEFAULT ").append(f.get("default"));
        if (f.get("comments") != null) b.append(" -- ").append(f.get("comments"));
        return b.toString();
    }

    private static String text(Object o) {
        return o == null ? "(none)" : String.valueOf(o);
    }
}
