package io.elasticore.chartdb;

import io.elasticore.base.model.pub.rules.schema.Column;
import io.elasticore.base.model.pub.rules.schema.ColumnType;
import io.elasticore.base.model.pub.rules.schema.Database;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The database a blueprint's diagram is drawn for, and how much of the model it draws.
 *
 * The generator writes the project's DDL for four databases (env guide 9-1: h2, postgresql, oracle,
 * sqlserver), each column in the words of that database's Hibernate dialect ({@link Database#type}).
 * A diagram drawn for one of them says its columns in the same words, so the SQL ChartDB exports from
 * it declares the tables that DDL declares. The tables are worked out once, in PostgreSQL's types, and
 * said again here for the database asked for - by the generator's own {@link Database}, not by a table
 * of this module's.
 *
 * <pre>
 * database       h2, postgresql (default), oracle, sqlserver   - postgres, mssql and sql_server too
 * comments       false (default): none, as the DDL has none; true: each column's label, as
 *                ddl { comments = true } writes them; all: the entities' labels too, which no DDL has
 * defaults       false (default): @default is the initial value of the entity's field, not a DEFAULT of
 *                the column, and the DDL has none; true draws it as one
 * oracleVersion  23 or later: a boolean is BOOLEAN on Oracle, NUMBER(1) below and unsaid
 * </pre>
 *
 * ChartDB has no H2: its diagram is a "generic" one. And ChartDB writes sizes of few types only, so
 * a type whose size it would drop carries it in its name - {@code varchar2(50 char)},
 * {@code datetime2(6)}.
 *
 * A blueprint written from a diagram (to-yaml) is drawn as it was before this: for the database the
 * diagram had, in ChartDB's types for it, with every comment and default - its sidecar keeps what the
 * blueprint does not say and was written against that.
 */
final class Dialect {

    static final String NONE = "none", COLUMNS = "columns", ALL = "all";

    /** The database as it was asked for: one of the generator's, or a ChartDB databaseType. */
    final String requested;
    /** The generator's database the diagram is said in, or null: ChartDB's types for {@link #requested}. */
    final Database ddl;
    final String comments;
    final boolean defaults;
    final int oracleVersion;
    /** Drawn as the diagram the blueprint was written from was ({@link #erd}), not for a DDL. */
    final boolean ofDiagram;

    private Dialect(String requested, Database ddl, String comments, boolean defaults, int oracleVersion) {
        this.ofDiagram = ddl == null && ALL.equals(comments) && defaults;
        this.requested = requested;
        this.ddl = ddl;
        this.comments = comments;
        this.defaults = defaults;
        this.oracleVersion = oracleVersion;
    }

    /** The diagram of a blueprint that was written from a diagram: as that diagram was. */
    static Dialect erd(String database) {
        return new Dialect(database == null ? "postgresql" : database, null, ALL, true, 0);
    }

    /**
     * The diagram of a blueprint someone wrote, for one of the generator's databases.
     *
     * @param database      null is postgresql; a database the generator writes no DDL for is drawn in
     *                      ChartDB's types for it
     * @param comments      true, false, all; null is false
     * @param defaults      true or false; null is false
     * @param oracleVersion the Oracle the tables are for; null is unsaid
     */
    static Dialect ddl(String database, String comments, String defaults, String oracleVersion) {
        String asked = database == null || database.trim().isEmpty() ? "postgresql" : database.trim().toLowerCase(Locale.ROOT);
        // ChartDB's names for the two the generator names otherwise.
        Database db = Database.of("sql_server".equals(asked) ? "sqlserver" : "generic".equals(asked) ? "h2" : asked);
        String c = comments == null ? NONE : comments.trim().toLowerCase(Locale.ROOT);
        c = "true".equals(c) || COLUMNS.equals(c) ? COLUMNS : ALL.equals(c) ? ALL : NONE;
        int version = 0;
        try {
            if (oracleVersion != null && !oracleVersion.trim().isEmpty()) version = Integer.parseInt(oracleVersion.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("oracleVersion is a number (23): " + oracleVersion);
        }
        return new Dialect(db != null ? db.id : asked, db, c, "true".equalsIgnoreCase(defaults == null ? "" : defaults.trim()),
                version);
    }

    /** What the sidecar keeps of this, for the next diagram to be drawn alike. */
    Map<String, Object> record() {
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        r.put("database", requested);
        r.put("comments", comments);
        r.put("defaults", defaults);
        if (oracleVersion > 0) r.put("oracleVersion", oracleVersion);
        return r;
    }

    /**
     * The dialect of a blueprint: what was asked for, else what its sidecar recorded, else - with a
     * sidecar that records none, one to-yaml wrote - the diagram that sidecar was written from.
     *
     * @param side the sidecar's {@code chartdb} map, or null where the blueprint has none
     */
    static Dialect of(Map<String, Object> side, String database, String comments, String defaults, String oracleVersion) {
        if (side == null) return ddl(database, comments, defaults, oracleVersion);
        Map<String, Object> record = ChartDbIo.map(side.get("derived"));
        if (record.isEmpty()) {
            Object drawn = ChartDbIo.map(side.get("diagram")).get("databaseType");
            return erd(database != null ? database : drawn == null ? null : String.valueOf(drawn));
        }
        return ddl(database != null ? database : text(record.get("database")),
                comments != null ? comments : text(record.get("comments")),
                defaults != null ? defaults : text(record.get("defaults")),
                oracleVersion != null ? oracleVersion : text(record.get("oracleVersion")));
    }

    private static String text(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    /** The database the tables are worked out in: PostgreSQL's types, which are then said again. */
    String readerDatabase() {
        return ddl != null ? "postgresql" : requested;
    }

    /** ChartDB's databaseType of the diagram. */
    String chartDbType() {
        if (ddl == null) return requested;
        switch (ddl) {
            case H2: return "generic";
            case SQLSERVER: return "sql_server";
            default: return ddl.id;
        }
    }

    /** The generator's database a diagram was drawn for, by its databaseType. */
    static String databaseOf(Object chartDbType) {
        String t = String.valueOf(chartDbType);
        return "generic".equals(t) ? "h2" : "sql_server".equals(t) ? "sqlserver" : t;
    }

    // ---- the diagram, said for the database --------------------------------------------------------

    /** Keys the reader leaves on a column for this pass; none is ChartDB's, and none stays. */
    static final String DSL = "$dsl", NATIVE_KEY = "$nativeKey";

    void apply(Map<String, Object> diagram) {
        diagram.put("databaseType", chartDbType());
        for (Map<String, Object> t : ChartDbIo.maps(diagram.get("tables"))) {
            if (!ALL.equals(comments)) t.remove("comments");
            for (Map<String, Object> f : ChartDbIo.maps(t.get("fields"))) {
                if (NONE.equals(comments)) f.remove("comments");
                if (!defaults) f.remove("default");
                if (ddl != null) say(f);
                f.remove(DSL);
                f.remove(NATIVE_KEY);
            }
        }
    }

    /** The column in the database's words. */
    private void say(Map<String, Object> f) {
        // Hibernate's native generator numbers Envers' revision by an identity where the dialect prefers one.
        if (Boolean.TRUE.equals(f.get(NATIVE_KEY)) && ddl.nativeIdentity()) f.put("increment", true);
        if (ddl == Database.POSTGRESQL) return;
        Column c = neutral(f);
        if (c == null) return;
        String sql = ddl.type(c, oracleVersion);
        f.remove("characterMaximumLength");
        f.remove("precision");
        f.remove("scale");

        Matcher m = SIZED.matcher(sql);
        String base = m.matches() ? m.group(1) : sql;
        String size = m.matches() ? m.group(2) : null;
        String rest = m.matches() && m.group(3) != null ? m.group(3) : "";
        String id = (base + rest).toLowerCase(Locale.ROOT).replace(' ', '_');
        String name = sql.toLowerCase(Locale.ROOT);
        if (size != null && rest.isEmpty() && written(base)) {
            // A size ChartDB's export writes from the column: kept there, as ChartDB keeps one.
            name = base.toLowerCase(Locale.ROOT);
            String[] parts = size.split(",");
            if (parts.length == 2) {
                f.put("precision", Integer.valueOf(parts[0].trim()));
                f.put("scale", Integer.valueOf(parts[1].trim()));
            } else {
                // SQL Server's MAX is -1 to ChartDB.
                f.put("characterMaximumLength", "MAX".equals(size) ? "-1" : size);
            }
        }
        // ChartDB writes Oracle's and a generic diagram's SQL with its PostgreSQL export, which numbers a key
        // as bigserial or not at all: the database's own words for it go with the type, as its size does.
        if (Boolean.TRUE.equals(f.get("increment")) && ddl != Database.SQLSERVER) {
            name += ddl.identity().toLowerCase(Locale.ROOT);
        }
        Map<String, Object> type = new LinkedHashMap<String, Object>();
        type.put("id", id);
        type.put("name", name);
        f.put("type", type);
    }

    /** A type's name without the words that number a key ({@link Database#identity}), which {@code increment} says. */
    static String withoutIdentity(String name) {
        return name.replaceAll("(?i) generated by default (on null )?as identity$", "");
    }

    private static final Pattern SIZED = Pattern.compile("^([A-Z0-9_]+(?: [A-Z]+)*?)\\(([^)]*)\\)( .*)?$");

    /**
     * Whether ChartDB's SQL export writes the size of this type from the column's length or precision:
     * its SQL Server export of (n)varchar, (n)char, varbinary, decimal and numeric; its PostgreSQL
     * export - which Oracle's and a generic diagram's are written by too - of varchar, char, decimal
     * and numeric.
     */
    private boolean written(String base) {
        if ("DECIMAL".equals(base) || "NUMERIC".equals(base) || "VARCHAR".equals(base) || "CHAR".equals(base)) return true;
        return ddl == Database.SQLSERVER && ("NVARCHAR".equals(base) || "NCHAR".equals(base) || "VARBINARY".equals(base));
    }

    /** The column in the generator's database-neutral words, read off its PostgreSQL type; null where it has none. */
    private static Column neutral(Map<String, Object> f) {
        String id = SqlTypes.normalize(String.valueOf(ChartDbIo.map(f.get("type")).get("id")));
        String dsl = f.get(DSL) == null ? "" : String.valueOf(f.get(DSL));
        String name = String.valueOf(f.get("name"));
        int length = number(f.get("characterMaximumLength"));
        ColumnType type;
        boolean ascii = false;
        if ("varchar".equals(id)) type = ColumnType.TEXT;
        else if ("text".equals(id)) {
            // clob and longtext are a JPA lob; text is columnDefinition = "TEXT".
            boolean lob = SqlTypes.CLOB.equals(dsl) || SqlTypes.LONGTEXT.equals(dsl);
            type = lob ? ColumnType.LONG_TEXT : ColumnType.UNBOUNDED_TEXT;
            ascii = lob;
        } else if ("bytea".equals(id)) type = ColumnType.LONG_BINARY;
        else if ("bigint".equals(id)) type = ColumnType.BIGINT;
        else if ("int".equals(id)) type = ColumnType.INTEGER;
        else if ("smallint".equals(id)) type = ColumnType.TINYINT;
        else if ("boolean".equals(id)) type = ColumnType.BOOLEAN;
        else if ("numeric".equals(id) || "decimal".equals(id)) type = ColumnType.DECIMAL;
        else if ("double_precision".equals(id)) type = ColumnType.DOUBLE;
        else if ("real".equals(id)) type = ColumnType.REAL;
        else if ("date".equals(id)) type = ColumnType.DATE;
        else if ("time".equals(id)) type = ColumnType.TIME;
        else if ("timestamp".equals(id)) type = ColumnType.TIMESTAMP;
        else if ("timestamptz".equals(id)) type = ColumnType.TIMESTAMP_TZ;
        else if ("uuid".equals(id)) type = ColumnType.UUID;
        else if ("json".equals(id) || "jsonb".equals(id)) type = ColumnType.JSON;
        else if ("xml".equals(id)) type = ColumnType.XML;
        else return null;
        Column c = Column.of(name, type).ascii(ascii);
        if (length > 0) c = c.length(length);
        if (type == ColumnType.DECIMAL && number(f.get("precision")) > 0) {
            c = c.decimal(number(f.get("precision")), number(f.get("scale")));
        }
        return c;
    }

    private static int number(Object o) {
        if (o instanceof Number) return ((Number) o).intValue();
        try {
            return o == null ? 0 : Integer.parseInt(String.valueOf(o).trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // ---- and back: a column of the diagram as the DSL says it ------------------------------------------

    /** A column's type as ChartDB's SQL export writes it, in capitals: the name, and the size the column carries. */
    static String sql(Map<String, Object> f) {
        StringBuilder type = new StringBuilder(
                withoutIdentity(String.valueOf(ChartDbIo.map(f.get("type")).get("name"))).toUpperCase(Locale.ROOT));
        if (f.get("characterMaximumLength") != null) {
            String length = String.valueOf(f.get("characterMaximumLength"));
            type.append('(').append("-1".equals(length) ? "MAX" : length).append(')');
        } else if (f.get("scale") != null) {
            type.append('(').append(f.get("precision")).append(',').append(f.get("scale")).append(')');
        } else if (f.get("precision") != null) {
            type.append('(').append(f.get("precision")).append(')');
        }
        return type.toString();
    }

    /** DSL type -> the generator's neutral type, in the order a column type that two of them share is read. */
    private static final Object[][] WORDS = {
            {SqlTypes.STRING, ColumnType.TEXT}, {SqlTypes.LONG, ColumnType.BIGINT}, {SqlTypes.INT, ColumnType.INTEGER},
            {SqlTypes.BOOLEAN, ColumnType.BOOLEAN}, {SqlTypes.DECIMAL, ColumnType.DECIMAL},
            {SqlTypes.DOUBLE, ColumnType.DOUBLE}, {SqlTypes.FLOAT, ColumnType.REAL}, {SqlTypes.DATE, ColumnType.DATE},
            {SqlTypes.TIME, ColumnType.TIME}, {SqlTypes.DATETIME, ColumnType.TIMESTAMP},
            {SqlTypes.TIMESTAMP, ColumnType.TIMESTAMP_TZ}, {SqlTypes.TEXT, ColumnType.UNBOUNDED_TEXT},
            {SqlTypes.CLOB, ColumnType.LONG_TEXT}, {SqlTypes.BLOB, ColumnType.LONG_BINARY}, {SqlTypes.JSON, ColumnType.JSON}};

    /**
     * The DSL type a column of this database's diagram is: the one the generator would declare exactly
     * so ({@link Database#type}). {type word, size or null}, or null where no DSL type gives that column.
     */
    String[] dslWord(Map<String, Object> f) {
        if (ddl == null) return null;
        String sql = sql(f).replaceAll("\\s*,\\s*", ",");
        Matcher numbers = Pattern.compile("\\((\\d+)(?:,(\\d+))?").matcher(sql);
        int first = 0, second = 0;
        if (numbers.find()) {
            first = Integer.parseInt(numbers.group(1));
            second = numbers.group(2) == null ? 0 : Integer.parseInt(numbers.group(2));
        }
        for (Object[] w : WORDS) {
            ColumnType type = (ColumnType) w[1];
            Column c = Column.of("x", type);
            String size = null;
            if (type == ColumnType.TEXT) {
                if (first <= 0) continue;
                c = c.length(first);
                size = String.valueOf(first);
            } else if (type == ColumnType.DECIMAL) {
                if (first <= 0) continue;
                c = c.decimal(first, second);
                size = first + "." + second;
            } else if (type == ColumnType.LONG_TEXT) {
                c = c.ascii(true);
            }
            if (ddl.type(c, oracleVersion).replaceAll("\\s*,\\s*", ",").equals(sql)) return new String[]{(String) w[0], size};
        }
        return null;
    }

    /** The databases the generator writes DDL for, as the option names them. */
    static List<String> databases() {
        List<String> out = new ArrayList<String>();
        for (Database d : Database.values()) out.add(d.id);
        return out;
    }
}
