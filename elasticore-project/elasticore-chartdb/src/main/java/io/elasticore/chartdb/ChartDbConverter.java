package io.elasticore.chartdb;

import java.io.File;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;

/**
 * ChartDB diagrams and blueprints, in both directions.
 *
 * <pre>
 * to-yaml  --json=shop.chartdb.json --blueprint=src/main/resources/blueprint --domain=shop --package=com.acme.shop
 *          [--expose=20] [--force=true]
 * to-yaml  --json=shop.chartdb.json --base=src/main/resources/blueprint [--dryRun=true]
 * to-json  --blueprint=src/main/resources/blueprint --json=shop.chartdb.json [--base=shop.chartdb.json]
 *          [--database=postgresql] [--name=Shop]
 *          [--architecture=hexagonal]
 * sync     --json=shop.chartdb.json --blueprint=src/main/resources/blueprint [--architecture=hexagonal] [--dryRun=true]
 * verify   --json=shop.chartdb.json [--work=build/chartdb-verify]
 * </pre>
 *
 * {@code to-yaml} writes {@code <blueprint>/<domain>/env.yml} and {@code model/*.yml}; {@code to-json}
 * reads a blueprint and writes the JSON ChartDB imports. Neither writes what only the other side has,
 * and nothing is kept beside either: given the other side's file there is ({@code --base}), each changes in
 * it only what was added, removed or changed - to-yaml the lines that declare it ({@link Sync}; {@code sync}
 * is the same), to-json the elements ({@link JsonMerge}). {@code verify} does to-yaml, then to-json back
 * into the diagram, and says what the round trip changed.
 */
public final class ChartDbConverter {

    /** What a conversion did, for the caller to print or to assert on. */
    public static final class Result {
        /** Problems with the input: it was converted, without the part named. */
        public final List<String> warnings = new ArrayList<String>();
        /** Decisions the writer took that the reader of the result should know. */
        public final List<String> notes = new ArrayList<String>();
        /** What the generator's loader said about the DSL. Empty for a blueprint it accepts. */
        public final List<String> dslMessages = new ArrayList<String>();
        /** to-yaml: what the diagram has that the blueprint does not carry - ChartDB's alone, by kind. */
        public final Map<String, List<String>> notCarried = new TreeMap<String, List<String>>();
        /** Differences between the diagram and the round trip of it. Empty when nothing was lost. */
        public final List<String> lost = new ArrayList<String>();
        public final List<String> written = new ArrayList<String>();
        /** sync, to-yaml --base: the lines of the blueprint changed; to-json --base: what was changed in the file. */
        public final List<String> applied = new ArrayList<String>();
        /** sync: what the diagram changed that no line was changed for, and why. */
        public final List<String> notApplied = new ArrayList<String>();
        /** sync: what the blueprint and the diagram differ in afterwards: '-' the blueprint's, '+' the diagram's. */
        public final List<String> differs = new ArrayList<String>();
        public int tables, relationships, customTypes;

        void print(PrintStream out) {
            out.println("[chartdb] " + tables + " table(s), " + relationships + " relationship(s), "
                    + customTypes + " custom type(s)");
            for (String f : written) out.println("[chartdb] wrote " + f);
            for (String a : applied) out.println("[chartdb] applied      " + a);
            for (String n : notApplied) out.println("[chartdb] NOT APPLIED  " + n);
            for (String d : differs) out.println("[chartdb] DIFFERS      " + d);
            for (String w : warnings) out.println("[chartdb] WARN  " + w);
            for (String n : notes) out.println("[chartdb] note  " + n);
            for (String m : dslMessages) out.println("[chartdb] DSL   " + m);
            if (!notCarried.isEmpty()) {
                out.println("[chartdb] not carried into the blueprint (the diagram's alone; to-json --base keeps it):");
                for (Map.Entry<String, List<String>> e : notCarried.entrySet()) {
                    List<String> where = e.getValue();
                    StringBuilder b = new StringBuilder();
                    for (int i = 0; i < Math.min(3, where.size()); i++) b.append(i > 0 ? ", " : "").append(where.get(i));
                    if (where.size() > 3) b.append(", ...");
                    out.println("[chartdb]   " + e.getKey() + " x" + where.size() + "  (" + b + ")");
                }
            }
            for (String l : lost) out.println("[chartdb] LOST  " + l);
        }
    }

    private ChartDbConverter() {
    }

    public static void main(String[] args) throws IOException {
        Map<String, String> options = new LinkedHashMap<String, String>();
        String command = null;
        for (String a : args) {
            if (a.startsWith("--") && a.indexOf('=') > 0) {
                options.put(a.substring(2, a.indexOf('=')), a.substring(a.indexOf('=') + 1));
            } else if (command == null) {
                command = a;
            }
        }
        PrintStream out = new PrintStream(System.out, true, "UTF-8");
        defaults(command, options);
        Result result;
        if ("to-yaml".equals(command) && options.containsKey("json") && options.containsKey("base")) {
            // Into a blueprint there is: only what the diagram changed, line by line.
            result = sync(new File(options.get("json")), new File(options.get("base")), Drawing.of(options),
                    "true".equals(options.get("dryRun")));
        } else if ("to-yaml".equals(command) && options.containsKey("json") && options.containsKey("blueprint")) {
            DslWriter.Options o = new DslWriter.Options();
            if (options.containsKey("domain")) o.domain = options.get("domain");
            o.basePackage = options.get("package");
            if (options.containsKey("expose")) o.expose = Integer.valueOf(options.get("expose"));
            result = toYaml(new File(options.get("json")), new File(options.get("blueprint")), o,
                    "true".equals(options.get("force")));
        } else if ("to-json".equals(command) && options.containsKey("json") && options.containsKey("blueprint")) {
            result = toDiagram(new File(options.get("blueprint")), new File(options.get("json")), options.get("name"),
                    Drawing.of(options), options.containsKey("base") ? new File(options.get("base")) : null);
        } else if ("sync".equals(command) && options.containsKey("json") && options.containsKey("blueprint")) {
            result = sync(new File(options.get("json")), new File(options.get("blueprint")), Drawing.of(options),
                    "true".equals(options.get("dryRun")));
        } else if ("verify".equals(command) && options.containsKey("json")) {
            result = verify(new File(options.get("json")),
                    new File(options.containsKey("work") ? options.get("work") : "build/chartdb-verify"));
            out.println(result.lost.isEmpty()
                    ? "[chartdb] round trip: the diagram came back as it went in"
                    : "[chartdb] round trip: " + result.lost.size() + " difference(s)");
        } else {
            out.println("usage: to-yaml --json=<diagram.json> --blueprint=<dir> [--domain=erd] [--package=com.acme.erd]"
                    + " [--expose=20] [--force=true]\n"
                    + "       to-yaml --json=<diagram.json> --base=<blueprint dir> [the options to-json was given]"
                    + " [--dryRun=true]\n"
                    + "       to-json --blueprint=<dir> [--json=<diagram.json>] [--base[=<diagram.json>]]"
                    + " [--database=postgresql|h2|oracle|sqlserver] [--name=...]\n"
                    + "               [--architecture=layered|ddd|hexagonal[/kotlin]] [--output=v2] [--comments=false|true|all]"
                    + " [--defaults=true] [--oracleVersion=23]\n"
                    + "       sync    --json=<diagram.json> --blueprint=<dir> [the options to-json was given]"
                    + " [--dryRun=true]\n"
                    + "       verify  --json=<diagram.json> [--work=<dir>]");
            System.exit(2);
            return;
        }
        result.print(out);
        if (!result.lost.isEmpty() || !result.differs.isEmpty() || !result.dslMessages.isEmpty()) System.exit(1);
    }

    /**
     * The diagram file, where none is given, is the project's docs/&lt;domain&gt;.chartdb.json - the domains
     * the blueprint has, joined by '-' - beside the blueprint's src/main/resources/blueprint (or beside the
     * blueprint directory). to-json's --base with no value is that file, or the --json given.
     */
    static void defaults(String command, Map<String, String> options) {
        String blueprint = options.containsKey("blueprint") ? options.get("blueprint")
                : "to-yaml".equals(command) ? emptyToNull(options.get("base")) : null;
        if (!options.containsKey("json") && blueprint != null && !"verify".equals(command)) {
            boolean fresh = "to-yaml".equals(command) && !options.containsKey("base");
            options.put("json", defaultJson(new File(blueprint), fresh ? options.get("domain") : null).getPath());
        }
        if ("to-json".equals(command) && options.containsKey("base") && emptyToNull(options.get("base")) == null
                || "true".equals(options.get("base")) && "to-json".equals(command)) {
            // The diagram file itself - unless there is none yet: then it is drawn anew.
            if (options.containsKey("json") && new File(options.get("json")).isFile()) options.put("base", options.get("json"));
            else options.remove("base");
        }
    }

    private static String emptyToNull(String s) {
        return s == null || s.trim().isEmpty() || "true".equals(s.trim()) ? null : s;
    }

    /** docs/&lt;domain&gt;.chartdb.json of the project a blueprint is of. */
    static File defaultJson(File blueprintRoot, String domain) {
        File root = blueprintRoot.getAbsoluteFile();
        String path = root.getPath().replace('\\', '/');
        File project = path.endsWith("src/main/resources/blueprint")
                ? root.getParentFile().getParentFile().getParentFile().getParentFile() : root.getParentFile();
        String name = domain;
        if (name == null || name.trim().isEmpty()) {
            List<String> domains = new ArrayList<String>();
            File[] dirs = root.listFiles();
            if (dirs != null) {
                java.util.Arrays.sort(dirs);
                for (File d : dirs) if (new File(d, "env.yml").isFile()) domains.add(d.getName());
            }
            StringBuilder b = new StringBuilder();
            for (String d : domains) b.append(b.length() > 0 ? "-" : "").append(d);
            name = b.length() > 0 ? b.toString() : "erd";
        }
        return new File(new File(project, "docs"), name + ".chartdb.json");
    }

    // ---- diagram -> blueprint ---------------------------------------------------------------

    /**
     * Writes the blueprint of a diagram.
     *
     * @param blueprintRoot the directory that holds one directory per domain
     * @param force         write over a domain that is already there
     */
    public static Result toYaml(File json, File blueprintRoot, DslWriter.Options options, boolean force)
            throws IOException {
        Result result = new Result();
        Map<String, Object> file = Json.parseObject(read(json));
        Map<String, Object> named = ChartDbIo.named(file, result.warnings);
        if (!options.domain.matches("[A-Za-z][A-Za-z0-9-]*")) {
            throw new IllegalArgumentException("domain '" + options.domain + "' - letters, digits and hyphens, starting"
                    + " with a letter");
        }

        DslWriter writer = new DslWriter(named, options);
        writer.write();
        result.notes.addAll(writer.notes);

        File domainDir = new File(blueprintRoot, options.domain);
        if (new File(domainDir, "env.yml").isFile() && !force) {
            throw new IllegalStateException(domainDir + " already holds a domain. Pass --force=true to write over"
                    + " what this converter wrote there before; files of your own are left alone.");
        }
        // A model file an earlier conversion wrote for a schema the diagram no longer has.
        File[] earlier = new File(domainDir, "model").listFiles();
        if (earlier != null) {
            for (File f : earlier) {
                String relative = options.domain + "/model/" + f.getName();
                if (f.isFile() && f.getName().endsWith(".yml") && !writer.files.containsKey(relative)
                        && read(f).startsWith("# ") && read(f).split("\n", 2)[0].contains("of the ChartDB diagram")) {
                    f.delete();
                }
            }
        }
        for (Map.Entry<String, String> e : writer.files.entrySet()) {
            File target = new File(blueprintRoot, e.getKey());
            write(target, e.getValue());
            result.written.add(target.getPath());
        }

        // What the blueprint gives back: the rest is the diagram's alone, and is not written anywhere
        // beside the blueprint - to-json --base takes it from the diagram file itself.
        String database = String.valueOf(named.get("databaseType"));
        DslReader reader = DslReader.read(blueprintRoot, database, result.warnings, options.domain);
        result.dslMessages.addAll(reader.dslMessages);
        List<String> differences = new ArrayList<String>();
        Diff.of(named, reader.diagram(), "", differences);
        for (String d : differences) keep(result, kindOf(d), d);
        count(named, result);
        return result;
    }

    // ---- blueprint -> diagram ---------------------------------------------------------------

    /**
     * Writes the diagram of a blueprint.
     *
     * @param database the diagram's database (postgresql)
     * @param name     the diagram's name (the domain names)
     */
    public static Result toJson(File blueprintRoot, File json, String database, String name) throws IOException {
        return toJson(blueprintRoot, json, database, name, null);
    }

    /**
     * @param architecture what the project's build says and the blueprint does not: layered (the default),
     *                     ddd or hexagonal, with the language after a slash where it is Kotlin
     *                     (layered/kotlin). The names of reference columns and the audit tables depend on it
     */
    public static Result toJson(File blueprintRoot, File json, String database, String name, String architecture)
            throws IOException {
        Drawing drawing = new Drawing();
        drawing.database = database;
        drawing.architecture = architecture;
        return toDiagram(blueprintRoot, json, name, drawing);
    }

    /**
     * What a blueprint does not say of its diagram, as the command line gives it. Null is unsaid: what the
     * default.
     */
    public static final class Drawing {
        /** h2, postgresql (default), oracle, sqlserver: the database of the project's DDL the diagram is said for. */
        public String database;
        /** layered (default), ddd, hexagonal, with /kotlin: the build's architecture and language. */
        public String architecture;
        /** v2 where the build keeps the 2.x generator's code (elasticore { output = 'v2' }); unsaid, the 3.x code. */
        public String output;
        /** false (default), true (each column's label, as ddl { comments = true }), all (the entities' too). */
        public String comments;
        /** true draws {@code @default} as the column's DEFAULT, which the DDL does not have. */
        public String defaults;
        /** The Oracle the tables are for: from 23 a boolean is BOOLEAN. */
        public String oracleVersion;

        static Drawing of(Map<String, String> options) {
            Drawing d = new Drawing();
            d.database = options.get("database");
            d.architecture = options.get("architecture");
            d.output = options.get("output");
            // The reader takes what the build says as one word: layered/kotlin/v2.
            if (d.output != null && !d.output.trim().isEmpty()) {
                d.architecture = (d.architecture == null ? "layered" : d.architecture) + "/" + d.output.trim().toLowerCase();
            }
            d.comments = options.get("comments");
            d.defaults = options.get("defaults");
            d.oracleVersion = options.get("oracleVersion");
            return d;
        }
    }

    /** Writes the diagram of a blueprint for a database of the project's DDL (env guide 9-1). */
    public static Result toDiagram(File blueprintRoot, File json, String name, Drawing drawing) throws IOException {
        return toDiagram(blueprintRoot, json, name, drawing, null);
    }

    /**
     * @param base a diagram file there is - the one ChartDB exported: the blueprint's changes are brought into
     *             it ({@link JsonMerge}) and everything else of it is kept. Null: the diagram is drawn anew
     */
    public static Result toDiagram(File blueprintRoot, File json, String name, Drawing drawing, File base)
            throws IOException {
        Result result = new Result();
        if (base == null) {
            Map<String, Object> named = drawn(blueprintRoot, name, Dialect.ddl(drawing.database, drawing.comments,
                    drawing.defaults, drawing.oracleVersion), drawing.architecture, result);
            write(json, Json.write(ChartDbIo.diagram(named, System.currentTimeMillis())));
            result.written.add(json.getPath());
            count(named, result);
            return result;
        }

        String text = read(base);
        Map<String, Object> file = Json.parseObject(text);
        long stamp = ChartDbIo.stamp(file);
        // The file as a blueprint would hold it: what to-yaml writes of it, read back.
        File saidRoot = Files.createTempDirectory("chartdb-base").toFile();
        boolean saidWritten;
        try {
            DslWriter.Options options = new DslWriter.Options();
            options.domain = "base";
            DslWriter writer = new DslWriter(ChartDbIo.named(file, new ArrayList<String>()), options);
            writer.write();
            for (Map.Entry<String, String> e : writer.files.entrySet()) write(new File(saidRoot, e.getKey()), e.getValue());
            saidWritten = true;
        } catch (RuntimeException e) {
            saidWritten = false;          // a file the writer cannot take: compared as it is
        }
        JsonMerge.Outcome best = null;
        int[] bestScore = null;
        Result bestResult = null;
        try {
            for (Dialect dialect : dialects(drawing, file.get("databaseType"))) {
                Result attempt = new Result();
                Map<String, Object> named = drawn(blueprintRoot, null, dialect, drawing.architecture, attempt);
                Map<String, Object> said = null;
                if (saidWritten) {
                    try {
                        said = drawn(saidRoot, null, dialect, drawing.architecture, new Result());
                    } catch (RuntimeException e) {
                        said = null;
                    }
                }
                JsonMerge.Outcome outcome = JsonMerge.merge(file, named, said, stamp);
                // Fewest changes; of as few, the way that draws the file's own words most closely.
                int[] score = {outcome.changes.size(), JsonMerge.merge(file, named, stamp).changes.size()};
                if (best == null || score[0] < bestScore[0] || score[0] == bestScore[0] && score[1] < bestScore[1]) {
                    best = outcome;
                    bestScore = score;
                    bestResult = attempt;
                }
            }
        } finally {
            deleteTree(saidRoot);
        }
        result.warnings.addAll(bestResult.warnings);
        result.dslMessages.addAll(bestResult.dslMessages);
        result.applied.addAll(best.changes);
        if (name != null) best.diagram.put("name", name);
        boolean same = json.getAbsoluteFile().equals(base.getAbsoluteFile());
        if (best.changes.isEmpty() && name == null && same) {
            result.notes.add("the diagram is the blueprint's already; nothing was written");
        } else {
            write(json, best.changes.isEmpty() && name == null ? text : Json.write(best.diagram));
            result.written.add(json.getPath());
        }
        count(ChartDbIo.named(best.diagram, new ArrayList<String>()), result);
        return result;
    }

    /**
     * The ways a blueprint may have been drawn into a diagram file: what the command says, or - unsaid -
     * for the file's database as a DDL is, and as the diagram it was written from was (a blueprint to-yaml
     * wrote). The one the file differs least from is the one it was drawn with.
     */
    static List<Dialect> dialects(Drawing drawing, Object databaseType) {
        List<Dialect> out = new ArrayList<Dialect>();
        if (drawing.database != null || drawing.comments != null || drawing.defaults != null
                || drawing.oracleVersion != null) {
            out.add(Dialect.ddl(drawing.database != null ? drawing.database : Dialect.databaseOf(databaseType),
                    drawing.comments, drawing.defaults, drawing.oracleVersion));
            return out;
        }
        out.add(Dialect.ddl(Dialect.databaseOf(databaseType), null, null, null));
        out.add(Dialect.erd(databaseType == null ? null : String.valueOf(databaseType)));
        return out;
    }

    /** The named diagram of a blueprint: what its DSL says, placed by a layout of its own. */
    static Map<String, Object> named(File blueprintRoot, String database, String name, Result result)
            throws IOException {
        return named(blueprintRoot, database, name, null, result);
    }

    /** @param architecture the project's architecture (layered, ddd, hexagonal), which the blueprint does not say */
    static Map<String, Object> named(File blueprintRoot, String database, String name, String architecture,
                                     Result result) throws IOException {
        return drawn(blueprintRoot, name, Dialect.ddl(database, null, null, null), architecture, result);
    }

    /** @param drawing what the command says of the database, the comments, the defaults and the architecture */
    static Map<String, Object> named(File blueprintRoot, String name, Drawing drawing, Result result)
            throws IOException {
        return drawn(blueprintRoot, name, Dialect.ddl(drawing.database, drawing.comments, drawing.defaults,
                drawing.oracleVersion), drawing.architecture, result);
    }

    static Map<String, Object> drawn(File blueprintRoot, String name, Dialect dialect, String architecture,
                                     Result result) throws IOException {
        DslReader reader = DslReader.read(blueprintRoot, dialect, result.warnings, null, architecture);
        result.dslMessages.addAll(reader.dslMessages);
        Map<String, Object> derived = reader.diagram();

        // One area a domain where there are several, else one a schema.
        Map<String, List<String>> groups = reader.tablesByDomain;
        if (groups.size() < 2) {
            Map<String, List<String>> bySchema = new LinkedHashMap<String, List<String>>();
            for (Map<String, Object> t : ChartDbIo.maps(derived.get("tables"))) {
                String schema = t.get("schema") == null ? "" : String.valueOf(t.get("schema"));
                List<String> keys = bySchema.get(schema);
                if (keys == null) bySchema.put(schema, keys = new ArrayList<String>());
                keys.add(Names.key(t.get("schema"), t.get("name")));
            }
            if (bySchema.size() > 1) groups = bySchema;
        }
        Layout.arrange(derived, groups);
        // A table of no domain - Envers' revision table - under the picture, in no area.
        List<String> grouped = new ArrayList<String>();
        for (List<String> g : groups.values()) grouped.addAll(g);
        Layout.placeNew(derived, grouped);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("id", "0");
        out.putAll(derived);
        if (name != null) out.put("name", name);
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        String now = iso.format(new Date());
        out.put("createdAt", now);
        out.put("updatedAt", now);
        return out;
    }

    // ---- an edited diagram into the blueprint it came from -----------------------------------------

    /**
     * Brings a diagram that was edited in ChartDB back into the blueprint it was drawn from, changing
     * only the lines that declare what was edited ({@link Sync}). With nothing edited no file is written.
     *
     * @param architecture as for {@link #toJson(File, File, String, String, String)}: the one the diagram was written with
     * @param dryRun       say what would change, write nothing
     */
    public static Result sync(File json, File blueprintRoot, String architecture, boolean dryRun) throws IOException {
        Drawing drawing = new Drawing();
        drawing.architecture = architecture;
        return sync(json, blueprintRoot, drawing, dryRun);
    }

    /** @param drawing what the diagram was written with (to-json); unsaid, the database is the diagram's */
    public static Result sync(File json, File blueprintRoot, Drawing drawing, boolean dryRun) throws IOException {
        Result result = new Result();
        Map<String, Object> file = Json.parseObject(read(json));
        Map<String, Object> named = ChartDbIo.named(file, result.warnings);
        Sync.Outcome outcome = Sync.run(named, ChartDbIo.stamp(file), blueprintRoot, drawing, dryRun);
        result.applied.addAll(outcome.applied);
        result.notApplied.addAll(outcome.notApplied);
        result.written.addAll(outcome.written);
        result.dslMessages.addAll(outcome.dslMessages);
        result.differs.addAll(outcome.remaining);
        for (String f : outcome.followed) result.notes.add(f);
        if (outcome.applied.isEmpty() && outcome.remaining.isEmpty()) {
            result.notes.add("the blueprint is the diagram's already; nothing was written");
        }
        if (dryRun) result.notes.add("dry run: nothing was written");
        count(named, result);
        return result;
    }

    // ---- there and back ----------------------------------------------------------------------

    /** Converts a diagram to a blueprint and back in {@code work}, and lists what came back different. */
    public static Result verify(File json, File work) throws IOException {
        File blueprint = new File(work, "blueprint");
        deleteTree(blueprint);
        DslWriter.Options options = new DslWriter.Options();
        options.domain = "verify";
        Result result = toYaml(json, blueprint, options, true);
        File back = new File(work, json.getName());
        // Back into the diagram it came from: what the blueprint does not carry is the diagram's own.
        Result second = toDiagram(blueprint, back, null, new Drawing(), json);
        result.applied.addAll(second.applied);
        result.written.addAll(second.written);
        result.dslMessages.addAll(second.dslMessages);

        List<String> ignored = new ArrayList<String>();
        Map<String, Object> before = ChartDbIo.named(Json.parseObject(read(json)), ignored);
        Map<String, Object> after = ChartDbIo.named(Json.parseObject(read(back)), ignored);
        result.lost.clear();
        Diff.of(before, after, "", result.lost);
        for (String change : second.applied) result.lost.add("changed coming back: " + change);
        if (result.lost.isEmpty() && read(json).trim().equals(read(back).trim())) {
            result.notes.add("the file written back is the file read, character for character");
        }
        return result;
    }

    // ---- report -------------------------------------------------------------------------------

    private static void count(Map<String, Object> named, Result result) {
        result.tables = ChartDbIo.list(named.get("tables")).size();
        result.relationships = ChartDbIo.list(named.get("relationships")).size();
        result.customTypes = ChartDbIo.list(named.get("customTypes")).size();
    }

    /** The kind of a difference {@link Diff} names: what of the diagram it is about. */
    private static String kindOf(String difference) {
        String[] parts = difference.split(": ", 2)[0].split("/");
        String first = parts.length > 1 ? beforeBracket(parts[1]) : "";
        String last = beforeBracket(parts[parts.length - 1]);
        if (Keys.LAYOUT.contains(last)) return "position, colour, area";
        if ("areas".equals(first) || "notes".equals(first) || "dependencies".equals(first)
                || "customTypes".equals(first)) return first;
        return last.isEmpty() ? "other" : last;
    }

    private static String beforeBracket(String segment) {
        int at = segment.indexOf('[');
        return at < 0 ? segment : segment.substring(0, at);
    }

    private static void keep(Result result, String kind, String where) {
        List<String> list = result.notCarried.get(kind);
        if (list == null) result.notCarried.put(kind, list = new ArrayList<String>());
        list.add(where);
    }

    // ---- files --------------------------------------------------------------------------------

    static String read(File file) throws IOException {
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    static void write(File file, String text) throws IOException {
        File parent = file.getAbsoluteFile().getParentFile();
        if (parent != null) parent.mkdirs();
        Writer w = new OutputStreamWriter(Files.newOutputStream(file.toPath()), StandardCharsets.UTF_8);
        try {
            w.write(text);
        } finally {
            w.close();
        }
    }

    static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File c : children) deleteTree(c);
        file.delete();
    }
}
