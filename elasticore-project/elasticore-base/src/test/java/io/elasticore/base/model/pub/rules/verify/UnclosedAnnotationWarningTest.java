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
 * Issue 449: "@length(min=2 -- name" lost its minimum without a word - the brackets of an annotation are
 * optional, so with no ')' the bare @length was read. elcore3 says it now, naming the field, and
 * elcoreValidate -Pstrict fails on it; a '(' or ')' inside a quoted value (issue 267) is not said.
 */
public class UnclosedAnnotationWarningTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.rules.force",
        RulesGenRunner.PROP_VALIDATE,
        RulesGenRunner.PROP_VALIDATE_STRICT
    };

    private static final String FIELD = "[dgshop] Product.name: @length( is not closed - its arguments are not read";
    private static final String META = "[dgshop] Product meta: @expose( is not closed - its arguments are not read";
    private static final String DTO = "[dgshop] ProductView.code: @search( is not closed - its arguments are not read";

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
    public void anUnclosedAnnotationIsSaidOnceWhereItIs() throws Exception {
        String log = run(project(model(true)), 0);
        for (String said : new String[] {FIELD, META, DTO}) {
            assertTrue(log.contains(said), said + "\n" + log);
            assertEquals(log.indexOf(said), log.lastIndexOf(said), said + "\n" + log);
        }
        // Only those: the quoted brackets of the other lines are read as written.
        assertEquals(3, count(log, "is not closed"), log);
    }

    @Test
    public void validateStrictFailsOnItAndPassesWithoutIt() throws Exception {
        File open = project(model(true));
        run(open, 0);
        System.setProperty(RulesGenRunner.PROP_VALIDATE, "true");
        System.setProperty(RulesGenRunner.PROP_VALIDATE_STRICT, "true");
        String log = run(open, 1);
        assertTrue(log.contains("DSL warning(s) (-Pstrict)"), log);
        assertTrue(log.contains(FIELD), log);

        System.clearProperty(RulesGenRunner.PROP_VALIDATE);
        System.clearProperty(RulesGenRunner.PROP_VALIDATE_STRICT);
        File closed = project(model(false));
        run(closed, 0);
        System.setProperty(RulesGenRunner.PROP_VALIDATE, "true");
        System.setProperty(RulesGenRunner.PROP_VALIDATE_STRICT, "true");
        log = run(closed, 0);
        assertFalse(log.contains("is not closed"), log);
    }

    // ---- helpers ----------------------------------------------------------------------

    private static String model(boolean open) {
        return String.join(
                "\n",
                "entity:",
                "  Product:",
                "    meta: entity " + (open ? "@expose(20" : "@expose(20)"),
                "    fields:",
                "      productId: long @id @sequence",
                "      name: string(50)! " + (open ? "@length(min=2" : "@length(min=2)") + " -- name",
                // Brackets inside a quoted value (issue 267): read as written, nothing said.
                "      code: string(20) @pattern(\"^(A|B)[0-9]+$\") -- code (A or B)",
                "      memo: string(200) @pattern(\"^[^)]*$\") -- no closing bracket",
                "      note: string(200) @pattern(\"^[^(]*$\") -- no opening bracket",
                "",
                "dto:",
                "  ProductView:",
                "    meta: dto",
                "    fields:",
                "      code: string " + (open ? "@search(like" : "@search(like)"),
                "");
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) n++;
        return n;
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
        File dir = Files.createTempDirectory("elcore-open").toFile();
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
