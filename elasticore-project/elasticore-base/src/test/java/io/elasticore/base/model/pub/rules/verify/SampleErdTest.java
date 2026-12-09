package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.elasticore.base.model.pub.rules.schema.Column;
import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import io.elasticore.base.model.pub.rules.schema.Schema;
import io.elasticore.base.model.pub.rules.schema.Table;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * elcoreErd on the samples: a diagram for each database of the sample's DDL, with the tables of that
 * database's DDL - the JPA samples' read off their code, the MyBatis pet store's off its model. For each
 * sample with a committed schema-postgresql.sql the PostgreSQL diagram has its tables, columns and foreign keys,
 * each relationship from the table referenced to the table that holds the key.
 */
public class SampleErdTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.springBoot",
        "elasticore.rules.force",
        "elasticore.rules.v3",
        "elasticore.rules.v2",
        "elasticore.merge",
        DdlConfig.DATABASES,
        DdlConfig.MIGRATION,
        DdlConfig.COMMENTS,
        DdlConfig.ORACLE_VERSION,
        DdlConfig.ERD,
        DdlConfig.ERD_DIR,
        DdlConfig.ERD_NAME,
        DdlConfig.ERD_LAYOUT,
        DdlConfig.ERD_WITH_DDL
    };

    private static final String[] DATABASES = {"h2", "postgresql", "oracle", "sqlserver"};

    private static final List<File> projects = new ArrayList<File>();

    @AfterAll
    static void cleanUp() throws Exception {
        forgetModels();
        for (File project : projects) delete(project);
    }

    /**
     * Forgets the runs' models: the context keeps every domain a run in this JVM loaded, by its name, and a later
     * test's run could find an entity of the pet store's there.
     */
    static void forgetModels() throws Exception {
        Class<?> c = io.elasticore.base.model.core.BaseECoreModelContext.class;
        java.lang.reflect.Field tmp = c.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        java.lang.reflect.Field domains = c.getDeclaredField("STATIC_DOMAIN_MAP");
        domains.setAccessible(true);
        ((Map<?, ?>) domains.get(null)).clear();
    }

    /** The JPA pet store, generated and then drawn: a diagram per database, of that database's DDL's tables. */
    @Test
    public void thePetStoreHasADiagramForEachDatabaseOfItsDdl() throws Exception {
        Map<String, String> settings = v3("hexagonal", "java");
        settings.put("elasticore.springBoot", "4");
        settings.put(DdlConfig.ORACLE_VERSION, "23");
        sampleIsItsDdl("elasticore-sample-petstore", settings, true);
    }

    /** elasticore-template keeps the 2.x code (output = 'v2'), committed: drawn off that code. */
    @Test
    public void theTemplateHasADiagramOfItsDdl() throws Exception {
        Map<String, String> settings = new TreeMap<String, String>();
        settings.put("elasticore.rules.v2", "true");
        sampleIsItsDdl("elasticore-template", settings, false);
    }

    @Test
    public void theDddTemplateHasADiagramOfItsDdl() throws Exception {
        sampleIsItsDdl("elasticore-template-ddd", v3("hexagonal", "java"), true);
    }

    @Test
    public void theKotlinTemplateHasADiagramOfItsDdl() throws Exception {
        sampleIsItsDdl("elasticore-template-kt", v3("layered", "kotlin"), true);
    }

    private static Map<String, String> v3(String architecture, String language) {
        Map<String, String> settings = new TreeMap<String, String>();
        settings.put("elasticore.rules.v3", "true");
        settings.put("elasticore.architecture", architecture);
        settings.put("elasticore.language", language);
        return settings;
    }

    /**
     * The sample as its build would draw it: the code generated first where the build generates it, then
     * elcoreErd. A diagram for each database of its DDL with the tables of that database's committed DDL, and the
     * PostgreSQL one with the DDL's columns, in order, and foreign keys.
     */
    private static void sampleIsItsDdl(String sample, Map<String, String> settings, boolean generate) throws Exception {
        File project = copy(sample);
        settings.put(DdlConfig.DATABASES, String.join(",", DATABASES));
        if (generate) run(project, settings);
        // The diagrams are drawn from the code, and no DDL is written with them.
        delete(new File(project, "src/main/resources/db"));
        settings.put(DdlConfig.ERD, "true");
        run(project, settings);
        assertFalse(new File(project, "src/main/resources/db").exists(), "elcoreErd writes no DDL");

        File dir = new File(project, "build/elasticore/erd/" + project.getName());
        assertEquals(DATABASES.length, dir.list().length, String.join(",", dir.list()));
        for (String db : DATABASES) {
            JsonNode diagram = new ObjectMapper().readTree(read(new File(dir, db + ".json")));
            String ddl = read(new File(sampleDir(sample), "src/main/resources/db/schema-" + db + ".sql"));
            assertEquals(columns(ddl).keySet(), names(diagram), sample + " " + db);
            assertEquals(
                    db.equals("h2") ? "generic" : db.equals("sqlserver") ? "sql_server" : db,
                    diagram.path("databaseType").asText());
            if (!db.equals("postgresql")) continue;
            assertEquals(columns(ddl), columns(diagram), sample + ": the columns");
            assertEquals(foreignKeys(ddl), foreignKeys(diagram), sample + ": the foreign keys");
        }
    }

    /** A DDL's tables and their columns in order. */
    private static Map<String, List<String>> columns(String ddl) {
        Map<String, List<String>> out = new TreeMap<String, List<String>>();
        Matcher m = Pattern.compile("(?s)CREATE TABLE (\\S+) \\(\n(.*?)\n\\);").matcher(ddl);
        while (m.find()) {
            List<String> columns = new ArrayList<String>();
            for (String line : m.group(2).split("\n")) {
                String l = line.trim();
                if (l.isEmpty() || l.matches("(?i)(PRIMARY KEY|CONSTRAINT|UNIQUE|FOREIGN KEY|CHECK)\\b.*")) continue;
                columns.add(l.split("\\s+")[0]);
            }
            out.put(m.group(1), columns);
        }
        return out;
    }

    /** A DDL's foreign keys, a column at a time: holder.column -> referenced.column. */
    private static TreeSet<String> foreignKeys(String ddl) {
        TreeSet<String> out = new TreeSet<String>();
        Matcher m = Pattern.compile(
                        "ALTER TABLE (\\S+) ADD CONSTRAINT \\S+ FOREIGN KEY \\(([^)]*)\\) REFERENCES (\\S+) ?\\(([^)]*)\\)")
                .matcher(ddl);
        while (m.find()) {
            String[] from = m.group(2).split(",\\s*");
            String[] to = m.group(4).split(",\\s*");
            for (int i = 0; i < from.length; i++) {
                out.add(m.group(1) + "." + from[i].trim() + " -> " + m.group(3) + "." + to[i].trim());
            }
        }
        return out;
    }

    private static Map<String, List<String>> columns(JsonNode diagram) {
        Map<String, List<String>> out = new TreeMap<String, List<String>>();
        for (JsonNode t : diagram.path("tables")) {
            List<String> columns = new ArrayList<String>();
            for (JsonNode f : t.path("fields")) columns.add(f.path("name").asText());
            out.put(qualified(t), columns);
        }
        return out;
    }

    /** A diagram's relationships as the DDL's keys: the target holds the key, the source is referenced. */
    private static TreeSet<String> foreignKeys(JsonNode diagram) {
        Map<String, String> tables = new TreeMap<String, String>();
        Map<String, String> fields = new TreeMap<String, String>();
        for (JsonNode t : diagram.path("tables")) {
            tables.put(t.path("id").asText(), qualified(t));
            for (JsonNode f : t.path("fields"))
                fields.put(f.path("id").asText(), f.path("name").asText());
        }
        TreeSet<String> out = new TreeSet<String>();
        for (JsonNode r : diagram.path("relationships")) {
            out.add(tables.get(r.path("targetTableId").asText()) + "."
                    + fields.get(r.path("targetFieldId").asText())
                    + " -> " + tables.get(r.path("sourceTableId").asText()) + "."
                    + fields.get(r.path("sourceFieldId").asText()));
        }
        return out;
    }

    private static String qualified(JsonNode t) {
        String schema = t.path("schema").asText("");
        return (schema.isEmpty() ? "" : schema + ".") + t.path("name").asText();
    }

    /** The MyBatis pet store, drawn with nothing generated: its tables and columns are its migrations' state. */
    @Test
    public void aMyBatisDomainIsDrawnFromItsModel() throws Exception {
        String sample = "elasticore-sample-petstore-mybatis";
        File project = copy(sample);
        Map<String, String> settings = new TreeMap<String, String>();
        settings.put("elasticore.rules.v3", "true");
        settings.put("elasticore.architecture", "layered");
        settings.put("elasticore.language", "java");
        settings.put("elasticore.springBoot", "4");
        settings.put(DdlConfig.DATABASES, "postgresql");
        settings.put(DdlConfig.ERD, "true");
        run(project, settings);

        Schema state =
                Schema.fromJson(read(new File(sampleDir(sample), "src/main/resources/db/migration/schema-state.json")));
        JsonNode diagram =
                new ObjectMapper().readTree(read(new File(project, "build/elasticore/erd/mybatis/postgresql.json")));
        Map<String, List<String>> expected = new TreeMap<String, List<String>>();
        for (Table t : state.tables()) {
            List<String> columns = new ArrayList<String>();
            for (Column c : t.columns()) columns.add(c.name);
            expected.put(t.name, columns);
        }
        Map<String, List<String>> drawn = new TreeMap<String, List<String>>();
        for (JsonNode t : diagram.path("tables")) {
            List<String> columns = new ArrayList<String>();
            for (JsonNode f : t.path("fields")) columns.add(f.path("name").asText());
            drawn.put(t.path("name").asText(), columns);
        }
        assertEquals(expected, drawn);
    }

    private static java.util.Set<String> names(JsonNode diagram) {
        return columns(diagram).keySet();
    }

    // ---- running a sample --------------------------------------------------------------------

    /** The sample's model and sources in a directory of their own, named by the sample's short name. */
    private static File copy(String sample) throws IOException {
        String name = sample.substring(sample.lastIndexOf('-') + 1);
        File project = new File(Files.createTempDirectory("elcore-erd-").toFile(), name);
        projects.add(project.getParentFile());
        copy(new File(sampleDir(sample), "src/main").toPath(), new File(project, "src/main").toPath());
        return project;
    }

    private static void run(File project, Map<String, String> settings) throws Exception {
        String[] saved = new String[KEYS.length];
        for (int i = 0; i < KEYS.length; i++) saved[i] = System.getProperty(KEYS[i]);
        try {
            for (String k : KEYS) System.clearProperty(k);
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.rules.force", "true");
            for (Map.Entry<String, String> s : settings.entrySet()) System.setProperty(s.getKey(), s.getValue());
            assertEquals(0, RulesGenRunner.run(new String[0]), "the run failed: " + project);
        } finally {
            for (int i = 0; i < KEYS.length; i++) {
                if (saved[i] == null) System.clearProperty(KEYS[i]);
                else System.setProperty(KEYS[i], saved[i]);
            }
        }
    }

    private static File sampleDir(String sample) {
        File here = new File("").getAbsoluteFile();
        File dir = new File(here.getParentFile(), sample);
        assertTrue(dir.isDirectory(), dir + " is not there");
        return dir;
    }

    private static String read(File file) throws IOException {
        assertTrue(file.isFile(), file + " was not written");
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static void copy(final Path from, final Path to) throws IOException {
        Files.walkFileTree(from, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(to.resolve(from.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.copy(file, to.resolve(from.relativize(file).toString()));
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void delete(File dir) throws IOException {
        if (!dir.exists()) return;
        Files.walkFileTree(dir.toPath(), new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException {
                Files.delete(d);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
