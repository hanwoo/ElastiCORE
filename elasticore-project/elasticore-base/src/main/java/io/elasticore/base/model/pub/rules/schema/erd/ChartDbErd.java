package io.elasticore.base.model.pub.rules.schema.erd;

import io.elasticore.base.model.pub.rules.schema.Column;
import io.elasticore.base.model.pub.rules.schema.Database;
import io.elasticore.base.model.pub.rules.schema.Schema;
import io.elasticore.base.model.pub.rules.schema.Table;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A schema as a ChartDB diagram (elcoreErd): the file ChartDB's "Import -
 * JSON" opens as an ERD.
 *
 * It is written from the {@link Schema} the DDL is written from, so its
 * tables, columns and foreign keys are the DDL's: join, audit and outbox
 * tables, a table prefix, the parent of a JOINED hierarchy and the columns of
 * an embedded value are there because the schema has them. The model is not
 * read here, and nothing the database does not have - an enum type, a
 * composite type - is drawn.
 *
 * A relationship goes as ChartDB's do: its source is the table referenced,
 * its target the table that holds the key. The elements are numbered as an
 * exported file numbers them - every table with its fields and indexes, then
 * the relationships, the areas and the notes - and all carry one time, so the
 * same schema gives the same file.
 */
public final class ChartDbErd {

    /** The one createdAt of every element. */
    private static final long STAMP = 0L;

    private ChartDbErd() {}

    /**
     * The diagram file's text.
     *
     * @param name the diagram's name
     * @param db the database whose type names the columns have
     * @param domains each table's domain by the table's name, an area each; a table not in it is in none
     * @param layout a diagram exported from ChartDB to take positions, colours, areas and notes from, or null
     */
    public static String write(
            String name, Schema schema, Database db, Map<String, String> domains, Map<String, Object> layout) {
        int next = 1;
        Map<String, String> tableIds = new HashMap<String, String>();
        Map<String, String> fieldIds = new HashMap<String, String>();
        List<Map<String, Object>> tables = new ArrayList<Map<String, Object>>();
        List<String> domainOf = new ArrayList<String>();
        for (Table t : schema.tables()) {
            Map<String, Object> table = new LinkedHashMap<String, Object>();
            String id = String.valueOf(next++);
            tableIds.put(t.name, id);
            int dot = t.name.lastIndexOf('.');
            table.put("id", id);
            table.put("name", t.name.substring(dot + 1));
            if (dot > 0) table.put("schema", t.name.substring(0, dot));
            table.put("x", 0);
            table.put("y", 0);
            Set<String> unique = new HashSet<String>();
            if (t.primaryKey().size() == 1) unique.addAll(t.primaryKey());
            for (Table.Index i : t.indexes()) if (i.unique && i.columns.size() == 1) unique.addAll(i.columns);
            List<Object> fields = new ArrayList<Object>();
            for (Column c : t.columns()) {
                String fieldId = String.valueOf(next++);
                fieldIds.put(t.name + "\n" + c.name, fieldId);
                fields.add(field(fieldId, t, c, db, schema.oracleVersion(), unique.contains(c.name)));
            }
            table.put("fields", fields);
            List<Object> indexes = new ArrayList<Object>();
            for (Table.Index i : t.indexes()) {
                Map<String, Object> index = new LinkedHashMap<String, Object>();
                index.put("id", String.valueOf(next++));
                index.put("name", i.name);
                index.put("unique", i.unique);
                List<Object> ids = new ArrayList<Object>();
                for (String column : i.columns) {
                    String fieldId = fieldIds.get(t.name + "\n" + column);
                    if (fieldId != null) ids.add(fieldId);
                }
                index.put("fieldIds", ids);
                index.put("createdAt", STAMP);
                indexes.add(index);
            }
            table.put("indexes", indexes);
            table.put("color", ChartDbLayout.TABLE_COLOR);
            table.put("isView", false);
            table.put("createdAt", STAMP);
            table.put("order", tables.size());
            tables.add(table);
            domainOf.add(domains.get(t.name));
        }

        List<Object> relationships = new ArrayList<Object>();
        for (Table t : schema.tables()) {
            for (Table.ForeignKey fk : t.foreignKeys()) {
                // A key of several columns is a relationship for each, by the key's name.
                for (int i = 0; i < fk.columns.size(); i++) {
                    Map<String, Object> r = new LinkedHashMap<String, Object>();
                    r.put("id", String.valueOf(next++));
                    r.put("name", fk.name);
                    schemaOf(r, "sourceSchema", fk.table);
                    r.put("sourceTableId", tableIds.get(fk.table));
                    schemaOf(r, "targetSchema", t.name);
                    r.put("targetTableId", tableIds.get(t.name));
                    r.put("sourceFieldId", fieldIds.get(fk.table + "\n" + fk.referenced.get(i)));
                    r.put("targetFieldId", fieldIds.get(t.name + "\n" + fk.columns.get(i)));
                    r.put("sourceCardinality", "one");
                    r.put("targetCardinality", one(t, fk.columns) ? "one" : "many");
                    r.put("createdAt", STAMP);
                    relationships.add(r);
                }
            }
        }

        List<Map<String, Object>> notes = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> areas =
                layout == null ? ChartDbLayout.arrange(tables, domainOf) : ChartDbLayout.from(layout, tables, notes);
        List<String> areaIds = new ArrayList<String>();
        for (int i = 0; i < areas.size(); i++) areaIds.add(String.valueOf(next++));
        for (Map<String, Object> table : tables) {
            Object area = table.remove("parentArea");
            if (area != null) table.put("parentAreaId", areaIds.get((Integer) area));
        }

        Map<String, Object> diagram = new LinkedHashMap<String, Object>();
        diagram.put("id", "0");
        diagram.put("name", name);
        diagram.put("databaseType", ChartDbTypes.databaseType(db));
        diagram.put("tables", tables);
        diagram.put("relationships", relationships);
        diagram.put("dependencies", Collections.emptyList());
        diagram.put("areas", numbered(areas, areaIds));
        List<String> noteIds = new ArrayList<String>();
        for (int i = 0; i < notes.size(); i++) noteIds.add(String.valueOf(next++));
        // The database has no type of its own for an enum or an embedded value: none is drawn.
        diagram.put("customTypes", Collections.emptyList());
        diagram.put("notes", numbered(notes, noteIds));
        return ChartDbJson.write(diagram) + "\n";
    }

    private static Map<String, Object> field(
            String id, Table t, Column c, Database db, int oracleVersion, boolean unique) {
        ChartDbTypes.Type type = ChartDbTypes.of(db, db.type(c, oracleVersion));
        Map<String, Object> typeOf = new LinkedHashMap<String, Object>();
        typeOf.put("id", type.id);
        typeOf.put("name", type.name);
        Map<String, Object> f = new LinkedHashMap<String, Object>();
        f.put("id", id);
        f.put("name", c.name);
        f.put("type", typeOf);
        f.put("primaryKey", t.primaryKey().contains(c.name));
        f.put("unique", unique);
        f.put("nullable", c.nullable);
        // As the DDL declares it: a native key is an identity column only where the database prefers one.
        if (c.identity || (c.nativeKey && db.nativeIdentity())) f.put("increment", true);
        f.put("createdAt", STAMP);
        if (type.length != null) f.put("characterMaximumLength", type.length);
        if (type.precision != null) f.put("precision", type.precision);
        if (type.scale != null) f.put("scale", type.scale);
        if (t.comments() && c.comment != null) f.put("comments", c.comment);
        return f;
    }

    /** Whether a row of the table has at most one row of its own by these columns: its key, or a unique index. */
    private static boolean one(Table t, List<String> columns) {
        Set<String> set = new HashSet<String>(columns);
        if (set.equals(new HashSet<String>(t.primaryKey()))) return true;
        for (Table.Index i : t.indexes()) if (i.unique && set.equals(new HashSet<String>(i.columns))) return true;
        return false;
    }

    private static void schemaOf(Map<String, Object> relationship, String key, String table) {
        int dot = table.lastIndexOf('.');
        if (dot > 0) relationship.put(key, table.substring(0, dot));
    }

    private static List<Object> numbered(List<Map<String, Object>> elements, List<String> ids) {
        List<Object> out = new ArrayList<Object>();
        for (int i = 0; i < elements.size(); i++) {
            Map<String, Object> e = new LinkedHashMap<String, Object>();
            e.put("id", ids.get(i));
            e.putAll(elements.get(i));
            out.add(e);
        }
        return out;
    }
}
