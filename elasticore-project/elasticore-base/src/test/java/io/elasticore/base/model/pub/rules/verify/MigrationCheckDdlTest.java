package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * elcoreMigrationCheck on a project 3.x generated with the DDL or orm.xml on (issue 448): the check does not run
 * the DDL step nor write orm.xml, so the files those steps write are not among the files it produced - and they
 * are not listed as removed. A file the DSL no longer produces still is.
 */
public class MigrationCheckDdlTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  MdItem:",
            "    meta: entity @expose(20)",
            "    fields:",
            "      itemId: long @id @sequence",
            "      name: string(40) @search(like)",
            "");

    private static final String TWO = MODEL
            + String.join(
                    "\n",
                    "  MdOther:",
                    "    meta: entity @expose(20)",
                    "    fields:",
                    "      otherId: long @id @sequence",
                    "      label: string(40)",
                    "");

    private static final List<File> projects = new ArrayList<File>();

    @AfterAll
    static void cleanUp() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        for (File project : projects) delete(project);
    }

    @Test
    public void theDdlTheBuildWritesIsNotListedAsRemoved() throws Exception {
        File project = project("elcore-mc-ddl", "", TWO);
        Map<String, String> props = new TreeMap<String, String>();
        props.put(io.elasticore.base.model.pub.rules.schema.DdlConfig.DATABASES, "postgresql");
        props.put("elasticore.ddl.migration", "flyway");
        String[] log = new String[1];
        assertEquals(0, run(project, false, props, log), log[0]);
        assertTrue(new File(project, "src/main/resources/db/schema-postgresql.sql").isFile(), log[0]);

        Map<String, String> before = tree(project);
        assertEquals(0, run(project, true, props, log), log[0]);
        assertEquals(before, tree(project), "the check wrote nothing but its report");
        String report = report(project);
        assertFalse(log[0].contains("schema-postgresql.sql  REMOVED"), log[0]);
        assertTrue(log[0].contains("  removed: 0,"), log[0]);
        assertTrue(report.contains("- removed (this build does not produce it): 0"), report);
        assertTrue(notChecked(report).contains("- `src/main/resources/db/schema-postgresql.sql`"), report);

        // An entity taken out of the DSL: its files are listed as removed, the DDL still is not.
        model(project, MODEL);
        assertEquals(0, run(project, true, props, log), log[0]);
        report = report(project);
        assertTrue(log[0].contains("MdOther.java  REMOVED"), log[0]);
        assertFalse(log[0].contains("schema-postgresql.sql  REMOVED"), log[0]);
        String removed = section(report, "## Removed - this build does not produce them");
        assertTrue(removed.contains("MdOther.java"), report);
        assertFalse(removed.contains("schema-postgresql.sql"), report);
        assertTrue(notChecked(report).contains("schema-postgresql.sql"), report);

        // The build itself keeps the DDL, as the check said.
        assertEquals(0, run(project, false, props, log), log[0]);
        assertTrue(new File(project, "src/main/resources/db/schema-postgresql.sql").isFile(), log[0]);
        assertFalse(log[0].contains("schema-postgresql.sql  REMOVED"), log[0]);
    }

    @Test
    public void theOrmXmlTheBuildWritesIsNotListedAsRemoved() throws Exception {
        File project = project("elcore-mc-orm", "    mapping: xml", MODEL);
        Map<String, String> props = new TreeMap<String, String>();
        props.put("elasticore.springBoot", "4");
        String[] log = new String[1];
        assertEquals(0, run(project, false, props, log), log[0]);
        assertTrue(new File(project, "src/main/resources/META-INF/orm.xml").isFile(), log[0]);

        Map<String, String> before = tree(project);
        assertEquals(0, run(project, true, props, log), log[0]);
        assertEquals(before, tree(project), "the check wrote nothing but its report");
        String report = report(project);
        assertFalse(log[0].contains("orm.xml  REMOVED"), log[0]);
        assertTrue(log[0].contains("  removed: 0,"), log[0]);
        assertTrue(notChecked(report).contains("- `src/main/resources/META-INF/orm.xml`"), report);
    }

    /** The report's section of the files the DDL step or orm.xml writes. */
    private static String notChecked(String report) {
        return section(report, "## Not checked - written by the DDL step or as orm.xml");
    }

    /** A ## section of the report, up to the next one. */
    private static String section(String report, String heading) {
        int at = report.indexOf("\n" + heading + "\n");
        assertTrue(at >= 0, heading + " in " + report);
        int next = report.indexOf("\n## ", at + 1);
        return report.substring(at, next < 0 ? report.length() : next);
    }

    private static File project(String name, String config, String model) throws IOException {
        File project = Files.createTempDirectory(name).toFile();
        projects.add(project);
        File dir = new File(project, "src/main/resources/blueprint/shop");
        assertTrue(new File(dir, "model").mkdirs());
        Files.write(
                new File(dir, "env.yml").toPath(),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: shop",
                                "    framework: springboot",
                                "    j2ee: jakarta",
                                config,
                                "  namespace:",
                                "    base: io.acme.shop",
                                "    entity: io.acme.shop.entity",
                                "    dto: io.acme.shop.dto",
                                "    repository: io.acme.shop.repository",
                                "    service: io.acme.shop.service",
                                "    control: io.acme.shop.controller",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        model(project, model);
        return project;
    }

    private static void model(File project, String model) throws IOException {
        Files.write(
                new File(project, "src/main/resources/blueprint/shop/model/model.yml").toPath(),
                model.getBytes(StandardCharsets.UTF_8));
    }

    /** elcore3, or elcoreMigrationCheck, over the project with these properties; its exit status. */
    private static int run(File project, boolean check, Map<String, String> props, String[] log) throws Exception {
        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.rules.v3",
            "elasticore.rules.v2",
            "elasticore.rules.ts",
            RulesGenRunner.PROP_MIGRATION_CHECK,
            io.elasticore.base.model.pub.rules.schema.DdlConfig.DATABASES,
            "elasticore.ddl.migration",
            "elasticore.springBoot"
        };
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        PrintStream out = System.out;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int exit;
        try {
            System.setOut(new PrintStream(
                    bytes, true, java.nio.charset.Charset.defaultCharset().name()));
            for (String k : keys) System.clearProperty(k);
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", "layered");
            System.setProperty("elasticore.language", "java");
            System.setProperty("elasticore.rules.v3", "true");
            if (check) System.setProperty(RulesGenRunner.PROP_MIGRATION_CHECK, "true");
            for (Map.Entry<String, String> en : props.entrySet()) System.setProperty(en.getKey(), en.getValue());
            exit = RulesGenRunner.run(new String[0]);
        } finally {
            System.setOut(out);
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
            io.elasticore.base.model.pub.rules.ModelCheck.reset();
        }
        log[0] = new String(bytes.toByteArray(), java.nio.charset.Charset.defaultCharset());
        out.print(log[0]);
        return exit;
    }

    private static String report(File project) throws IOException {
        File f = new File(project, "build/elasticore/migration-check.md");
        assertTrue(f.isFile(), "no report");
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    /** Every file of the project with its text, the check's report left out. */
    private static Map<String, String> tree(File project) throws IOException {
        final Map<String, String> out = new TreeMap<String, String>();
        final Path root = project.toPath();
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                String path = root.relativize(file).toString().replace('\\', '/');
                if (!path.equals("build/elasticore/migration-check.md")) {
                    out.put(path, new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return out;
    }

    private static void delete(File root) throws IOException {
        if (!root.exists()) return;
        Files.walkFileTree(root.toPath(), new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
