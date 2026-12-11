package io.elasticore.chartdb;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * How the elements of a diagram are matched between two diagrams: a table by its schema and name, a
 * field or a custom type by its name, an index by its name (the primary key's by being it), a
 * relationship by the column that holds the foreign key.
 */
final class Keys {

    /** What only the picture knows: where, how large, what colour, in which area. */
    static final Set<String> LAYOUT = new HashSet<String>(Arrays.asList(
            "x", "y", "color", "width", "order", "expanded", "parentArea", "parentAreaId"));

    /** Names are matched as they are written: User and user are two tables. */
    static final java.util.Comparator<String> NAMES = new java.util.Comparator<String>() {
        public int compare(String a, String b) {
            return a.compareTo(b);
        }
    };

    private Keys() {
    }

    interface Key {
        String of(Map<String, Object> element, int position);
    }

    static final Key TABLE = new Key() {
        public String of(Map<String, Object> t, int position) {
            return Names.key(t.get("schema"), t.get("name"));
        }
    };
    static final Key NAME = new Key() {
        public String of(Map<String, Object> e, int position) {
            return String.valueOf(e.get("name"));
        }
    };
    static final Key INDEX = new Key() {
        public String of(Map<String, Object> ix, int position) {
            if (Boolean.TRUE.equals(ix.get("isPrimaryKey"))) return "<pk>";
            Object name = ix.get("name");
            if (name != null && !String.valueOf(name).isEmpty()) return String.valueOf(name);
            StringBuilder b = new StringBuilder("(");
            for (Object f : ChartDbIo.list(ix.get("fields"))) b.append(b.length() > 1 ? "," : "").append(f);
            return b.append(')').toString();
        }
    };
    /**
     * A relationship by the column that holds the foreign key, whichever end the diagram drew it from. A
     * one-to-one has no "many" end to tell it by: its two ends in the order of their names.
     */
    static final Key RELATIONSHIP = new Key() {
        public String of(Map<String, Object> r, int position) {
            String source = r.get("sourceTable") + "." + r.get("sourceField");
            String target = r.get("targetTable") + "." + r.get("targetField");
            if (String.valueOf(r.get("sourceCardinality")).equals(String.valueOf(r.get("targetCardinality")))) {
                return source.compareTo(target) <= 0 ? source + ">" + target : target + ">" + source;
            }
            boolean fromOne = "one".equals(r.get("sourceCardinality")) && "many".equals(r.get("targetCardinality"));
            return fromOne ? target + ">" + source : source + ">" + target;
        }
    };

    /** The key of each element; a second element with a key already taken gets {@code key#2}. */
    static List<String> keys(List<Map<String, Object>> elements, Key key) {
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < elements.size(); i++) {
            String k = key.of(elements.get(i), i);
            String unique = k;
            for (int n = 2; out.contains(unique); n++) unique = k + "#" + n;
            out.add(unique);
        }
        return out;
    }

    /** Equal as JSON: 5 and 5.0 are one number, and a map's key order is not part of it. */
    static boolean same(Object a, Object b) {
        if (a == null || b == null) return a == b;
        if (a instanceof Number && b instanceof Number) {
            return Double.compare(((Number) a).doubleValue(), ((Number) b).doubleValue()) == 0;
        }
        if (a instanceof Map && b instanceof Map) {
            Map<?, ?> x = (Map<?, ?>) a, y = (Map<?, ?>) b;
            if (x.size() != y.size()) return false;
            for (Map.Entry<?, ?> e : x.entrySet()) {
                if (!y.containsKey(e.getKey()) || !same(e.getValue(), y.get(e.getKey()))) return false;
            }
            return true;
        }
        if (a instanceof List && b instanceof List) {
            List<?> x = (List<?>) a, y = (List<?>) b;
            if (x.size() != y.size()) return false;
            for (int i = 0; i < x.size(); i++) if (!same(x.get(i), y.get(i))) return false;
            return true;
        }
        return a.equals(b);
    }
}
