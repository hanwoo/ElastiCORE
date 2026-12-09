package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * elcoreErd: the DDL's path, with a ChartDB diagram written for each database of each group into the
 * build directory instead of the DDL - the project's by its name, a domain's with a database of its own by
 * the domain's - an area for each domain, placed by a diagram exported from ChartDB when the build names one.
 * A run without it writes no diagram. With ddl { erd = 'chartdb' } the run that writes the DDL also writes one
 * diagram of each group beside it.
 */
public class DdlErdTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.rules.force",
        "elasticore.rules.v3",
        "elasticore.architecture",
        "elasticore.language",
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

    private final String[] saved = new String[KEYS.length];
    private final List<File> projects = new ArrayList<File>();

    {
        for (int i = 0; i < KEYS.length; i++) {
            saved[i] = System.getProperty(KEYS[i]);
            System.clearProperty(KEYS[i]);
        }
    }

    @AfterAll
    static void forget() throws Exception {
        SampleErdTest.forgetModels();
    }

    @AfterEach
    void clean() throws IOException {
        for (int i = 0; i < KEYS.length; i++) {
            if (saved[i] == null) System.clearProperty(KEYS[i]);
            else System.setProperty(KEYS[i], saved[i]);
        }
        for (File p : projects) delete(p.toPath());
    }

    private static final String SHOP = String.join(
            "\n",
            "entity:",
            "  Customer:",
            "    meta: entity @expose(20) @access(*=public)",
            "    fields:",
            "      customerId: long @id @sequence",
            "      name: string(30)!",
            "  Visit:",
            "    meta: entity @expose(20) @access(*=public)",
            "    fields:",
            "      visitId: long @id @sequence",
            "      customer: Customer @ManyToOne",
            "      memo: string(200)",
            "");

    @Test
    public void withoutElcoreErdNoDiagramIsWritten() throws Exception {
        File project = project(SHOP, "jpa");
        System.setProperty(DdlConfig.DATABASES, "postgresql");
        String log = run(project, 0);
        assertTrue(new File(project, "src/main/resources/db/schema-postgresql.sql").isFile(), log);
        assertFalse(new File(project, "build/elasticore/erd").exists(), "a build writes no diagram");
        assertFalse(log.contains("    erd "), log);
    }

    @Test
    public void aDiagramForEachDatabaseOfEachGroupAndNoDdl() throws Exception {
        File project = project(SHOP, "jpa");
        addDomain(project, "extra", "");
        addDomain(project, "legacy", "  ddl: false\n");
        addDomain(project, "billing", "  ddl:\n    separate: true\n    databases: [oracle]\n");
        System.setProperty(DdlConfig.DATABASES, "postgresql,h2");
        // The code first (elcore3), then the diagrams, which write no DDL.
        run(project, 0);
        File db = new File(project, "src/main/resources/db");
        delete(db.toPath());
        System.setProperty(DdlConfig.ERD, "true");
        String log = run(project, 0);
        assertFalse(db.exists(), log);

        // The project's, by the project's name - here its directory's - one per database, in its types.
        File erd = new File(project, "build/elasticore/erd");
        File mine = new File(erd, project.getName());
        assertEquals("[h2.json, postgresql.json]", Arrays.toString(sorted(mine.list())));
        assertTrue(
                log.contains("    erd          build/elasticore/erd/" + project.getName() + "/postgresql.json  WROTE"),
                log);
        JsonNode d = new ObjectMapper().readTree(read(new File(mine, "postgresql.json")));
        assertEquals(project.getName(), d.path("name").asText());
        assertEquals("postgresql", d.path("databaseType").asText());
        assertEquals(
                "generic",
                new ObjectMapper()
                        .readTree(read(new File(mine, "h2.json")))
                        .path("databaseType")
                        .asText());
        Map<String, String> areaOf = areasOf(d);
        assertEquals("dgshop", areaOf.get("customer"));
        assertEquals("dgshop", areaOf.get("visit"));
        // A MyBatis domain's tables are in its own area; a domain the DDL leaves out is not drawn.
        assertEquals("extra", areaOf.get("extra_entry"));
        assertFalse(areaOf.containsKey("legacy_entry"));
        assertFalse(areaOf.containsKey("billing_entry"));
        assertEquals(2, d.path("areas").size());
        assertEquals(1, d.path("relationships").size());

        // A domain with a database of its own: diagrams of its own, by its name, for its databases.
        JsonNode b = new ObjectMapper().readTree(read(new File(erd, "billing/oracle.json")));
        assertEquals("billing", b.path("name").asText());
        assertEquals("oracle", b.path("databaseType").asText());
        assertEquals("billing", areasOf(b).get("billing_entry"));
        assertEquals(1, b.path("tables").size());
        assertEquals(2, erd.list().length);
        // Nothing of it is among the sources.
        assertFalse(found(project, "postgresql.json"));
    }

    @Test
    public void erdChartdbWritesTheDdlAndADiagramOfEachGroupBesideIt() throws Exception {
        File project = project(SHOP, "jpa");
        addDomain(project, "billing", "  ddl:\n    separate: true\n    databases: [oracle, h2]\n");
        System.setProperty(DdlConfig.DATABASES, "postgresql,h2");
        System.setProperty(DdlConfig.ERD_WITH_DDL, "chartdb");
        String log = run(project, 0);

        // The DDL as ever.
        assertTrue(new File(project, "src/main/resources/db/schema-postgresql.sql").isFile(), log);
        assertTrue(new File(project, "src/main/resources/db/schema-h2.sql").isFile(), log);
        // One diagram of each group, in its first database's types: the project's by its name, the domain's by its.
        File erd = new File(project, "build/elasticore/erd");
        assertEquals(
                "[billing.chartdb.json, " + project.getName() + ".chartdb.json]", Arrays.toString(sorted(erd.list())));
        assertTrue(
                log.contains("    erd          build/elasticore/erd/" + project.getName() + ".chartdb.json  WROTE"),
                log);
        JsonNode d = new ObjectMapper().readTree(read(new File(erd, project.getName() + ".chartdb.json")));
        assertEquals("postgresql", d.path("databaseType").asText());
        assertEquals("dgshop", areasOf(d).get("customer"));
        assertEquals(1, d.path("relationships").size());
        JsonNode b = new ObjectMapper().readTree(read(new File(erd, "billing.chartdb.json")));
        assertEquals("oracle", b.path("databaseType").asText());
        assertEquals("billing", areasOf(b).get("billing_entry"));
    }

    @Test
    public void erdChartdbWithALayoutThatCannotBeReadWritesTheDdlAndNoDiagram() throws Exception {
        File project = project(SHOP, "mybatis");
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.ERD_WITH_DDL, "chartdb");
        System.setProperty(DdlConfig.ERD_LAYOUT, new File(project, "docs/none.chartdb.json").getAbsolutePath());
        String log = run(project, 1);
        assertTrue(new File(project, "src/main/resources/db/schema-h2.sql").isFile(), log);
        assertTrue(log.contains("no diagram was written for the project"), log);
        assertFalse(new File(project, "build/elasticore/erd").exists());
    }

    @Test
    public void erdNamesNoOtherDiagram() throws Exception {
        File project = project(SHOP, "mybatis");
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.ERD_WITH_DDL, "plantuml");
        String log = run(project, 1);
        assertTrue(log.contains("ddl: erd = 'plantuml' is no diagram it writes"), log);
        assertFalse(new File(project, "build/elasticore/erd").exists());
    }

    @Test
    public void elcoreErdWritesItsOwnDiagramsWhateverErdSays() throws Exception {
        File project = project(SHOP, "mybatis");
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.ERD_WITH_DDL, "chartdb");
        System.setProperty(DdlConfig.ERD, "true");
        String log = run(project, 0);
        File erd = new File(project, "build/elasticore/erd");
        assertEquals("[" + project.getName() + "]", Arrays.toString(erd.list()), log);
        assertFalse(new File(project, "src/main/resources/db").exists(), log);
    }

    @Test
    public void withNoDatabaseNamedTheDiagramIsPostgresqls() throws Exception {
        File project = project(SHOP, "mybatis");
        System.setProperty(DdlConfig.ERD, "true");
        String log = run(project, 0);
        File dir = new File(project, "build/elasticore/erd/" + project.getName());
        assertEquals("[postgresql.json]", Arrays.toString(dir.list()), log);
        assertEquals(
                2,
                new ObjectMapper()
                        .readTree(read(new File(dir, "postgresql.json")))
                        .path("tables")
                        .size());
        assertFalse(new File(project, "src/main/resources/db").exists(), log);
    }

    @Test
    public void theBuildSaysWhereToAndByWhatName() throws Exception {
        File project = project(SHOP, "mybatis");
        File out = new File(project, "out/erd");
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.ERD, "true");
        System.setProperty(DdlConfig.ERD_DIR, out.getAbsolutePath());
        System.setProperty(DdlConfig.ERD_NAME, "my shop/1.0");
        String log = run(project, 0);
        // The name is the diagram's as said, and the directory's with what a file name cannot have replaced.
        File file = new File(out, "my_shop_1.0/h2.json");
        assertTrue(file.isFile(), log + Arrays.toString(out.list()));
        JsonNode d = new ObjectMapper().readTree(read(file));
        assertEquals("my shop/1.0", d.path("name").asText());
        assertFalse(new File(project, "build/elasticore/erd").exists());
    }

    @Test
    public void theTablesArePlacedByADiagramExportedFromChartDb() throws Exception {
        File project = project(SHOP, "mybatis");
        File layout = new File(project, "docs/shop.chartdb.json");
        assertTrue(layout.getParentFile().mkdirs());
        Files.write(
                layout.toPath(),
                ("{\"tables\": [{\"id\": \"x\", \"name\": \"visit\", \"x\": 1234, \"y\": -56, \"color\": \"#123456\"}],"
                                + " \"notes\": [{\"id\": \"n\", \"content\": \"memo\", \"x\": 1, \"y\": 2}]}")
                        .getBytes(StandardCharsets.UTF_8));
        System.setProperty(DdlConfig.DATABASES, "h2,postgresql");
        System.setProperty(DdlConfig.ERD, "true");
        System.setProperty(DdlConfig.ERD_LAYOUT, layout.getAbsolutePath());
        String log = run(project, 0);
        for (String db : new String[] {"h2", "postgresql"}) {
            File file = new File(project, "build/elasticore/erd/" + project.getName() + "/" + db + ".json");
            assertTrue(file.isFile(), log);
            JsonNode d = new ObjectMapper().readTree(read(file));
            for (JsonNode t : d.path("tables")) {
                if (!t.path("name").asText().equals("visit")) continue;
                assertEquals(1234, t.path("x").asInt());
                assertEquals(-56, t.path("y").asInt());
                assertEquals("#123456", t.path("color").asText());
            }
            assertEquals("memo", d.path("notes").get(0).path("content").asText());
            assertEquals(2, d.path("tables").size());
        }
    }

    @Test
    public void aLayoutThatCannotBeReadStopsTheRun() throws Exception {
        File project = project(SHOP, "mybatis");
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.ERD, "true");
        File missing = new File(project, "docs/none.chartdb.json");
        System.setProperty(DdlConfig.ERD_LAYOUT, missing.getAbsolutePath());
        String log = run(project, 1);
        assertTrue(log.contains("ddl: erdLayout " + missing + " cannot be read ("), log);
        assertTrue(
                log.contains(
                        "name a diagram exported from ChartDB (Export - JSON); no diagram was written for the project"),
                log);
        assertFalse(new File(project, "build/elasticore/erd").exists());

        // The DDL of a schema, not a diagram.
        File sql = new File(project, "docs/schema.sql");
        assertTrue(sql.getParentFile().mkdirs());
        Files.write(sql.toPath(), "CREATE TABLE visit (id BIGINT);".getBytes(StandardCharsets.UTF_8));
        System.setProperty(DdlConfig.ERD_LAYOUT, sql.getAbsolutePath());
        log = run(project, 1);
        assertTrue(log.contains("ddl: erdLayout " + sql + " cannot be read (not a JSON object: "), log);
        assertFalse(new File(project, "build/elasticore/erd").exists());
    }

    @Test
    public void projectSettingsWithoutDatabasesKeepTheirOracleVersion() {
        System.setProperty(DdlConfig.ORACLE_VERSION, "23");
        DdlConfig erd = DdlConfig.forErd();
        assertEquals("[POSTGRESQL]", erd.databases.toString());
        assertEquals(23, erd.oracleVersion);
        assertFalse(erd.migration);
        System.setProperty(DdlConfig.DATABASES, "oracle,h2");
        assertEquals("[ORACLE, H2]", DdlConfig.forErd().databases.toString());
    }

    // ---- helpers -----------------------------------------------------------------

    private static String[] sorted(String[] names) {
        String[] out = names == null ? new String[0] : names.clone();
        Arrays.sort(out);
        return out;
    }

    /** table -> the name of the area it is in. */
    private static Map<String, String> areasOf(JsonNode diagram) {
        Map<String, String> names = new HashMap<String, String>();
        for (JsonNode a : diagram.path("areas"))
            names.put(a.path("id").asText(), a.path("name").asText());
        Map<String, String> out = new HashMap<String, String>();
        for (JsonNode t : diagram.path("tables")) {
            out.put(t.path("name").asText(), names.get(t.path("parentAreaId").asText()));
        }
        return out;
    }

    private File project(String model, String mode) throws IOException {
        File dir = Files.createTempDirectory("elcore-erd").toFile();
        projects.add(dir);
        File blueprint = new File(dir, "src/main/resources/blueprint/dgshop");
        assertTrue(new File(blueprint, "model").mkdirs());
        Files.write(
                new File(blueprint, "env.yml").toPath(),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: dgshop",
                                "    framework: springboot",
                                "    mode: " + mode,
                                "    j2ee: jakarta",
                                "  namespace:",
                                "    base: io.acme.dgshop",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(blueprint, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
        return dir;
    }

    private void addDomain(File project, String domain, String ddl) throws IOException {
        File blueprint = new File(project, "src/main/resources/blueprint/" + domain);
        assertTrue(new File(blueprint, "model").mkdirs());
        List<String> env = new ArrayList<String>(Arrays.asList(
                "elasticore:",
                "  enable: true",
                "  config:",
                "    domainName: " + domain,
                "    framework: springboot",
                "    mode: mybatis",
                "    j2ee: jakarta"));
        if (!ddl.isEmpty()) env.add(ddl.replaceAll("(?m)^", "  ").replaceAll("\\s+$", ""));
        env.addAll(Arrays.asList("  namespace:", "    base: io.acme." + domain, ""));
        Files.write(
                new File(blueprint, "env.yml").toPath(), String.join("\n", env).getBytes(StandardCharsets.UTF_8));
        Files.write(
                new File(blueprint, "model/model.yml").toPath(),
                String.join(
                                "\n",
                                "entity:",
                                "  " + Character.toUpperCase(domain.charAt(0)) + domain.substring(1) + "Entry:",
                                "    meta: entity @expose(20) @access(*=public)",
                                "    fields:",
                                "      entryId: long @id @sequence",
                                "      note: string(40)",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
    }

    private String run(File project, int expected) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = System.out;
        PrintStream err = System.err;
        PrintStream both = new PrintStream(bytes, true, "UTF-8");
        System.setOut(both);
        System.setErr(both);
        int code;
        try {
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.rules.force", "true");
            code = RulesGenRunner.run(new String[0]);
        } finally {
            System.setOut(out);
            System.setErr(err);
        }
        String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        out.print(log);
        assertEquals(expected, code, log);
        return log;
    }

    private static boolean found(File project, String suffix) throws IOException {
        try (Stream<Path> all = Files.walk(new File(project, "src").toPath())) {
            return all.anyMatch(p -> p.getFileName().toString().endsWith(suffix));
        }
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static void delete(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (Stream<Path> all = Files.walk(root)) {
            List<Path> paths = new ArrayList<Path>();
            all.forEach(paths::add);
            for (int i = paths.size() - 1; i >= 0; i--) Files.deleteIfExists(paths.get(i));
        }
    }
}
