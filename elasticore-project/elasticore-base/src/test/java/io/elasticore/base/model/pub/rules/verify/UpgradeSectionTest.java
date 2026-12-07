package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * elcoreMigrationCheck on a project 3.x generated (issue 406): the report's section "Changes 3.1 makes in this
 * project" lists what this build writes differently from 3.0 - a row carried for the holder's readers, a search DTO
 * whose properties differ from the merge base, an owned service declaring a name of the new clean/plain pair, a root
 * blueprint/env.yml, the removed-DSL notices, an inverse one-to-one under JPA, a layered states:, a misspelled
 * annotation - each with its guide subsection; a model with none of them lists none; the check still passes.
 */
public class UpgradeSectionTest {

    private static final List<File> projects = new ArrayList<File>();

    /** Every item: Cr* rows read at MANAGER, an html field, a mappedBy, a layered lifecycle, a typo, @specification. */
    private static final String EVERYTHING = CarriedRowTest.MODEL
            + String.join(
                    "\n",
                    "  CrPost:",
                    "    meta: entity @expose(20) @specification(recent, postId > 0)",
                    "    fields:",
                    "      postId:      long @id @sequence",
                    "      title:       string(50) @requird",
                    "      content:     html @plain(contentText)",
                    "      contentText: text",
                    "",
                    "  CrCustomer:",
                    "    meta: entity @expose(20)",
                    "    fields:",
                    "      customerId: long @id @sequence",
                    "      vipProfile: CrVipProfile @OneToOne",
                    "",
                    "  CrVipProfile:",
                    "    meta: entity @expose(20)",
                    "    fields:",
                    "      profileId: long @id @sequence",
                    "      customer:  CrCustomer @OneToOne(mappedBy=\"vipProfile\")",
                    "",
                    "  CrShipment:",
                    "    meta: entity @expose(20)",
                    "    fields:",
                    "      shipmentId: long @id @sequence",
                    "      status:     CrShipStatus!",
                    "      shippedAt:  timestamp @stamp(SHIPPED)",
                    "    states:",
                    "      status:",
                    "        initial: PLACED",
                    "        ship:    PLACED -> SHIPPED",
                    "",
                    "  CrItem:",
                    "    meta: entity @service",
                    "    fields:",
                    "      itemId: long @id @sequence",
                    "      label:  string(30) @search(like)",
                    "      price:  int",
                    "",
                    "enumeration:",
                    "  CrShipStatus:",
                    "    meta: enum @db(code) @json(code)",
                    "    fields:",
                    "      code: string(10) @code",
                    "    enum:",
                    "      PLACED:  PLACED",
                    "      SHIPPED: SHIPPED",
                    "");

    /** Nothing 3.1 changes: no @access, no html, no relation, no states:, no typo. */
    private static final String NOTHING = String.join(
            "\n",
            "entity:",
            "  CrNote:",
            "    meta: entity @expose(20)",
            "    fields:",
            "      noteId: long @id @sequence",
            "      text:   string(200)",
            "");

    @AfterAll
    static void cleanUp() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        for (File project : projects) CarriedRowTest.delete(project);
    }

    @Test
    public void aProjectThreeXGeneratedIsToldWhatThreeOneChanges() throws Exception {
        File p = generated("elcore-upgrade-all", "layered", EVERYTHING);
        // After the build 3.x wrote: a search condition moved from one field of a @service entity to another (its
        // search DTO gains one property and loses the other),
        File model = new File(p, "src/main/resources/blueprint/crshop/model/model.yml");
        String yml = read(model)
                .replace("      price:  int\n", "      price:  int @search(eq)\n")
                .replace("string(30) @search(like)", "string(30)");
        Files.write(model.toPath(), yml.getBytes(StandardCharsets.UTF_8));
        // a method of the owned service named as the CoreService's new pair,
        File service = found(p, "CrPostService.java");
        String text = read(service);
        int end = text.lastIndexOf('}');
        Files.write(
                service.toPath(),
                (text.substring(0, end)
                                + "    public String cleanContent(String html) {\n        return html;\n    }\n}\n")
                        .getBytes(StandardCharsets.UTF_8));
        // and a root env.yml.
        File root = new File(p, "src/main/resources/blueprint/env.yml");
        Files.write(root.toPath(), "elasticore:\n  config:\n    j2ee: jakarta\n".getBytes(StandardCharsets.UTF_8));
        Map<String, byte[]> before = snapshot(p);

        String log = check(p, "layered");
        String report = report(p);

        assertTrue(report.startsWith("# ElastiCORE migration check: the next build of this project with "), report);
        assertFalse(report.contains("first 3.0 build"), report);
        String section = section(report);
        assertTrue(section.contains("elasticore-migration-guide.md, \"3.0 → 3.1\""), section);
        // Nested rows: the coverage and the note read at user/MANAGER now carry the MANAGER product.
        assertTrue(
                item(section, UpgradeSection.NESTED)
                        .contains("`[Crshop] CrCoverage.product` now carries `CrProductDTO`"),
                section);
        // Search DTO: price, which the base did not have, and label, which it had.
        assertTrue(
                item(section, UpgradeSection.SEARCH).contains("CrItemSrchDTO.java`: gains `price`; loses `label`"),
                section);
        // The owned service's cleanContent(String).
        assertTrue(
                item(section, UpgradeSection.HTML)
                        .contains("CrPostService.java`: `cleanContent` - the generated one is"
                                + " `protected String cleanContent(CrPost row, String html)`"),
                section);
        assertFalse(item(section, UpgradeSection.HTML).contains("plainContent"), "not declared: " + section);
        assertTrue(item(section, UpgradeSection.ROOT_ENV).contains("`src/main/resources/blueprint/env.yml`"), section);
        assertTrue(
                item(section, UpgradeSection.REMOVED)
                        .contains("CrPost @specification(recent) is no longer read since 3.1"),
                section);
        assertTrue(
                item(section, UpgradeSection.ONE_TO_ONE)
                        .contains("`[Crshop] CrVipProfile.customer`: no column of its own" + " in `cr_vip_profile`"),
                section);
        assertTrue(item(section, UpgradeSection.ONE_TO_ONE).contains("key column of `CrCustomer.vipProfile`"), section);
        assertTrue(
                item(section, UpgradeSection.LIFECYCLE)
                        .contains("`[Crshop] CrShipment`: commands `ship`; no longer"
                                + " written by a request: `status`, `shippedAt`"),
                section);
        assertTrue(
                item(section, UpgradeSection.WARNINGS).contains("@requird is not an annotation ElastiCORE reads"),
                section);
        assertTrue(item(section, UpgradeSection.FIELD_ERRORS).contains("None found."), section);
        assertTrue(section.contains("### Not computed here"), section);
        assertTrue(log.contains("[elcore3] migration check (nothing was written):"), log);

        // The check writes nothing but its report.
        Map<String, byte[]> after = snapshot(p);
        before.keySet().removeIf(k -> k.startsWith("build/"));
        after.keySet().removeIf(k -> k.startsWith("build/"));
        assertEquals(before.keySet(), after.keySet());
        for (Map.Entry<String, byte[]> en : before.entrySet()) {
            assertTrue(java.util.Arrays.equals(en.getValue(), after.get(en.getKey())), en.getKey() + " was changed");
        }
    }

    @Test
    public void nestedRowsIsAChangeOnlyWhere30LeftTheRowOut() throws Exception {
        for (String said : new String[] {"readers", "Readers", "public", "yes"}) {
            File p = Files.createTempDirectory("elcore-upgrade-said").toFile();
            projects.add(p);
            CarriedRowTest.blueprint(p, "jpa", CarriedRowTest.MODEL, said);
            CarriedRowTest.generate(p, "layered", "java", () -> RulesGenRunner.run(new String[0]));
            check(p, "layered");
            // 3.0 carried only for readers (any case); any other value was public there, and readers is 3.1's default.
            boolean carriedIn30 = "readers".equalsIgnoreCase(said);
            boolean carriesNow = !"public".equals(said);
            assertEquals(
                    carriesNow && !carriedIn30,
                    item(section(report(p)), UpgradeSection.NESTED).contains("now carries `CrProductDTO`"),
                    said);
        }
    }

    @Test
    public void anInverseOneToOneIsNamedUnderHexagonalToo() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  CrCustomer:",
                "    meta: entity @expose(20)",
                "    fields:",
                "      customerId: long @id @sequence",
                "      vipProfile: CrVipProfile @OneToOne @cascade(ALL)",
                "",
                "  CrVipProfile:",
                "    meta: entity @expose(20)",
                "    fields:",
                "      profileId: long @id @sequence",
                "      customer:  CrCustomer @OneToOne(mappedBy=\"vipProfile\")",
                "");
        File p = generated("elcore-upgrade-hex", "hexagonal", model);
        check(p, "hexagonal");
        assertTrue(
                item(section(report(p)), UpgradeSection.ONE_TO_ONE).contains("`[Crshop] CrVipProfile.customer`"),
                report(p));
    }

    /** MyBatis: an inverse one-to-one was the inverse side in 3.0 already - not listed; a words search now applies. */
    @Test
    public void underMyBatisTheInverseSideIsNoChangeAndAWordsSearchIs() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  CrCustomer:",
                "    meta: entity @expose(20)",
                "    fields:",
                "      customerId: long @id @sequence",
                "      name:       string(50)",
                "      vipProfile: CrVipProfile @OneToOne",
                "",
                "  CrVipProfile:",
                "    meta: entity @expose(20)",
                "    fields:",
                "      profileId: long @id @sequence",
                "      customer:  CrCustomer @OneToOne(mappedBy=\"vipProfile\")",
                "",
                "dto:",
                "  CrCustomerSrchDTO:",
                "    meta: dto @searchable(entity=CrCustomer, pageSize=20)",
                "    fields:",
                "      keyword: string(50) @search(words:name)",
                "");
        File p = Files.createTempDirectory("elcore-upgrade-mybatis").toFile();
        projects.add(p);
        CarriedRowTest.blueprint(p, "mybatis", model, null);
        CarriedRowTest.generate(p, "layered", "java", () -> RulesGenRunner.run(new String[0]));
        check(p, "layered");
        String section = section(report(p));
        assertEquals("None found.", item(section, UpgradeSection.ONE_TO_ONE).trim(), section);
        assertTrue(
                item(section, UpgradeSection.WORDS)
                        .contains(
                                "the search of `[Crshop] CrCustomer` by `keyword` (mode: mybatis): now looks in `name`"),
                section);
    }

    /** Each item the report names is a subsection of the guide: in English, and in the Korean heading's brackets. */
    @Test
    public void everyTitleIsASubsectionOfTheGuide() throws IOException {
        String en = resource("/elasticore-guide/elasticore-migration-guide.md");
        String ko = resource("/elasticore-guide/ko/elasticore-migration-guide.md");
        for (String title : new String[] {
            UpgradeSection.HTML,
            UpgradeSection.ONE_TO_ONE,
            UpgradeSection.LIFECYCLE,
            UpgradeSection.NESTED,
            UpgradeSection.SEARCH,
            UpgradeSection.WORDS,
            UpgradeSection.WARNINGS,
            UpgradeSection.REMOVED,
            UpgradeSection.ROOT_ENV,
            UpgradeSection.FIELD_ERRORS,
            UpgradeSection.TYPESCRIPT,
            UpgradeSection.SMALLER
        }) {
            assertTrue(en.contains("\n### " + title + "\n"), title);
            assertTrue(ko.contains("(" + title + ")\n"), title);
        }
        assertTrue(en.contains("\n## 3.0 \u2192 3.1\n"), "the chapter");
    }

    private static String resource(String name) throws IOException {
        try (java.io.InputStream in = UpgradeSectionTest.class.getResourceAsStream(name)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    @Test
    public void aModelWithNoneOfThemListsNone() throws Exception {
        File p = generated("elcore-upgrade-none", "layered", NOTHING);
        check(p, "layered");
        String section = section(report(p));
        for (String title : new String[] {
            UpgradeSection.HTML,
            UpgradeSection.ONE_TO_ONE,
            UpgradeSection.LIFECYCLE,
            UpgradeSection.NESTED,
            UpgradeSection.SEARCH,
            UpgradeSection.WORDS,
            UpgradeSection.WARNINGS,
            UpgradeSection.REMOVED,
            UpgradeSection.ROOT_ENV,
            UpgradeSection.FIELD_ERRORS
        }) {
            assertEquals("None found.", item(section, title).trim(), title + ":\n" + section);
        }
    }

    // ---- the parts, without a run

    @Test
    public void aSearchDtoChangeIsWhatItGainsAndLoses() {
        String base = "public class XSrchDTO {\n    private String name;\n    @Schema(description = \"x\")\n"
                + "    private Integer price;\n    private static final long serialVersionUID = 1L;\n}\n";
        String now =
                "public class XSrchDTO {\n    private String name;\n    private java.time.LocalDate createDateFrom;\n}\n";
        assertEquals(
                "gains `createDateFrom`; loses `price` (a request that still sends it is not refused: the property is"
                        + " ignored)",
                UpgradeSection.searchDtoChange("src/a/XSrchDTO.java", base, now));
        assertNull(UpgradeSection.searchDtoChange("src/a/XSrchDTO.java", base, base));
        assertNull(UpgradeSection.searchDtoChange("src/a/XDTO.java", base, now), "no search DTO");
        assertNull(UpgradeSection.searchDtoChange("src/a/XSrchDTO.java", null, now), "no base");
        String kt = "data class XSrchDTO(\n    var name: String? = null,\n    var `when`: String? = null,\n)\n";
        assertEquals(
                "gains `when`",
                UpgradeSection.searchDtoChange(
                        "src/a/XSrchDTO.kt", "data class XSrchDTO(\n    var name: String?\n)", kt));
    }

    @Test
    public void aDeclarationIsNotACall() {
        assertTrue(UpgradeSection.declares("    public String cleanBody(String h) {", "cleanBody", false));
        assertTrue(UpgradeSection.declares(
                "  @Override\n  protected String cleanBody(Post p, String h) {", "cleanBody", false));
        assertTrue(UpgradeSection.declares("    private void cleanBody() {}", "cleanBody", false));
        assertFalse(UpgradeSection.declares("        return cleanBody(x);", "cleanBody", false));
        assertFalse(UpgradeSection.declares("        x = cleanBody(x);", "cleanBody", false));
        assertFalse(UpgradeSection.declares("        cleanBody(x);", "cleanBody", false));
        assertFalse(UpgradeSection.declares("    public String cleanBodyText() {", "cleanBody", false));
        assertTrue(
                UpgradeSection.declares("    private String cleanBody(Post row, String html) {", "cleanBody", false));
        assertFalse(UpgradeSection.declares("    /*\n     Overrides cleanBody(row, html)\n    */", "cleanBody", false));
        assertFalse(UpgradeSection.declares("    // Calls cleanBody(row, html) first", "cleanBody", false));
        assertTrue(UpgradeSection.declares("    fun cleanBody(h: String) = h", "cleanBody", true));
        assertFalse(UpgradeSection.declares("    val x = cleanBody(h)", "cleanBody", true));
    }

    @Test
    public void onlyAServiceOverTheCoreServiceIsRead() {
        Map<String, String> pairs = new LinkedHashMap<String, String>();
        pairs.put("Post#cleanBody", "Post");
        pairs.put("Post#plainBody", "Post");
        Map<String, String> sources = new TreeMap<String, String>();
        sources.put(
                "src/a/PostService.java",
                "public class PostService extends PostCoreService {\n    void plainBody() {}\n}\n");
        sources.put("src/a/Other.java", "public class Other {\n    String cleanBody(String h) { return h; }\n}\n");
        sources.put(
                "src/a/PostService.kt",
                "open class PostService(r: R) : a.b.PostCoreService(r) {\n    fun cleanBody(h: String) = h\n}\n");
        List<String> clashes = UpgradeSection.cleanClashes(pairs, sources);
        assertEquals(2, clashes.size(), clashes.toString());
        assertTrue(
                clashes.get(0)
                        .startsWith("`src/a/PostService.java`: `plainBody` - the generated one is"
                                + " `protected String plainBody(Post row, String html)`"),
                clashes.toString());
        assertTrue(
                clashes.get(1)
                        .startsWith("`src/a/PostService.kt`: `cleanBody` - the generated one is"
                                + " `protected open fun cleanBody(row: Post, html: String?): String?`"),
                clashes.toString());
    }

    @Test
    public void anEmptySectionSaysNoneAndTheReminders() {
        UpgradeSection s = new UpgradeSection();
        assertFalse(s.found());
        String text = s.render();
        assertTrue(text.startsWith("\n## Changes 3.1 makes in this project\n"), text);
        assertTrue(text.contains("### Not computed here"), text);
        s.searchCompared = false;
        assertTrue(s.render().contains("Not compared: the project has no `.elasticore/generated-base.zip`"));
        s.apiErrorsKept.add("`src/a/ShopApiErrors.java` (KEPT(yours))");
        assertTrue(s.found());
        assertTrue(item(s.render(), UpgradeSection.FIELD_ERRORS).contains("ShopApiErrors.java"));
    }

    // ---- runs

    /** The crshop domain, generated by this code with the merge on: a project 3.x generated, with its base. */
    private static File generated(String name, String architecture, String model) throws Exception {
        File p = Files.createTempDirectory(name).toFile();
        projects.add(p);
        CarriedRowTest.blueprint(p, "jpa", model, null);
        CarriedRowTest.generate(p, architecture, "java", () -> RulesGenRunner.run(new String[0]));
        assertTrue(new File(p, ".elasticore/generated-base.zip").isFile(), "a merge base");
        return p;
    }

    /** elcoreMigrationCheck over the project; what it printed. It passes. */
    private static String check(File p, String architecture) throws Exception {
        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.rules.v3",
            "elasticore.rules.v2",
            "elasticore.rules.ts",
            RulesGenRunner.PROP_MIGRATION_CHECK
        };
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        PrintStream out = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        int status;
        try {
            for (String k : keys) System.clearProperty(k);
            System.setProperty("elasticore.base.path", p.getAbsolutePath());
            System.setProperty("elasticore.architecture", architecture);
            System.setProperty("elasticore.language", "java");
            System.setProperty(RulesGenRunner.PROP_MIGRATION_CHECK, "true");
            System.setOut(new PrintStream(
                    captured, true, java.nio.charset.Charset.defaultCharset().name()));
            status = RulesGenRunner.run(new String[0]);
        } finally {
            System.setOut(out);
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
            io.elasticore.base.model.pub.rules.ModelCheck.reset();
        }
        String printed = new String(captured.toByteArray(), java.nio.charset.Charset.defaultCharset());
        out.print(printed);
        assertEquals(0, status, printed);
        return printed;
    }

    private static String report(File p) throws IOException {
        return read(new File(p, "build/elasticore/migration-check.md"));
    }

    /** The section "Changes 3.1 makes in this project", up to the next ## heading. */
    private static String section(String report) {
        int at = report.indexOf("\n## " + UpgradeSection.HEADING + "\n");
        assertTrue(at >= 0, report);
        int next = report.indexOf("\n## ", at + 4);
        return report.substring(at, next < 0 ? report.length() : next);
    }

    /** One ### item of the section, up to the next heading. */
    private static String item(String section, String title) {
        int at = section.indexOf("\n### " + title + "\n");
        assertTrue(at >= 0, title + " in " + section);
        int from = at + title.length() + 6;
        int next = section.indexOf("\n#", from);
        return section.substring(from, next < 0 ? section.length() : next);
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static File found(File dir, String name) {
        List<File> hits = new ArrayList<File>();
        collect(dir, name, hits);
        assertEquals(1, hits.size(), name + ": " + hits);
        return hits.get(0);
    }

    private static void collect(File dir, String name, List<File> hits) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) collect(f, name, hits);
            else if (f.getName().equals(name)) hits.add(f);
        }
    }

    private static Map<String, byte[]> snapshot(File root) throws IOException {
        Map<String, byte[]> files = new TreeMap<String, byte[]>();
        java.nio.file.Path base = root.toPath();
        try (java.util.stream.Stream<java.nio.file.Path> all = Files.walk(base)) {
            for (java.nio.file.Path f : all.toArray(java.nio.file.Path[]::new)) {
                if (Files.isRegularFile(f)) {
                    files.put(base.relativize(f).toString().replace('\\', '/'), Files.readAllBytes(f));
                }
            }
        }
        return files;
    }
}
