package io.elasticore.chartdb;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.entity.BaseFieldType;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityModels;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.enums.EnumConstant;
import io.elasticore.base.model.enums.EnumModel;
import io.elasticore.base.model.pub.rules.verify.BlueprintLoader;
import io.elasticore.base.util.ConsoleLog;

import java.io.File;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * The diagram a blueprint describes.
 *
 * The blueprint is loaded by elasticore-base's own loader - the path the
 * generator takes - and read the way {@code OssieSemanticModelExporter} reads
 * it: an entity with a table of its own is a table, a to-one reference is its
 * join column and a relationship, an enumeration and an {@code @embeddable}
 * are custom types where the database has them. What the DSL does not say -
 * where a table is drawn, its colour, a note - is not made up here beyond a
 * layout that keeps the tables apart; the diagram file itself keeps the rest (to-json --base).
 *
 * The result is a named diagram ({@link ChartDbIo}). {@link #dslNames} tells
 * which entity or enumeration each table and custom type came from.
 */
final class DslReader {

    static final String DEFAULT_TABLE_COLOR = "#8eb7ff";
    static final String VIEW_COLOR = "#b0b0b0";

    private final String database;
    /** The database the diagram is said for at the end, and how much of the model it draws. */
    private final Dialect dialect;
    private final List<String> warnings;
    private final boolean customTypes;

    private final List<Unit> units = new ArrayList<Unit>();
    private final Map<Entity, Unit> unitOf = new IdentityHashMap<Entity, Unit>();
    private final List<Map<String, Object>> relationships = new ArrayList<Map<String, Object>>();
    private final Map<String, Map<String, Object>> types = new LinkedHashMap<String, Map<String, Object>>();
    /** custom type name or table key -> the DSL name it came from */
    final Map<String, String> dslNames = new LinkedHashMap<String, String>();
    /**
     * Where each column comes from: table key -> column -> {domain, entity, field, kind}. The entity is
     * the one whose line declares the field - a parent's for an inherited column, the value's for an
     * embedded one - and the kind is value, reference or embedded. A column the model adds on its own
     * (a blind index, a subclass's copy of its parent's key) is not in it, nor is a table no entity stands for.
     */
    final Map<String, Map<String, String[]>> origin = new LinkedHashMap<String, Map<String, String[]>>();
    /** table key -> {domain, entity} of the entity whose table it is */
    final Map<String, String[]> tableEntity = new LinkedHashMap<String, String[]>();
    /** domain directory -> its table prefix */
    final Map<String, String> prefixes = new LinkedHashMap<String, String>();
    /** domain directory -> table keys, for a layout that groups them */
    final Map<String, List<String>> tablesByDomain = new LinkedHashMap<String, List<String>>();
    private ECoreModelContext ctx;

    private static final class Unit {
        final ECoreModelContext ctx;
        final String domain;
        final ECoreModel model;
        final Entity entity;
        String key;

        Unit(ECoreModelContext ctx, String domain, ECoreModel model, Entity entity) {
            this.ctx = ctx;
            this.domain = domain;
            this.model = model;
            this.entity = entity;
        }
    }

    private DslReader(Dialect dialect, List<String> warnings) {
        this.dialect = dialect;
        this.database = dialect.readerDatabase();
        this.warnings = warnings;
        // The generator's DDL has no enum or composite type in any database: an enumeration is the
        // VARCHAR of its stored code and an embedded value the columns of its holder's table. Drawn as
        // the diagram a blueprint was written from (to-json --base), they are that diagram's types.
        this.customTypes = dialect.ofDiagram;
    }

    /**
     * @param blueprintRoot the directory that holds one directory per domain, each with an env.yml
     * @param database      the diagram's databaseType, which decides how each DSL type is named
     * @param onlyDomain    the one domain directory to draw, or null for all of them. Every domain is
     *                      loaded either way: a reference into another domain has to resolve
     */
    static DslReader read(File blueprintRoot, String database, List<String> warnings, String onlyDomain) {
        return read(blueprintRoot, Dialect.erd(database), warnings, onlyDomain, null);
    }

    /** The diagram for one of the generator's databases, as its DDL has the tables ({@link Dialect#ddl}). */
    static DslReader read(File blueprintRoot, String database, List<String> warnings, String onlyDomain,
                          String architecture) {
        return read(blueprintRoot, Dialect.ddl(database, null, null, null), warnings, onlyDomain, architecture);
    }

    /**
     * @param architecture the project's architecture as its build says it (elasticore { architecture }):
     *                     layered, ddd or hexagonal, and after a slash its language where that is not
     *                     Java (layered/kotlin). Neither is in the blueprint, and both decide tables -
     *                     {@code referenceColumn} is read by ddd and hexagonal only, and the Kotlin
     *                     entities audit the column of a relation. Null is layered
     */
    static DslReader read(File blueprintRoot, Dialect dialect, List<String> warnings, String onlyDomain,
                          String architecture) {
        DslReader reader = new DslReader(dialect, warnings);
        reader.onlyDomain = onlyDomain;
        String build = architecture == null ? "layered" : architecture.trim().toLowerCase();
        // "layered/kotlin": the language after the architecture, as the build says both.
        int slash = build.indexOf('/');
        reader.architecture = slash < 0 ? build : build.substring(0, slash);
        // After it, in any order: the language where it is Kotlin, and v2 where the build keeps the 2.x output.
        for (String word : slash < 0 ? new String[0] : build.substring(slash + 1).split("/")) {
            if (word.startsWith("kot")) reader.kotlin = true;
            if (word.equals("v2")) reader.v2 = true;
        }
        reader.auditSuffix = auditSuffixOf(blueprintRoot);
        // timestamp and blob are types the 3.0 rule engine resolves; read as it reads them.
        boolean before = BaseFieldType.ruleEngineTypes();
        BaseFieldType.ruleEngineTypes(true);
        try {
            ConsoleLog.clearKey("DSL_WARN");
            ConsoleLog.clearKey("DSL_ERROR");
            BlueprintLoader loader = BlueprintLoader.load(blueprintRoot.getAbsolutePath());
            if (loader.isEmpty()) {
                throw new IllegalArgumentException("No domain under " + blueprintRoot
                        + ": a domain is a directory with an env.yml");
            }
            reader.collect(loader);
            reader.build();
            for (String key : new String[]{"DSL_ERROR", "DSL_WARN"}) {
                reader.dslMessages.addAll(stored(key));
            }
        } finally {
            BaseFieldType.ruleEngineTypes(before);
        }
        return reader;
    }

    private String onlyDomain;
    private String architecture = "layered";
    private boolean kotlin;
    /**
     * The build keeps the 2.x generator's code (elasticore { output = 'v2' }). Its entities give the
     * inverse side of a one-to-one a column of its own; the 3.x code maps it by the other side's.
     */
    private boolean v2;

    /** org.hibernate.envers.audit_table_suffix of the application.yml (or .properties) the blueprint lies beside. */
    private static String auditSuffixOf(File blueprintRoot) {
        File resources = blueprintRoot.getAbsoluteFile().getParentFile();
        if (resources == null) return "_aud";
        java.util.regex.Pattern p = java.util.regex.Pattern.compile("audit_table_suffix\\s*[:=]\\s*[\"']?([A-Za-z0-9_]+)");
        for (String name : new String[]{"application.yml", "application.yaml", "application.properties"}) {
            File f = new File(resources, name);
            if (!f.isFile()) continue;
            try {
                String text = new String(java.nio.file.Files.readAllBytes(f.toPath()),
                        java.nio.charset.StandardCharsets.UTF_8);
                java.util.regex.Matcher m = p.matcher(text);
                if (m.find()) return m.group(1);
            } catch (java.io.IOException e) {
                // Unreadable settings are no settings: Envers' own suffix.
            }
        }
        return "_aud";
    }

    /** What the loader said about the DSL while reading it. */
    final List<String> dslMessages = new ArrayList<String>();

    @SuppressWarnings("unchecked")
    private static List<String> stored(String key) {
        try {
            java.lang.reflect.Field f = ConsoleLog.class.getDeclaredField("consoleLogMap");
            f.setAccessible(true);
            Object logs = ((Map<String, Object>) f.get(null)).get(key);
            if (logs instanceof List) {
                List<String> out = new ArrayList<String>();
                for (Object o : (List<Object>) logs) out.add(key + ": " + o);
                return out;
            }
        } catch (Exception ignored) {
            // The count below still says that there were some.
        }
        List<String> out = new ArrayList<String>();
        int n = ConsoleLog.countStoredLogkey(key);
        if (n > 0) out.add(key + ": " + n + " message(s)");
        return out;
    }

    private final Map<String, Object> diagram = new LinkedHashMap<String, Object>();

    Map<String, Object> diagram() {
        return diagram;
    }

    // ---- the model ---------------------------------------------------------------------

    private void collect(BlueprintLoader loader) {
        for (Map.Entry<String, ECoreModelContext> e : loader.contexts().entrySet()) {
            for (ECoreModel model : loader.modelsOf(e.getKey())) {
                EntityModels entities = model.getEntityModels();
                if (entities == null) continue;
                ModelComponentItems<Entity> items = entities.getItems();
                for (int i = 0; i < items.size(); i++) {
                    Entity entity = items.get(i);
                    if (entity == null) continue;
                    Unit u = new Unit(e.getValue(), loader.domainDirNameOf(e.getKey()), model, entity);
                    unitOf.put(entity, u);
                    if (isTable(entity)) {
                        u.key = Names.key(schema(u), table(u));
                        if (onlyDomain == null || onlyDomain.equals(u.domain)) units.add(u);
                    }
                }
                if (onlyDomain == null || onlyDomain.equals(loader.domainDirNameOf(e.getKey()))) {
                    models.add(new Unit(e.getValue(), loader.domainDirNameOf(e.getKey()), model, null));
                }
            }
        }
    }

    /** Every domain drawn, for the types it declares whether or not a table uses them. */
    private final List<Unit> models = new ArrayList<Unit>();

    private void build() {
        List<String> domains = new ArrayList<String>();
        List<Object> tables = new ArrayList<Object>();
        if (customTypes) {
            // Every enumeration and embeddable, in the order the model declares them.
            for (Unit m : models) {
                ctx = m.ctx;
                if (m.model.getEnumModels() != null) {
                    ModelComponentItems<EnumModel> enums = m.model.getEnumModels().getItems();
                    for (int i = 0; i < enums.size(); i++) if (enums.get(i) != null) enumType(enums.get(i));
                }
                if (m.model.getEntityModels() != null) {
                    ModelComponentItems<Entity> items = m.model.getEntityModels().getItems();
                    for (int i = 0; i < items.size(); i++) {
                        Entity e = items.get(i);
                        if (e != null && e.getMetaInfo().hasMetaAnnotation("embeddable")) compositeType(e);
                    }
                }
            }
        }
        for (Unit u : units) {
            ctx = u.ctx;
            if (!domains.contains(u.domain)) domains.add(u.domain);
            tables.add(table(u, tables.size()));
            dslNames.put(u.key, u.entity.getIdentity().getName());
            List<String> keys = tablesByDomain.get(u.domain);
            if (keys == null) tablesByDomain.put(u.domain, keys = new ArrayList<String>());
            keys.add(u.key);
        }
        for (Unit m : models) {
            ctx = m.ctx;
            outbox(m);
        }
        if (revisions) revisionTable();
        for (Object[] d : derivedTables) {
            Map<String, Object> t = ChartDbIo.map(d[1]);
            t.put("order", tables.size());
            tables.add(t);
            if (d[0] == null) continue;
            List<String> keys = tablesByDomain.get(String.valueOf(d[0]));
            if (keys == null) tablesByDomain.put(String.valueOf(d[0]), keys = new ArrayList<String>());
            keys.add(Names.key(t.get("schema"), t.get("name")));
        }
        StringBuilder name = new StringBuilder();
        for (String d : domains) name.append(name.length() > 0 ? ", " : "").append(d);
        diagram.put("name", name.toString());
        diagram.put("databaseType", database);
        diagram.put("tables", tables);
        diagram.put("relationships", new ArrayList<Object>(relationships));
        diagram.put("dependencies", new ArrayList<Object>());
        diagram.put("areas", new ArrayList<Object>());
        diagram.put("customTypes", new ArrayList<Object>(types.values()));
        diagram.put("notes", new ArrayList<Object>());
        dialect.apply(diagram);
    }

    /**
     * An entity with a table of its own: not a value embedded in another's, not a plain {@code @abstract}
     * frame, and of an {@code @abstract(entity)} root only one that maps JOINED - under TABLE_PER_CLASS
     * the root has no table and each subclass's table has its columns.
     */
    private static boolean isTable(Entity entity) {
        if (entity.getMetaInfo().hasMetaAnnotation("embeddable")) return false;
        if (isFrame(entity)) return false;
        return !isRoot(entity) || joined(entity);
    }

    /** A plain {@code @abstract}: no table, its columns are in the tables of what extends it. */
    private static boolean isFrame(Entity entity) {
        return entity.getMetaInfo().hasMetaAnnotation("abstract") && !isRoot(entity);
    }

    /** {@code @abstract(entity)}: the root of a hierarchy. */
    private static boolean isRoot(Entity entity) {
        String kind = entity.getMetaInfo().getMetaAnnotationValue("abstract");
        return entity.getMetaInfo().hasMetaAnnotation("abstract") && kind != null && "entity".equalsIgnoreCase(kind.trim());
    }

    /** Whether a root maps JOINED, said on its {@code @jpa:Inheritance} (or {@code @entity:}) line. */
    private static boolean joined(Entity root) {
        Map<String, Annotation> meta = root.getMetaInfo().getMetaAnnotationMap();
        if (meta == null) return false;
        for (Map.Entry<String, Annotation> e : meta.entrySet()) {
            boolean nativeLine = e.getKey().contains("jpa:") || e.getKey().contains("entity:");
            if (nativeLine && String.valueOf(e.getValue()).contains("JOINED")) return true;
        }
        return false;
    }

    /** The entity {@code @extend} names, or null. */
    private Entity parentOf(Entity entity) {
        String parent = entity.getMetaInfo().getMetaAnnotationValue("extend");
        if (parent == null || parent.trim().isEmpty()) return null;
        return ctx.findModelComponent(parent.trim(), Entity.class);
    }

    /** The JOINED root above an entity - the table that holds the columns it inherits - or null. */
    private Entity joinedRootAbove(Entity entity) {
        Entity p = parentOf(entity);
        for (int depth = 0; p != null && depth < 20; depth++) {
            if (isRoot(p)) return joined(p) ? p : null;
            p = parentOf(p);
        }
        return null;
    }

    private static String table(Unit u) {
        // table.prefix goes before the name @table gives too: @table(products) with shop_ is shop_products.
        String prefix = u.model.getConfig("table.prefix");
        prefix = prefix != null ? prefix.trim() : "";
        String declared = u.entity.getMetaInfo().getMetaAnnotationValue("table", "tbl");
        if (declared != null && !declared.trim().isEmpty()) {
            return prefix + unquote(declared).trim().toLowerCase(java.util.Locale.ROOT);
        }
        return prefix + u.entity.getTableName();
    }

    private static String schema(Unit u) {
        String declared = u.entity.getMetaInfo().getMetaAnnotationValue("schema");
        if (declared != null && !declared.isEmpty()) return declared;
        String domainWide = u.model.getConfig("tableSchema");
        return domainWide != null && !domainWide.isEmpty() ? domainWide : null;
    }

    // ---- a table -------------------------------------------------------------------------

    private Map<String, Object> table(Unit u, int order) {
        Entity entity = u.entity;
        Map<String, Object> t = new LinkedHashMap<String, Object>();
        t.put("name", table(u));
        String schema = schema(u);
        if (schema != null) t.put("schema", schema);
        t.put("x", 0);
        t.put("y", 0);

        // The fields, keyed by column: a column is in a table once.
        Map<String, Map<String, Object>> fields = new LinkedHashMap<String, Map<String, Object>>();
        List<Field> all = declarationOrder(entity);
        // Under JOINED the columns a subclass inherits are in the root's table; its own holds the key.
        Entity root = joinedRootAbove(entity);
        Map<?, ?> inherited = root == null ? null : root.getAllFieldListMap();
        List<Object> derivedIndexes = new ArrayList<Object>();
        java.util.Set<String> notAudited = new java.util.HashSet<String>();
        String tableName = table(u);
        for (Field f : all) {
            if (f.hasAnnotation("transient") || f.hasAnnotation("formula")) continue;
            if (inherited != null && inherited.containsKey(f.getName())) continue;
            java.util.Set<String> before = new java.util.HashSet<String>(fields.keySet());
            EnumModel en = enumOf(f);
            Entity target = en == null ? entityOf(f) : null;
            if (f.getTypeInfo().isList()) {
                manyToMany(u, f, all);
            } else if (f.getTypeInfo().isBaseType() || en != null || target == null) {
                String column = columnOf(f);
                put(fields, column(f, column, en), f, entity);
                foreignKey(u, f);
                boolean login = f.hasAnnotation("login") && entity.getMetaInfo().hasMetaAnnotation("signin");
                if ((unique(f) || login) && !isKey(f)) derivedIndexes.add(index("uk_", tableName, column, true));
                if (f.hasAnnotation("encrypt")) blindIndex(fields, derivedIndexes, f, column, tableName);
            } else if (target.getMetaInfo().hasMetaAnnotation("embeddable")) {
                embedded(fields, f, target, entity);
            } else if (!isFrame(target)) {
                reference(u, fields, f, target, all);
                if (f.hasAnnotation("onetoone")) {
                    // One row on each side: the join column is unique.
                    for (String column : fields.keySet()) {
                        if (!before.contains(column)) derivedIndexes.add(index("uk_", tableName, column, true));
                    }
                }
            }
            if (f.hasAnnotation("notaudited")) {
                for (String column : fields.keySet()) if (!before.contains(column)) notAudited.add(column);
            }
            // Where the columns this field gave come from, for a change of the diagram to find its line.
            String kind = f.getTypeInfo().isBaseType() || en != null || target == null ? "value"
                    : target.getMetaInfo().hasMetaAnnotation("embeddable") ? "embedded" : "reference";
            Entity declaring = declaringEntity(entity, f);
            Unit home = "embedded".equals(kind) ? unitOf.get(target) : unitOf.get(declaring);
            for (String column : fields.keySet()) {
                if (before.contains(column) || blindIndexes.contains(column) || home == null) continue;
                Map<String, String[]> columns = origin.get(u.key);
                if (columns == null) origin.put(u.key, columns = new LinkedHashMap<String, String[]>());
                String field = "embedded".equals(kind) ? embeddedField(target, column) : f.getName();
                columns.put(column, new String[]{home.domain, home.entity.getIdentity().getName(), field, kind,
                        declaring == entity || "embedded".equals(kind) ? "" : "inherited"});
            }
        }
        tableEntity.put(u.key, new String[]{u.domain, entity.getIdentity().getName()});
        String domainPrefix = u.model.getConfig("table.prefix");
        prefixes.put(u.domain, domainPrefix == null ? "" : domainPrefix.trim());
        if (root != null) {
            Unit to = unitOf.get(root);
            List<String> key = new ArrayList<String>();
            List<String> referenced = new ArrayList<String>();
            for (Field k : keysOf(root)) {
                Map<String, Object> c = column(k, columnOf(k), null);
                c.remove("increment");
                c.remove("default");
                put(fields, c, k, entity);
                key.add(columnOf(k));
                referenced.add(columnOf(k));
            }
            // The subclass's row is its parent's: a key that is a foreign key, one to one.
            if (to != null && to.key != null) foreignKey(u, "parent", key, to, referenced, true);
        }
        for (String last : blindIndexes) fields.put(last, fields.remove(last));
        blindIndexes.clear();
        t.put("fields", new ArrayList<Object>(fields.values()));
        List<Object> indexes = indexes(entity, fields);
        for (Object derived : derivedIndexes) {
            // Not twice what @Index already says: a unique index on that one column.
            boolean said = false;
            for (Object declared : indexes) {
                Map<String, Object> d = ChartDbIo.map(declared), x = ChartDbIo.map(derived);
                said |= String.valueOf(d.get("name")).equals(String.valueOf(x.get("name")))
                        || Boolean.TRUE.equals(x.get("unique")) && Boolean.TRUE.equals(d.get("unique"))
                        && d.get("fields").equals(x.get("fields"));
            }
            if (!said) indexes.add(derived);
        }
        t.put("indexes", indexes);
        if (entity.getMetaInfo().hasMetaAnnotation("audited")) audit(u, fields, notAudited);

        boolean view = entity.getMetaInfo().hasMetaAnnotation("immutable");
        t.put("color", view ? VIEW_COLOR : DEFAULT_TABLE_COLOR);
        t.put("isView", view);
        String label = comment(entity.getMetaInfo().getMetaAnnotationValue("label"),
                entity.getMetaInfo().getMetaAnnotationValue("desc"));
        if (label != null) t.put("comments", label);
        t.put("order", order);
        return t;
    }

    /**
     * The entity's fields as its class declares their columns: those of what it extends first, the
     * topmost parent's before the next one's, then its own.
     */
    private List<Field> declarationOrder(Entity entity) {
        List<Field> all = fieldsOf(entity);
        List<Entity> chain = new ArrayList<Entity>();
        Entity p = parentOf(entity);
        for (int depth = 0; p != null && depth < 20; depth++) {
            chain.add(0, p);
            p = parentOf(p);
        }
        if (chain.isEmpty()) return all;
        List<Field> ordered = new ArrayList<Field>();
        for (Entity above : chain) {
            ModelComponentItems<Field> own = above.getItems();
            for (int i = 0; own != null && i < own.size(); i++) {
                for (Field f : all) {
                    if (own.get(i) != null && f.getName().equals(own.get(i).getName()) && !ordered.contains(f)) ordered.add(f);
                }
            }
        }
        for (Field f : all) if (!ordered.contains(f)) ordered.add(f);
        return ordered;
    }

    /** The entity whose own lines declare a field: the entity itself, or the one above it that it extends. */
    private Entity declaringEntity(Entity entity, Field f) {
        Entity at = entity;
        for (int depth = 0; at != null && depth < 20; depth++) {
            ModelComponentItems<Field> own = at.getItems();
            for (int i = 0; own != null && i < own.size(); i++) {
                if (own.get(i) != null && own.get(i).getName().equals(f.getName())) return at;
            }
            at = parentOf(at);
        }
        return entity;
    }

    /** The field of an embedded value a column is of, or null. */
    private static String embeddedField(Entity value, String column) {
        for (Field f : fieldsOf(value)) if (column.equals(columnOf(f)) || column.endsWith("_" + Names.snake(f.getName()))) return f.getName();
        return null;
    }

    @SuppressWarnings("unchecked")
    private static List<Field> fieldsOf(Entity entity) {
        return new ArrayList<Field>((java.util.Collection<Field>) (java.util.Collection<?>) entity.getAllFieldListMap().values());
    }

    private void put(Map<String, Map<String, Object>> fields, Map<String, Object> column, Field f, Entity entity) {
        String name = String.valueOf(column.get("name"));
        if (fields.containsKey(name)) {
            warnings.add(entity.getIdentity().getName() + "." + f.getName() + " maps to column " + name
                    + ", which another field already maps; it is drawn once");
            return;
        }
        fields.put(name, column);
    }

    /** {@code -- label | description}, as the DSL line had it. */
    private static String comment(String label, String desc) {
        if (label == null || label.trim().isEmpty()) return desc == null || desc.trim().isEmpty() ? null : desc.trim();
        return desc == null || desc.trim().isEmpty() ? label.trim() : label.trim() + " | " + desc.trim();
    }

    /** The column a value field is stored in, as the generated entity maps it. */
    private static String columnOf(Field f) {
        String declared = f.getAnnotationValue("column", "col", "db");
        if (declared != null && !declared.isEmpty()) return declared;
        String db = f.getDbColumnName();
        return db != null ? db : Names.snake(f.getName());
    }

    private static boolean isKey(Field f) {
        return f.isPrimaryKey() || f.hasAnnotation("id") || f.hasAnnotation("pk");
    }

    /** {@code @sequence} is an identity column; {@code @sequence(SEQUENCE)} (or TABLE) is numbered from outside the column. */
    private static boolean identity(Field f) {
        if (!f.hasAnnotation("sequence")) return false;
        String how = f.getAnnotationValue("sequence");
        return how == null || how.trim().isEmpty() || "identity".equalsIgnoreCase(how.trim())
                || "auto".equalsIgnoreCase(how.trim());
    }

    private static boolean required(Field f) {
        return f.hasAnnotation("notnull", "notblank", "required", "notempty");
    }

    private static boolean unique(Field f) {
        return f.hasAnnotation("unique") && !"false".equals(f.getAnnotationValue("unique"));
    }

    // ---- a column ------------------------------------------------------------------------

    /** The DSL type a field was declared with, as one of {@link SqlTypes}' words. */
    private static String dslType(Field f) {
        BaseFieldType base = f.getTypeInfo().getBaseFieldType();
        if (base == null) return SqlTypes.STRING;
        switch (base) {
            case STRING:
            case STRINGARRAY:
                if (f.hasAnnotation("longtext")) return SqlTypes.LONGTEXT;
                if (f.hasAnnotation("text")) return SqlTypes.TEXT;
                if (f.hasAnnotation("lob")) return SqlTypes.CLOB;
                return SqlTypes.STRING;
            case P_INT:
            case INTEGER:
            case INTEGERARRAY:
            case QUANTITY:
                return SqlTypes.INT;
            case P_LONG:
            case LONG:
                return SqlTypes.LONG;
            case BIGINTEGER:
                return SqlTypes.BIGINTEGER;
            case BIGDECIMAL:
            case MONEY:
                return SqlTypes.DECIMAL;
            case P_FLOAT:
            case FLOAT:
                return SqlTypes.FLOAT;
            case P_DOUBLE:
            case DOUBLE:
                return SqlTypes.DOUBLE;
            case P_BOOLEAN:
            case BOOLEAN:
                return SqlTypes.BOOLEAN;
            case DATE:
            case LocalDate:
                return SqlTypes.DATE;
            case TIME:
            case LocalTime:
                return SqlTypes.TIME;
            case DATETIME:
            case LocalDateTime:
                return SqlTypes.DATETIME;
            case INSTANT:
                return SqlTypes.TIMESTAMP;
            case BYTES:
                return SqlTypes.BLOB;
            default:
                return SqlTypes.STRING;
        }
    }

    /** A column type and its size: the one {@code @columnDef} names, or the one the DSL type stands for. */
    private SqlTypes.Column sqlType(Field f) {
        String declared = unquote(f.getAnnotationValue("columndef"));
        if (declared != null && !declared.trim().isEmpty()) {
            SqlTypes.Column c = SqlTypes.parse(declared);
            String jdbc = unquote(f.getAnnotationValue("jdbctype"));
            if (jdbc != null && jdbc.toUpperCase(java.util.Locale.ROOT).contains("VARCHAR")) {
                // @jdbcType('LONG32VARCHAR') over the definition: the column is the long text Hibernate binds.
                c.id = SqlTypes.canonical(database, SqlTypes.TEXT);
                c.name = displayName(c.id);
                c.length = null;
            } else if ("postgresql".equals(database) && "json".equals(SqlTypes.normalize(c.id)) && !dialect.ofDiagram) {
                // SqlTypes.JSON is jsonb on PostgreSQL - in the generator's DDL, not in the diagram it came from.
                c.id = "jsonb";
                c.name = "jsonb";
            }
            return c;
        }

        String dsl = dslType(f);
        SqlTypes.Column c = new SqlTypes.Column();
        c.id = SqlTypes.canonical(database, dsl);
        c.name = displayName(c.id);
        BaseFieldType base = f.getTypeInfo().getBaseFieldType();
        if (base != null && base.name().endsWith("ARRAY")) {
            // An array is kept as one text through its converter (StringArrayConverter): a VARCHAR(255).
            c.id = SqlTypes.canonical(database, SqlTypes.STRING);
            c.name = displayName(c.id);
            c.length = "255";
            return c;
        }
        if (SqlTypes.STRING.equals(dsl)) {
            int length = f.getLength() > 0 ? f.getLength() : sizeMax(f);
            // JPA's default length where the DSL says none.
            c.length = String.valueOf(length > 0 ? length : 255);
            if (f.hasAnnotation("encrypt")) {
                c.length = String.valueOf(io.elasticore.base.model.pub.rules.base.EncryptRules.columnLength(
                        length > 0 ? length : 255));
            }
        }
        if (SqlTypes.DECIMAL.equals(dsl)) {
            if (f.getTypeInfo().getPrecision() > 0) {
                c.precision = f.getTypeInfo().getPrecision();
                c.scale = Math.max(f.getTypeInfo().getScale(), 0);
            } else {
                // Hibernate's default for a BigDecimal, and the value type's own for an amount.
                c.precision = base == BaseFieldType.MONEY ? 19 : 38;
                c.scale = 2;
            }
        }
        if (SqlTypes.BIGINTEGER.equals(dsl)) {
            c.precision = 38;
            c.scale = 0;
        }
        return c;
    }

    /** The longest text {@code @size(max=200)} lets in, or 0. */
    private static int sizeMax(Field f) {
        Annotation size = f.getAnnotation("size");
        if (size == null || size.getProperties() == null) return 0;
        String max = size.getProperties().getProperty("max");
        try {
            return max == null ? 0 : Integer.parseInt(unquote(max).trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** A type id as ChartDB shows it: the ids of two-word types join the words with an underscore. */
    static String displayName(String id) {
        if ("double_precision".equals(id) || id.startsWith("timestamp_with") || id.startsWith("interval_")
                || "long_raw".equals(id)) {
            return id.replace('_', ' ');
        }
        return id;
    }

    private Map<String, Object> column(Field f, String name, EnumModel en) {
        Map<String, Object> c = new LinkedHashMap<String, Object>();
        c.put("name", name);
        SqlTypes.Column sql = null;
        if (en != null && unquote(f.getAnnotationValue("columndef")) == null) {
            if (customTypes) {
                String type = enumType(en);
                c.put("type", type(type, type));
            } else {
                // No enum type to draw in this database: the column holds the stored code.
                sql = new SqlTypes.Column();
                sql.id = SqlTypes.canonical(database, SqlTypes.STRING);
                sql.name = sql.id;
                sql.length = String.valueOf(storedLength(en));
                c.put("type", type(sql.id, sql.name));
            }
        } else {
            sql = sqlType(f);
            c.put("type", type(sql.id, sql.name));
            // For the dialect: a clob and a text are both PostgreSQL's TEXT, and are not the same elsewhere.
            c.put(Dialect.DSL, dslType(f));
            String jdbc = unquote(f.getAnnotationValue("jdbctype"));
            // @jdbcType('LONG32VARCHAR'): the long text Hibernate binds, a lob elsewhere than on PostgreSQL.
            if (jdbc != null && jdbc.toUpperCase(java.util.Locale.ROOT).contains("VARCHAR")
                    && unquote(f.getAnnotationValue("columndef")) != null) c.put(Dialect.DSL, SqlTypes.CLOB);
        }
        boolean key = isKey(f);
        c.put("primaryKey", key);
        c.put("unique", key || unique(f));
        c.put("nullable", !(key || required(f)));
        if (identity(f)) c.put("increment", true);
        if (sql != null) {
            if (sql.array) c.put("isArray", true);
            if (sql.length != null) c.put("characterMaximumLength", sql.length);
            if (sql.precision != null) {
                c.put("precision", sql.precision);
                if (sql.scale != null) c.put("scale", sql.scale);
            }
        }
        String def = defaultOf(f, en);
        if (def != null) c.put("default", def);
        String label = comment(f.getAnnotationValue("label"), f.getAnnotationValue("desc"));
        if (label != null) c.put("comments", label);
        return c;
    }

    private static Map<String, Object> type(String id, String name) {
        Map<String, Object> t = new LinkedHashMap<String, Object>();
        t.put("id", id);
        t.put("name", name);
        return t;
    }

    /** {@code @default(...)} as the column's DEFAULT clause. */
    private String defaultOf(Field f, EnumModel en) {
        Annotation a = f.getAnnotation("default");
        if (a == null || a.value == null) return null;
        String raw = a.value.trim();
        if (raw.isEmpty()) return null;
        if (en != null) {
            String constant = raw.substring(raw.lastIndexOf('.') + 1);
            String value = enumValue(en, constant);
            return value == null ? null : "'" + value.replace("'", "''") + "'";
        }
        String dsl = dslType(f);
        if ("now".equalsIgnoreCase(raw)) {
            if (SqlTypes.DATE.equals(dsl) || SqlTypes.TIME.equals(dsl) || SqlTypes.DATETIME.equals(dsl)
                    || SqlTypes.TIMESTAMP.equals(dsl)) {
                return "postgresql".equals(database) || "cockroachdb".equals(database) ? "now()" : "CURRENT_TIMESTAMP";
            }
        }
        boolean text = SqlTypes.STRING.equals(dsl) || SqlTypes.TEXT.equals(dsl) || SqlTypes.LONGTEXT.equals(dsl)
                || SqlTypes.CLOB.equals(dsl);
        if (text) return "'" + unquote(raw).replace("'", "''") + "'";
        return unquote(raw);
    }

    /** The number of {@code @min(1, 'message')}. */
    private static String first(String value) {
        if (value == null) return null;
        String v = value.trim();
        int comma = v.indexOf(',');
        if (comma >= 0) v = v.substring(0, comma).trim();
        return v.matches("-?\\d+(\\.\\d+)?") ? v : null;
    }

    /** Every value of an annotation written more than once: {@code @check("a") @check("b")}. */
    private static List<Object> values(Annotation annotation) {
        List<Object> out = new ArrayList<Object>();
        if (annotation == null) return out;
        for (Annotation each : annotation.getSiblings()) {
            String v = unquote(each.value);
            if (v != null && !v.trim().isEmpty()) out.add(v);
        }
        return out;
    }

    static String unquote(String value) {
        if (value == null) return null;
        String v = value.trim();
        if (v.length() >= 2 && (v.charAt(0) == '\'' && v.charAt(v.length() - 1) == '\''
                || v.charAt(0) == '"' && v.charAt(v.length() - 1) == '"')) {
            return v.substring(1, v.length() - 1);
        }
        return v;
    }

    // ---- embedded values ---------------------------------------------------------------

    /** A composite type and one column of it where the database has such types; its columns where it does not. */
    private void embedded(Map<String, Map<String, Object>> fields, Field owner, Entity value, Entity entity) {
        String prefix = owner.getAnnotationValue("embedded.prefix");
        if (prefix == null) {
            String v = owner.getAnnotationValue("embedded");
            if (v != null && !v.isEmpty()) prefix = v;
        }
        if (customTypes) {
            String type = compositeType(value);
            Map<String, Object> c = new LinkedHashMap<String, Object>();
            c.put("name", prefix != null ? prefix : Names.snake(owner.getName()));
            c.put("type", type(type, type));
            c.put("primaryKey", false);
            c.put("unique", false);
            c.put("nullable", !required(owner));
            String label = comment(owner.getAnnotationValue("label"), owner.getAnnotationValue("desc"));
            if (label != null) c.put("comments", label);
            put(fields, c, owner, entity);
            return;
        }
        for (Field f : fieldsOf(value)) {
            if (f.getTypeInfo().isList()) continue;
            EnumModel en = enumOf(f);
            if (!f.getTypeInfo().isBaseType() && en == null) continue;
            String column = prefix != null ? prefix + "_" + Names.snake(f.getName()) : columnOf(f);
            Map<String, Object> c = column(f, column, en);
            if (heldOptionally(value)) c.put("nullable", true);
            c.put("primaryKey", false);
            c.put("unique", unique(f));
            put(fields, c, owner, entity);
        }
    }

    private final Map<Entity, Boolean> optionalHolders = new IdentityHashMap<Entity, Boolean>();

    /**
     * Whether some entity holds the value without {@code !}. The columns are declared once, in the
     * value's class, so one optional holder leaves them nullable in every table that has them.
     */
    private boolean heldOptionally(Entity value) {
        Boolean known = optionalHolders.get(value);
        if (known != null) return known;
        boolean optional = false;
        String name = value.getIdentity().getName();
        for (Entity holder : unitOf.keySet()) {
            for (Field f : fieldsOf(holder)) {
                if (f.getTypeInfo().isBaseType() || f.getTypeInfo().isList()) continue;
                if (!name.equals(f.getTypeInfo().getBaseTypeName())) continue;
                if (!required(f) || holder.getMetaInfo().hasMetaAnnotation("embeddable") && heldOptionallyGuarded(holder, value)) {
                    optional = true;
                }
            }
        }
        optionalHolders.put(value, optional);
        return optional;
    }

    /** A value inside an optionally held value is optional too; a value that holds itself is not followed. */
    private boolean heldOptionallyGuarded(Entity holder, Entity value) {
        return holder != value && heldOptionally(holder);
    }

    private String compositeType(Entity value) {
        String name = Names.snake(value.getIdentity().getName());
        if (types.containsKey(name)) return name;
        Map<String, Object> t = new LinkedHashMap<String, Object>();
        t.put("name", name);
        t.put("kind", "composite");
        List<Object> fields = new ArrayList<Object>();
        for (Field f : fieldsOf(value)) {
            if (f.getTypeInfo().isList()) continue;
            EnumModel en = enumOf(f);
            if (!f.getTypeInfo().isBaseType() && en == null) continue;
            Map<String, Object> each = new LinkedHashMap<String, Object>();
            each.put("field", columnOf(f));
            each.put("type", en != null ? enumType(en) : sqlType(f).sql());
            fields.add(each);
        }
        t.put("fields", fields);
        types.put(name, t);
        dslNames.put(name, value.getIdentity().getName());
        return name;
    }

    // ---- enumerations -----------------------------------------------------------------

    private String enumType(EnumModel en) {
        String name = Names.snake(en.getIdentity().getName());
        if (types.containsKey(name)) return name;
        Map<String, Object> t = new LinkedHashMap<String, Object>();
        t.put("name", name);
        t.put("kind", "enum");
        t.put("values", new ArrayList<Object>(enumValues(en)));
        types.put(name, t);
        dslNames.put(name, en.getIdentity().getName());
        return name;
    }

    /** What the column stores for each constant: the {@code @db} field's value, or the constant's name. */
    private static List<String> enumValues(EnumModel en) {
        List<String> out = new ArrayList<String>();
        int stored = storedIndex(en);
        if (en.getEnumConstantItems() == null) return out;
        for (EnumConstant c : en.getEnumConstantItems().getItemList()) {
            out.add(valueOf(c, stored));
        }
        return out;
    }

    /**
     * The length of an enumeration's column: that of the field {@code @db} names (code: string(2) is
     * VARCHAR(2)), and the JPA default where the constant's name is stored.
     */
    private static int storedLength(EnumModel en) {
        int stored = storedIndex(en);
        if (stored < 0) return 255;
        int i = 0;
        for (Object o : en.getAllFieldListMap().values()) {
            if (i++ == stored) {
                int length = ((Field) o).getLength();
                if (length > 0) return length;
            }
        }
        int longest = 1;
        for (String v : enumValues(en)) longest = Math.max(longest, v.length());
        return longest;
    }

    private static String enumValue(EnumModel en, String constant) {
        int stored = storedIndex(en);
        if (en.getEnumConstantItems() == null) return null;
        for (EnumConstant c : en.getEnumConstantItems().getItemList()) {
            if (c.getIdentity().getName().equals(constant)) return valueOf(c, stored);
        }
        return null;
    }

    private static String valueOf(EnumConstant c, int stored) {
        List<EnumConstant.ConstructParam> params = c.getConstructParamList();
        if (stored >= 0 && params != null && stored < params.size() && params.get(stored).getName() != null) {
            return unquote(params.get(stored).getName());
        }
        return c.getIdentity().getName();
    }

    /** The position of the field {@code @db(field)} or {@code @code} names, or -1 where the name is stored. */
    private static int storedIndex(EnumModel en) {
        if (en.getItems() == null) return -1;
        String db = en.getMetaInfo().getMetaAnnotationValue("db");
        int i = 0;
        for (Object o : en.getAllFieldListMap().values()) {
            Field f = (Field) o;
            if (db != null ? f.getName().equals(db) : f.hasAnnotation("code")) return i;
            i++;
        }
        return -1;
    }

    private EnumModel enumOf(Field f) {
        if (f.getTypeInfo().isBaseType() || f.getTypeInfo().isList()) return null;
        return ctx.findModelComponent(f.getTypeInfo().getBaseTypeName(), EnumModel.class);
    }

    private Entity entityOf(Field f) {
        if (f.getTypeInfo().isBaseType()) return null;
        String name = f.getTypeInfo().isList() ? f.getTypeInfo().getTypeParameterName() : f.getTypeInfo().getBaseTypeName();
        return name == null ? null : ctx.findModelComponent(name, Entity.class);
    }

    // ---- relationships -------------------------------------------------------------------

    private static List<Field> keysOf(Entity target) {
        List<Field> keys = new ArrayList<Field>();
        for (Field k : fieldsOf(target)) if (isKey(k) && k.getTypeInfo().isBaseType()) keys.add(k);
        return keys;
    }

    /** A to-one reference: its join column as a field of this table, and the relationship on it. */
    private void reference(Unit u, Map<String, Map<String, Object>> fields, Field f, Entity target, List<Field> all) {
        if (f.hasAnnotation("onetomany") || f.hasAnnotation("manytomany")) return;
        Annotation oneToOne = f.getAnnotation("onetoone");
        // @OneToOne(mappedBy=...) is the inverse side in the 3.x JPA code: the pair has the other side's column only.
        if (oneToOne != null && !v2 && oneToOne.getProperties() != null
                && oneToOne.getProperties().getProperty("mappedBy") != null) {
            return;
        }
        Unit to = unitOf.get(target);
        List<Field> keys = keysOf(target);
        if (keys.isEmpty()) return;

        String declared = f.getAnnotationValue("column", "col", "db");
        String joinBy = f.getAnnotationValue("joinby", "joinfield");
        Field idField = keys.size() == 1 ? idFieldOf(f, keys.get(0), all) : null;
        boolean shortColumns = "short".equalsIgnoreCase(String.valueOf(u.model.getConfig("referenceColumn")).trim());
        List<String> from = new ArrayList<String>();
        if (declared != null && !declared.isEmpty() && keys.size() == 1) {
            from.add(declared);
        } else if (joinBy != null && !joinBy.isEmpty()) {
            for (Field other : all) if (other.getName().equals(joinBy)) from.add(columnOf(other));
        } else if (idField != null) {
            from.add(columnOf(idField));
        } else if (shortColumns && keys.size() == 1 && heldById(u, f, target)) {
            // config referenceColumn: short - customer_id rather than customer_customer_id
            from.add(Names.snake(idName(f, keys.get(0))));
        } else {
            // JPA's own default: the field's name and the key's column.
            for (Field k : keys) from.add(Names.snake(f.getName()) + "_" + k.getDbColumnName());
        }
        if (from.size() != keys.size()) return;

        boolean one = oneToOne != null;
        List<String> referenced = new ArrayList<String>();
        for (int i = 0; i < keys.size(); i++) {
            Field key = keys.get(i);
            referenced.add(columnOf(key));
            if (!fields.containsKey(from.get(i))) {
                // The join column: the key's type, never its sequence or its default.
                Map<String, Object> c = new LinkedHashMap<String, Object>();
                c.put("name", from.get(i));
                SqlTypes.Column sql = sqlType(key);
                serialToInteger(sql);
                c.put("type", type(sql.id, sql.name));
                boolean pk = isKey(f);
                c.put("primaryKey", pk);
                c.put("unique", pk || one || unique(f));
                c.put("nullable", !(pk || required(f)));
                if (sql.length != null) c.put("characterMaximumLength", sql.length);
                if (sql.precision != null) {
                    c.put("precision", sql.precision);
                    if (sql.scale != null) c.put("scale", sql.scale);
                }
                String label = comment(f.getAnnotationValue("label"), f.getAnnotationValue("desc"));
                if (label != null) c.put("comments", label);
                fields.put(from.get(i), c);
            }
        }
        // The rows of a TABLE_PER_CLASS root are in its subclasses' tables: a column, and no key to one table.
        if (to != null && to.key != null && isTable(target)) foreignKey(u, f.getName(), from, to, referenced, one);
    }

    /**
     * A foreign key as the diagram's relationships, one a column, under the name the DDL gives the key
     * (fk_{table}_{field}). As ChartDB reads a relationship: of many to one the source holds the key,
     * of one to one the target does.
     */
    private void foreignKey(Unit holder, String field, List<String> columns, Unit to, List<String> referenced,
                            boolean one) {
        foreignKey(holder.key, schema(holder), field, columns, to.key, schema(to), referenced, one);
    }

    private void foreignKey(String holderKey, String holderSchema, String field, List<String> columns, String toKey,
                            String toSchema, List<String> referenced, boolean one) {
        String name = io.elasticore.base.model.pub.rules.schema.Table.constraintName("fk_", holderKey,
                Names.snake(field));
        for (int i = 0; i < columns.size(); i++) {
            Map<String, Object> r = new LinkedHashMap<String, Object>();
            r.put("name", name);
            String sourceSchema = one ? toSchema : holderSchema;
            String targetSchema = one ? holderSchema : toSchema;
            if (sourceSchema != null) r.put("sourceSchema", sourceSchema);
            r.put("sourceTable", one ? toKey : holderKey);
            if (targetSchema != null) r.put("targetSchema", targetSchema);
            r.put("targetTable", one ? holderKey : toKey);
            r.put("sourceField", one ? referenced.get(i) : columns.get(i));
            r.put("targetField", one ? columns.get(i) : referenced.get(i));
            r.put("sourceCardinality", one ? "one" : "many");
            r.put("targetCardinality", "one");
            relationships.add(r);
        }
    }

    /**
     * Whether the rule engine holds this reference by the other entity's id (IdReferences): a
     * reference to another aggregate's root, which is what {@code referenceColumn: short} renames.
     * A member's reference to its own root, or into an aggregate, stays an object with JPA's column.
     */
    private static boolean heldById(Unit u, Field f, Entity target) {
        if (f.hasAnnotation("cascade") || f.hasAnnotation("embedded") || f.hasAnnotation("joinby")
                || f.hasAnnotation("joinfield") || f.hasAnnotation("objectref")) return false;
        String targetName = target.getIdentity().getName();
        if (aggregateOf(targetName, u.model) != null) return false;
        String own = u.entity.getIdentity().getName();
        String ownRoot = aggregateOf(own, u.model);
        return !targetName.equals(ownRoot == null ? own : ownRoot);
    }

    /** The aggregate an entity is a member of, or null for a root - asked of the rule engine, which decides it. */
    private static String aggregateOf(String name, ECoreModel model) {
        try {
            java.lang.reflect.Method m = io.elasticore.base.model.pub.rules.verify.SpecFactory.class
                    .getDeclaredMethod("aggregateOfModel", String.class, ECoreModel.class);
            m.setAccessible(true);
            return (String) m.invoke(null, name, model);
        } catch (Exception e) {
            return null;
        }
    }

    /** A join column on a serial key is the integer the key is, not another sequence. */
    private static void serialToInteger(SqlTypes.Column sql) {
        String id = SqlTypes.normalize(sql.id);
        String plain = "serial".equals(id) ? "int" : "bigserial".equals(id) ? "bigint"
                : "smallserial".equals(id) ? "smallint" : null;
        if (plain != null) {
            sql.id = plain;
            sql.name = plain;
        }
    }

    private static String idName(Field ref, Field targetKey) {
        String key = targetKey.getName();
        return key.startsWith(ref.getName())
                ? key
                : ref.getName() + Character.toUpperCase(key.charAt(0)) + key.substring(1);
    }

    /** The field that holds the reference by its identity - item's itemId - if the entity has one. */
    private static Field idFieldOf(Field ref, Field targetKey, List<Field> all) {
        String idName = idName(ref, targetKey);
        for (Field f : all) {
            if (f.getName().equals(idName) && f.getTypeInfo().isBaseType()) return f;
        }
        return null;
    }

    /** {@code @fk(Target)} or {@code @fk(Target.field)} on a value field: a relationship without a JPA association. */
    private void foreignKey(Unit u, Field f) {
        Annotation fk = f.getAnnotation("fk");
        if (fk == null) fk = f.getAnnotation("foreignkey");
        if (fk == null || fk.value == null) return;
        String spec = fk.value.split(",")[0].trim();
        String targetName = spec.indexOf('.') >= 0 ? spec.substring(0, spec.indexOf('.')) : spec;
        String fieldName = spec.indexOf('.') >= 0 ? spec.substring(spec.indexOf('.') + 1) : null;
        Entity target = ctx.findModelComponent(targetName, Entity.class);
        Unit to = target == null ? null : unitOf.get(target);
        if (to == null || to.key == null) return;
        Field targetField = null;
        for (Field k : fieldsOf(target)) {
            if (fieldName != null ? k.getName().equals(fieldName) : isKey(k)) {
                targetField = k;
                break;
            }
        }
        if (targetField == null || !targetField.getTypeInfo().isBaseType()) return;
        int keys = 0;
        for (Field k : fieldsOf(u.entity)) if (isKey(k)) keys++;
        boolean one = unique(f) || isKey(f) && keys == 1;
        foreignKey(u, f.getName(), java.util.Collections.singletonList(columnOf(f)), to,
                java.util.Collections.singletonList(columnOf(targetField)), one);
    }

    /** {@code List<Target> @ManyToMany}: a many-to-many line between the two keys. The join table is JPA's. */
    private void manyToMany(Unit u, Field f, List<Field> all) {
        if (!f.hasAnnotation("manytomany")) return;
        Annotation a = f.getAnnotation("manytomany");
        if (a.getProperties() != null && a.getProperties().getProperty("mappedBy") != null) return;
        Entity target = entityOf(f);
        Unit to = target == null ? null : unitOf.get(target);
        if (to == null || to.key == null) return;
        List<Field> own = new ArrayList<Field>();
        for (Field k : all) if (isKey(k) && k.getTypeInfo().isBaseType()) own.add(k);
        List<Field> other = keysOf(target);
        if (own.isEmpty() || other.isEmpty()) return;
        // {owner's table}_{property}, the owner's key as {entity}_{key} and the other's as {property}_{key}.
        String name = table(u) + "_" + Names.snake(f.getName());
        String key = Names.key(schema(u), name);
        String ownerName = Names.snake(u.entity.getIdentity().getName());
        Map<String, Map<String, Object>> fields = new LinkedHashMap<String, Map<String, Object>>();
        List<String> ownColumns = new ArrayList<String>(), ownKeys = new ArrayList<String>();
        for (Field k : own) {
            Map<String, Object> c = keyCopy(k, ownerName + "_" + columnOf(k));
            fields.put(String.valueOf(c.get("name")), c);
            ownColumns.add(String.valueOf(c.get("name")));
            ownKeys.add(columnOf(k));
        }
        List<String> otherColumns = new ArrayList<String>(), otherKeys = new ArrayList<String>();
        for (Field k : other) {
            Map<String, Object> c = keyCopy(k, Names.snake(f.getName()) + "_" + columnOf(k));
            fields.put(String.valueOf(c.get("name")), c);
            otherColumns.add(String.valueOf(c.get("name")));
            otherKeys.add(columnOf(k));
        }
        derived(u.domain, name, schema(u), fields, new ArrayList<Object>());
        foreignKey(key, schema(u), u.entity.getIdentity().getName(), ownColumns, u.key, schema(u), ownKeys, false);
        foreignKey(key, schema(u), f.getName(), otherColumns, to.key, schema(to), otherKeys, false);
    }

    // ---- tables no entity stands for ----------------------------------------------------------

    /** domain -> the tables the generated code makes beside the entities': join, audit and outbox tables. */
    private final List<Object[]> derivedTables = new ArrayList<Object[]>();

    private void derived(String domain, String name, String schema, Map<String, Map<String, Object>> fields,
                         List<Object> indexes) {
        Map<String, Object> t = new LinkedHashMap<String, Object>();
        t.put("name", name);
        if (schema != null) t.put("schema", schema);
        t.put("x", 0);
        t.put("y", 0);
        t.put("fields", new ArrayList<Object>(fields.values()));
        t.put("indexes", indexes);
        t.put("color", DEFAULT_TABLE_COLOR);
        t.put("isView", false);
        derivedTables.add(new Object[]{domain, t});
    }

    /** A column that holds another table's key: its type, never its sequence, NOT NULL. */
    private Map<String, Object> keyCopy(Field key, String name) {
        Map<String, Object> c = column(key, name, null);
        c.put("primaryKey", false);
        c.put("unique", false);
        c.put("nullable", false);
        c.remove("increment");
        c.remove("default");
        c.remove("check");
        c.remove("comments");
        return c;
    }

    private Map<String, Object> plain(String name, String typeId, String length, boolean nullable, boolean key) {
        Map<String, Object> c = new LinkedHashMap<String, Object>();
        c.put("name", name);
        c.put("type", type(typeId, displayName(typeId)));
        c.put("primaryKey", key);
        c.put("unique", key);
        c.put("nullable", nullable);
        if (length != null) c.put("characterMaximumLength", length);
        return c;
    }

    private static Map<String, Object> index(String prefix, String table, String column, boolean unique) {
        Map<String, Object> ix = new LinkedHashMap<String, Object>();
        ix.put("name", io.elasticore.base.model.pub.rules.schema.Table.constraintName(prefix, table, column));
        ix.put("unique", unique);
        List<Object> names = new ArrayList<Object>();
        names.add(column);
        ix.put("fields", names);
        return ix;
    }

    /** An {@code @encrypt} field searched by equality: its blind index, the column the search compares. */
    private void blindIndex(Map<String, Map<String, Object>> fields, List<Object> indexes, Field f, String column,
                            String table) {
        String condition = io.elasticore.base.model.pub.rules.base.EncryptRules.searchCondition(f);
        if (condition == null || !io.elasticore.base.model.pub.rules.base.EncryptRules.equality(condition)) return;
        String name = column + "_bidx";
        if (fields.containsKey(name)) return;
        blindIndexes.add(name);
        fields.put(name, plain(name, SqlTypes.canonical(database, SqlTypes.STRING),
                String.valueOf(io.elasticore.base.model.pub.rules.base.EncryptRules.INDEX_LENGTH), true, false));
        indexes.add(index("ix_", table, name, false));
    }

    private boolean revisions;
    /** The blind index columns of the table being read: fields the model adds after the entity's own. */
    private final List<String> blindIndexes = new ArrayList<String>();

    /**
     * Envers' audit table of an {@code @audited} entity: the revision and its type, the key, and every
     * audited column, nullable - a revision of a deleted row holds the key alone.
     */
    private void audit(Unit u, Map<String, Map<String, Object>> columns, java.util.Set<String> notAudited) {
        // @notaudited leaves a relation's column out where the entity carries Envers' @NotAudited: the
        // Java entities do; with the mapping in orm.xml, and in Kotlin, the column is audited as the rest.
        boolean xml = kotlin || "xml".equalsIgnoreCase(String.valueOf(u.model.getConfig("mapping")).trim());
        String name = table(u) + auditSuffix;
        Map<String, Map<String, Object>> fields = new LinkedHashMap<String, Map<String, Object>>();
        fields.put("rev", plain("rev", SqlTypes.canonical(database, SqlTypes.INT), null, false, true));
        fields.get("rev").put("unique", false);
        fields.put("revtype", plain("revtype", "smallint", null, true, false));
        // The key, the audited columns as the table has them, then those of the relations marked.
        for (int pass = 0; pass < 3; pass++) {
            for (Map<String, Object> column : columns.values()) {
                boolean key = Boolean.TRUE.equals(column.get("primaryKey"));
                boolean marked = !key && notAudited.contains(String.valueOf(column.get("name")));
                if (marked && !xml) continue;
                if ((key ? 0 : marked ? 2 : 1) != pass) continue;
                Map<String, Object> c = new LinkedHashMap<String, Object>(column);
                c.put("unique", false);
                c.put("nullable", !key);
                c.remove("increment");
                c.remove("default");
                c.remove("check");
                fields.put(String.valueOf(c.get("name")), c);
            }
        }
        derived(u.domain, name, schema(u), fields, new ArrayList<Object>());
        revisions = true;
        foreignKey(Names.key(schema(u), name), schema(u), "rev", java.util.Collections.singletonList("rev"),
                "revinfo", null, java.util.Collections.singletonList("rev"), false);
    }

    /** Envers' revision table, one for the project. */
    private void revisionTable() {
        Map<String, Map<String, Object>> fields = new LinkedHashMap<String, Map<String, Object>>();
        fields.put("rev", plain("rev", SqlTypes.canonical(database, SqlTypes.INT), null, false, true));
        fields.get("rev").put(Dialect.NATIVE_KEY, true);
        fields.put("revtstmp", plain("revtstmp", SqlTypes.canonical(database, SqlTypes.LONG), null, false, false));
        derived(null, "revinfo", null, fields, new ArrayList<Object>());
    }

    /**
     * The transactional outbox of a domain whose roots declare events (outbox: true, ddd and hexagonal):
     * {prefix}outbox, the columns the generated outbox entity has and the index its relay reads by.
     */
    private void outbox(Unit m) {
        if (!"true".equalsIgnoreCase(String.valueOf(m.model.getConfig("outbox")).trim()) || !domainModel(m.model)) return;
        boolean events = false;
        ModelComponentItems<Entity> items = m.model.getEntityModels() == null ? null : m.model.getEntityModels().getItems();
        for (int i = 0; items != null && i < items.size(); i++) {
            events |= items.get(i) != null && items.get(i).getMetaInfo().hasMetaAnnotation("event");
        }
        if (!events) return;
        String prefix = m.model.getConfig("table.prefix");
        String name = prefix != null && !prefix.trim().isEmpty() ? prefix.trim() + "outbox" : Names.snake(m.domain) + "_outbox";
        String varchar = SqlTypes.canonical(database, SqlTypes.STRING);
        String instant = SqlTypes.canonical(database, SqlTypes.TIMESTAMP);
        Map<String, Map<String, Object>> fields = new LinkedHashMap<String, Map<String, Object>>();
        fields.put("id", plain("id", SqlTypes.canonical(database, SqlTypes.LONG), null, false, true));
        fields.get("id").put("increment", true);
        fields.put("aggregate_type", plain("aggregate_type", varchar, "100", false, false));
        fields.put("aggregate_id", plain("aggregate_id", varchar, "200", true, false));
        fields.put("event_type", plain("event_type", varchar, "300", false, false));
        fields.put("payload", plain("payload", varchar, "1000000", false, false));
        fields.put("occurred_on", plain("occurred_on", instant, null, true, false));
        fields.put("recorded_at", plain("recorded_at", instant, null, false, false));
        fields.put("published_at", plain("published_at", instant, null, true, false));
        fields.put("attempts", plain("attempts", SqlTypes.canonical(database, SqlTypes.INT), null, false, false));
        fields.put("last_error", plain("last_error", varchar, "500", true, false));
        Map<String, Object> pending = new LinkedHashMap<String, Object>();
        pending.put("name", io.elasticore.base.model.pub.rules.schema.Table.constraintName("ix_", name, "pending"));
        pending.put("unique", false);
        List<Object> by = new ArrayList<Object>();
        by.add("published_at");
        by.add("id");
        pending.put("fields", by);
        List<Object> indexes = new ArrayList<Object>();
        indexes.add(pending);
        derived(m.domain, name, null, fields, indexes);
    }

    /** Whether a domain is generated as a domain model: the project's architecture, or the bundle its env.yml names. */
    private boolean domainModel(ECoreModel model) {
        if ("ddd".equals(architecture) || "hexagonal".equals(architecture)) return true;
        String rules = String.valueOf(model.getConfig("publisher.rules"));
        return rules.contains("ddd") || rules.contains("hexagonal");
    }

    /** Envers' audit_table_suffix, which the application's settings may change. */
    private String auditSuffix = "_aud";

    private void relationship(String source, String sourceField, String target, String targetField,
                              String sourceCardinality, String targetCardinality, String sourceSchema,
                              String targetSchema) {
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        String table = source.substring(source.lastIndexOf('.') + 1);
        r.put("name", "fk_" + table + "_" + sourceField);
        if (sourceSchema != null) r.put("sourceSchema", sourceSchema);
        r.put("sourceTable", source);
        if (targetSchema != null) r.put("targetSchema", targetSchema);
        r.put("targetTable", target);
        r.put("sourceField", sourceField);
        r.put("targetField", targetField);
        r.put("sourceCardinality", sourceCardinality);
        r.put("targetCardinality", targetCardinality);
        relationships.add(r);
    }

    // ---- indexes ---------------------------------------------------------------------------

    /** {@code @Index(name="..", columnList="a,b", unique="true")} on the entity, each as the diagram's index. */
    private List<Object> indexes(Entity entity, Map<String, Map<String, Object>> fields) {
        List<Object> out = new ArrayList<Object>();
        Annotation index = entity.getMetaInfo().getMetaAnnotation("Index", "idx");
        if (index == null) return out;
        for (Annotation each : index.getSiblings()) {
            Properties p = each.getProperties();
            if (p == null) continue;
            String columns = unquote(p.getProperty("columnList"));
            if (columns == null || columns.trim().isEmpty()) continue;
            List<Object> names = new ArrayList<Object>();
            for (String c : columns.split(",")) {
                // A column list may say a direction after the name.
                String col = c.trim().split("\\s+")[0];
                if (col.isEmpty()) continue;
                if (fields.containsKey(col)) {
                    names.add(col);
                } else {
                    warnings.add(entity.getIdentity().getName() + ": @Index " + unquote(p.getProperty("name"))
                            + " names column " + col + ", which the entity does not map");
                }
            }
            Map<String, Object> ix = new LinkedHashMap<String, Object>();
            String name = unquote(p.getProperty("name"));
            ix.put("name", name == null ? "" : name);
            ix.put("unique", "true".equals(unquote(p.getProperty("unique"))));
            ix.put("fields", names);
            out.add(ix);
        }
        return out;
    }
}
