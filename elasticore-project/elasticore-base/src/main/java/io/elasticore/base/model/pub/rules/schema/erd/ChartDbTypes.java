package io.elasticore.base.model.pub.rules.schema.erd;

import io.elasticore.base.model.pub.rules.schema.Database;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A column type of the DDL as a ChartDB diagram names it.
 *
 * The type is the one {@link Database#type} wrote into the DDL - VARCHAR(40),
 * NUMERIC(12,2), TIMESTAMP(6) WITH TIME ZONE - taken apart into the name and
 * the sizes a diagram keeps beside it; nothing is worked out from the model
 * here. The ids below are data: the type ids a ChartDB diagram file uses for
 * each database, as the first ChartDB converter of this project listed them
 * (issue #357), whose files ChartDB's import accepted. No code of ChartDB's
 * (AGPL-3.0) is used.
 */
final class ChartDbTypes {

    /** A type's id where it is not its name in lower case with underscores, for every database. */
    private static final Map<String, String> IDS = new HashMap<String, String>();
    /** The same, for one database: the database's id, a space, the name. */
    private static final Map<String, String> IDS_OF = new HashMap<String, String>();

    static {
        IDS.put("integer", "int");
        IDS.put("character_varying", "varchar");
        IDS_OF.put("postgresql timestamp_with_time_zone", "timestamptz");
    }

    /** Types whose one size is a length; any other's is a precision (TIMESTAMP(6), NUMBER(19)). */
    private static final Set<String> SIZED_BY_LENGTH = new HashSet<String>(
            Arrays.asList("varchar", "char", "nvarchar", "nchar", "varchar2", "nvarchar2", "varbinary", "raw"));

    private ChartDbTypes() {}

    /** ChartDB's name of the database a diagram is of; H2 is none it knows. */
    static String databaseType(Database db) {
        switch (db) {
            case POSTGRESQL:
                return "postgresql";
            case ORACLE:
                return "oracle";
            case SQLSERVER:
                return "sql_server";
            default:
                return "generic";
        }
    }

    /** A type of the DDL, taken apart. */
    static final class Type {
        final String id;
        final String name;
        /** The length as a diagram holds it - text, "max" too - or null. */
        final String length;

        final Integer precision;
        final Integer scale;

        Type(String id, String name, String length, Integer precision, Integer scale) {
            this.id = id;
            this.name = name;
            this.length = length;
            this.precision = precision;
            this.scale = scale;
        }
    }

    /** VARCHAR2(40 CHAR), NUMERIC(12,2), TIMESTAMP(6) WITH TIME ZONE, BIGINT. */
    static Type of(Database db, String sql) {
        int open = sql.indexOf('(');
        int close = sql.indexOf(')');
        String words = open < 0 ? sql : sql.substring(0, open) + sql.substring(close + 1);
        String name = words.trim().toLowerCase(Locale.ROOT);
        String plain = name.replace(' ', '_');
        String id = IDS_OF.get(db.id + " " + plain);
        if (id == null) id = IDS.get(plain);
        if (id == null) id = plain;
        if (open < 0) return new Type(id, name, null, null, null);
        // Oracle counts a text's length in characters: VARCHAR2(40 CHAR).
        String sizes = sql.substring(open + 1, close).replace(" CHAR", "");
        int comma = sizes.indexOf(',');
        String first = (comma < 0 ? sizes : sizes.substring(0, comma)).trim().toLowerCase(Locale.ROOT);
        if (comma >= 0) {
            return new Type(
                    id,
                    name,
                    null,
                    Integer.valueOf(first),
                    Integer.valueOf(sizes.substring(comma + 1).trim()));
        }
        if (SIZED_BY_LENGTH.contains(id)) return new Type(id, name, first, null, null);
        return new Type(id, name, null, Integer.valueOf(first), null);
    }
}
