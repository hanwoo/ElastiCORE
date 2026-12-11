package io.elasticore.chartdb;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Which of the tables and columns one side no longer has the other side has under another name.
 *
 * Elements are matched by name, so a renamed one would be removed and added again - and lose all its
 * file kept of it: its id, place and colour in a diagram, its annotations and comments in a blueprint.
 * Before that, a table removed and a table added are taken for one table renamed where
 *
 * <pre>
 * the names are alike  (similarity 0.5 and over)  and most of the columns are the same (0.6 and over), or
 * the names are a little alike (0.3)               and the columns are nearly all the same (0.9), or
 * the name is the same, in another schema          and half of the columns are the same
 * </pre>
 *
 * and a column removed and a column added, in one table, for one column renamed where their types are
 * the same and their names alike (0.5) - or, of the columns left over, where one was removed and one
 * added in the same place: between the same columns, with the same type.
 *
 * A column counts as the same in two tables by its name, or by a rename found by the rule for columns.
 * Of two candidates as good as each other neither is taken: no guess is made.
 */
final class Renames {

    static final double ALIKE = 0.5;
    static final double LITTLE_ALIKE = 0.3;

    /** new table key -> old table key */
    final Map<String, String> tables = new LinkedHashMap<String, String>();
    /** old table key -> (new column -> old column) */
    final Map<String, Map<String, String>> columns = new LinkedHashMap<String, Map<String, String>>();

    /** A table as the rule sees it: its key and its columns in order, with their types. */
    static final class Table {
        final String key, schema, name;
        final List<String> columns = new ArrayList<String>();
        final List<String> types = new ArrayList<String>();

        Table(String key, Object schema, Object name) {
            this.key = key;
            this.schema = schema == null ? "" : String.valueOf(schema);
            this.name = String.valueOf(name);
        }

        void column(String name, String type) {
            columns.add(name);
            types.add(type);
        }

        String type(String column) {
            int i = columns.indexOf(column);
            return i < 0 ? null : types.get(i);
        }
    }

    /** A column's type as the DSL names it - the file's character varying is varchar's string - for two to be compared. */
    static String typeWord(String database, Map<String, Object> f) {
        Map<String, Object> type = ChartDbIo.map(f.get("type"));
        Object raw = type.containsKey("id") ? type.get("id") : type.get("name");
        String id = SqlTypes.normalize(raw == null ? "" : String.valueOf(raw).toLowerCase(Locale.ROOT));
        if (id.matches("serial4?|int4|integer")) id = "int";
        else if (id.matches("bigserial|serial8|int8")) id = "bigint";
        else if (id.matches("smallserial|serial2|int2")) id = "smallint";
        String dsl = SqlTypes.dslOf(database, id);
        return (dsl != null ? dsl : id) + (Boolean.TRUE.equals(f.get("isArray")) ? "[]" : "");
    }

    /**
     * @param removed  the old side's tables the new side has not by name (those that may be renamed)
     * @param added    the new side's tables the old side has not by name
     * @param kept     tables both have by name: old and new, at the same index - their columns are compared too
     */
    static Renames find(List<Table> removed, List<Table> added, List<Table[]> kept) {
        Renames r = new Renames();
        // Tables first: by their names and columns.
        List<Object[]> pairs = new ArrayList<Object[]>();
        for (Table o : removed) {
            for (Table n : added) {
                double name = o.name.equals(n.name) ? 1 : similarity(o.name, n.name);
                double cols = columnsAlike(o, n);
                boolean take = o.name.equals(n.name) ? cols >= 0.5
                        : name >= ALIKE && cols >= 0.6 || name >= LITTLE_ALIKE && cols >= 0.9;
                if (take) pairs.add(new Object[]{o.key, n.key, (2 * cols + name) / 3});
            }
        }
        for (String[] p : choose(pairs)) r.tables.put(p[1], p[0]);
        // Then the columns of each table there is on both sides - the same, or renamed.
        List<Table[]> both = new ArrayList<Table[]>(kept);
        for (Map.Entry<String, String> e : r.tables.entrySet()) {
            both.add(new Table[]{find(removed, e.getValue()), find(added, e.getKey())});
        }
        for (Table[] b : both) {
            Map<String, String> cols = columnRenames(b[0], b[1]);
            if (!cols.isEmpty()) r.columns.put(b[0].key, cols);
        }
        return r;
    }

    boolean isEmpty() {
        return tables.isEmpty() && columns.isEmpty();
    }

    private static Table find(List<Table> list, String key) {
        for (Table t : list) if (t.key.equals(key)) return t;
        return null;
    }

    /** new column -> old column, of two tables taken for one. */
    static Map<String, String> columnRenames(Table o, Table n) {
        List<String> gone = new ArrayList<String>(), come = new ArrayList<String>();
        for (String c : o.columns) if (!n.columns.contains(c)) gone.add(c);
        for (String c : n.columns) if (!o.columns.contains(c)) come.add(c);
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (gone.isEmpty() || come.isEmpty()) return out;
        List<Object[]> pairs = new ArrayList<Object[]>();
        for (String g : gone) {
            for (String c : come) {
                if (!sameType(o.type(g), n.type(c))) continue;
                double s = similarity(g, c);
                if (s >= ALIKE) pairs.add(new Object[]{g, c, s});
            }
        }
        for (String[] p : choose(pairs)) out.put(p[1], p[0]);
        // One left over on each side, in the same place and of the same type: the same column.
        gone.removeAll(out.values());
        come.removeAll(out.keySet());
        if (gone.size() == 1 && come.size() == 1 && sameType(o.type(gone.get(0)), n.type(come.get(0)))
                && neighbours(o, gone.get(0), out, true).equals(neighbours(n, come.get(0), out, false))) {
            out.put(come.get(0), gone.get(0));
        }
        return out;
    }

    /** The columns before and after one, in old names. */
    private static String neighbours(Table t, String column, Map<String, String> renamed, boolean old) {
        int i = t.columns.indexOf(column);
        String before = i > 0 ? t.columns.get(i - 1) : "^";
        String after = i < t.columns.size() - 1 ? t.columns.get(i + 1) : "$";
        if (!old) {
            if (renamed.containsKey(before)) before = renamed.get(before);
            if (renamed.containsKey(after)) after = renamed.get(after);
        }
        return before + "|" + after;
    }

    /** The share of the columns two tables have alike: by name, or renamed (same type, name alike). */
    private static double columnsAlike(Table o, Table n) {
        int most = Math.max(o.columns.size(), n.columns.size());
        if (most == 0) return 1;
        int same = 0;
        for (String c : o.columns) if (n.columns.contains(c) && sameType(o.type(c), n.type(c))) same++;
        Map<String, String> renamed = columnRenames(o, n);
        for (Map.Entry<String, String> e : renamed.entrySet()) {
            if (sameType(o.type(e.getValue()), n.type(e.getKey()))) same++;
        }
        return (double) same / most;
    }

    /** The pairs {old, new} taken, the best first, each element once; of two as good sharing one, neither. */
    private static List<String[]> choose(List<Object[]> pairs) {
        Collections.sort(pairs, new Comparator<Object[]>() {
            public int compare(Object[] a, Object[] b) {
                return Double.compare((Double) b[2], (Double) a[2]);
            }
        });
        Set<String> usedOld = new HashSet<String>(), usedNew = new HashSet<String>();
        List<String[]> out = new ArrayList<String[]>();
        for (int i = 0; i < pairs.size(); i++) {
            Object[] p = pairs.get(i);
            String o = (String) p[0], n = (String) p[1];
            if (usedOld.contains(o) || usedNew.contains(n)) continue;
            boolean tie = false;
            for (int j = 0; j < pairs.size(); j++) {
                Object[] q = pairs.get(j);
                if (j == i || Math.abs((Double) q[2] - (Double) p[2]) > 1e-9) continue;
                if (usedOld.contains(q[0]) || usedNew.contains(q[1])) continue;
                if (q[0].equals(o) || q[1].equals(n)) tie = true;
            }
            usedOld.add(o);
            usedNew.add(n);
            if (!tie) out.add(new String[]{o, n});
        }
        return out;
    }

    private static boolean sameType(String a, String b) {
        return a != null && a.equals(b);
    }

    /**
     * How alike two names are, 0 to 1: of the names in lower case without _ and -, one less the edits
     * from one to the other over the longer. A name of three letters or more the other holds whole
     * (user, app_user; user, users) is alike at least half and the more the nearer their lengths.
     */
    static double similarity(String a, String b) {
        String x = plain(a), y = plain(b);
        if (x.isEmpty() || y.isEmpty()) return 0;
        if (x.equals(y)) return 1;
        int shorter = Math.min(x.length(), y.length()), longer = Math.max(x.length(), y.length());
        double edits = 1 - (double) distance(x, y) / longer;
        boolean holds = shorter >= 3 && (x.contains(y) || y.contains(x));
        return holds ? Math.max(edits, 0.5 + 0.5 * shorter / longer) : edits;
    }

    private static String plain(String name) {
        return name.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "").replace(" ", "");
    }

    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }
}
