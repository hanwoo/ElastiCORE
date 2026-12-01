package io.elasticore.base.model.pub.rules.verify;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue 399: "@serch(like)" and "@requird" were dropped without a word, and
 * elcoreValidate passed. elcore3 says each now, and elcoreValidate -Pstrict
 * fails on it - a project's own marker, read by its own rule set, aside.
 */
public class UnknownAnnotationWarningTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.rules.force",
        "elasticore.rules.v2",
        "elasticore.rules.v3",
        "elasticore.rules.ts",
        "elasticore.rules.kt",
        "elasticore.publisher.rules.add",
        "elasticore.rules.list",
        RulesGenRunner.PROP_VALIDATE,
        RulesGenRunner.PROP_VALIDATE_STRICT
    };

    private static final String FIELD = "[dgshop] Category.description: @requird is not an annotation ElastiCORE"
            + " reads - did you mean @required?";
    private static final String SEARCH =
            "[dgshop] Category.name: @serch is not an annotation ElastiCORE reads" + " - did you mean @search?";
    private static final String META =
            "[dgshop] Category meta: @pagable is not an annotation ElastiCORE reads" + " - did you mean @pageable?";
    private static final String DTO =
            "[dgshop] CategoryView.title: @lenght is not an annotation ElastiCORE reads" + " - did you mean @length?";

    private final List<File> projects = new ArrayList<File>();
    private final String[] saved = save();

    @AfterEach
    void clean() throws IOException {
        for (int i = 0; i < KEYS.length; i++) {
            if (saved[i] == null) System.clearProperty(KEYS[i]);
            else System.setProperty(KEYS[i], saved[i]);
        }
        for (File p : projects) delete(p.toPath());
    }

    @Test
    public void aTypoIsSaidOnceWhereItIs() throws Exception {
        String log = run(project(model(true)), 0);
        for (String said : new String[] {FIELD, SEARCH, META, DTO}) {
            assertTrue(log.contains(said), said + "\n" + log);
            assertEquals(log.indexOf(said), log.lastIndexOf(said), said + "\n" + log);
        }
    }

    @Test
    public void validateStrictFailsOnItAndPassesWithoutIt() throws Exception {
        File typo = project(model(true));
        run(typo, 0);
        System.setProperty(RulesGenRunner.PROP_VALIDATE, "true");
        System.setProperty(RulesGenRunner.PROP_VALIDATE_STRICT, "true");
        String log = run(typo, 1);
        assertTrue(log.contains("DSL warning(s) (-Pstrict)"), log);
        assertTrue(log.contains(FIELD), log);

        System.clearProperty(RulesGenRunner.PROP_VALIDATE);
        System.clearProperty(RulesGenRunner.PROP_VALIDATE_STRICT);
        File right = project(model(false));
        run(right, 0);
        System.setProperty(RulesGenRunner.PROP_VALIDATE, "true");
        System.setProperty(RulesGenRunner.PROP_VALIDATE_STRICT, "true");
        log = run(right, 0);
        assertFalse(log.contains("is not an annotation ElastiCORE reads"), log);
    }

    @Test
    public void aProjectWithItsOwnRuleSetMayWriteItsOwnMarker() throws Exception {
        System.setProperty("elasticore.publisher.rules.add", "com.acme.probe.UiMarkerRules");
        String log = run(project(model(false).replace("@search(like)", "@search(like) @ui(title=true, wide)")), 0);
        assertFalse(log.contains("is not an annotation ElastiCORE reads"), log);
    }

    @Test
    public void aCommandParameterIsSaidOnceAndNamesItsCommand() throws Exception {
        System.setProperty("elasticore.architecture", "ddd");
        String model = String.join(
                "\n",
                "entity:",
                "  Category:",
                "    meta: entity @root @expose(20)",
                "    fields:",
                "      categoryId: long @id @sequence",
                "      name: string(30)!",
                "    commands:",
                "      rename:",
                "        reason: string(200) @requird",
                "");
        String log = run(project(model), -1);
        String said = "[dgshop] Category.rename(reason): @requird is not an annotation ElastiCORE reads"
                + " - did you mean @required?";
        assertTrue(log.contains(said), log);
        assertEquals(log.indexOf(said), log.lastIndexOf(said), log);
        assertFalse(log.contains("Category.reason:"), log);
        assertFalse(log.contains("CategoryRenameCommand.reason:"), log);
    }

    /**
     * schema.yml, which a run writes at the blueprint root, holds @relation(mappedBy=...);
     * it is no domain file, and the next run says nothing about it. The same word copied
     * into a domain's model is said, with what to write instead.
     */
    @Test
    public void relationIsSaidInTheModelAndNeverInSchemaYml() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Board:",
                "    meta: entity @expose(20)",
                "    fields:",
                "      boardId: long @id @sequence",
                "      posts: List<Post> @OneToMany(mappedBy=\"board\")",
                "  Post:",
                "    meta: entity @expose(20)",
                "    fields:",
                "      postId: long @id @sequence",
                "      board: Board",
                "");
        File p = project(model);
        run(p, 0);
        String schema = new String(
                Files.readAllBytes(new File(p, "src/main/resources/blueprint/schema.yml").toPath()),
                StandardCharsets.UTF_8);
        assertTrue(schema.contains("@relation(mappedBy=\"board\")"), schema);
        String log = run(p, 0);
        assertFalse(log.contains("is not an annotation ElastiCORE reads"), log);

        log = run(project(model.replace("@OneToMany(mappedBy=\"board\")", "@relation(mappedBy=\"board\")")), -1);
        String said = "[dgshop] Board.posts: @relation is not an annotation ElastiCORE reads"
                + " - did you mean @OneToMany(mappedBy=...)?";
        assertTrue(log.contains(said), log);
        assertEquals(log.indexOf(said), log.lastIndexOf(said), log);
    }

    // ---- helpers ----------------------------------------------------------------------

    private static String model(boolean typo) {
        return String.join(
                "\n",
                "entity:",
                "  Category:",
                "    meta: entity @expose(20)" + (typo ? " @pagable" : " @pageable"),
                "    fields:",
                "      categoryId: long @id @sequence",
                "      name: string(30)! " + (typo ? "@serch(like)" : "@search(like)") + " -- name, see @nothing",
                "      description: string(3000) " + (typo ? "@requird" : "@required"),
                "      version: long @jpa:Version",
                "",
                "dto:",
                "  CategoryView:",
                "    meta: dto",
                "    fields:",
                "      title: string " + (typo ? "@lenght(30)" : "@length(30)"),
                "");
    }

    private String run(File project, int expected) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = System.out;
        System.setOut(new PrintStream(bytes, true, "UTF-8"));
        int code;
        try {
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.rules.force", "true");
            code = RulesGenRunner.run(new String[0]);
        } finally {
            System.setOut(out);
        }
        String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        out.print(log);
        if (expected >= 0) assertEquals(expected, code, log);
        return log;
    }

    private File project(String model) throws IOException {
        File dir = Files.createTempDirectory("elcore-typo").toFile();
        projects.add(dir);
        File blueprint = new File(dir, "src/main/resources/blueprint/dgshop");
        assertTrue(new File(blueprint, "model").mkdirs());
        String env = String.join(
                "\n",
                "elasticore:",
                "  enable: true",
                "  config:",
                "    domainName: dgshop",
                "    framework: springboot",
                "    mode: jpa",
                "    j2ee: jakarta",
                "  namespace:",
                "    base: io.acme.dgshop",
                "");
        Files.write(new File(blueprint, "env.yml").toPath(), env.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(blueprint, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
        return dir;
    }

    private static String[] save() {
        String[] s = new String[KEYS.length];
        for (int i = 0; i < KEYS.length; i++) s[i] = System.getProperty(KEYS[i]);
        return s;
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
