package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.pub.rules.ModelCheck;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A lifecycle command's parameter: one named as a field of the entity, of its
 * type, is kept by the generated move; any other is said, as the move cannot
 * know where it goes and dropped it without a word (issue 170).
 */
public class CommandParamKeptTest {

    private static final String MODEL = String.join(
            "\n",
            "enumeration:",
            "  CkStatus:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(3) @code",
            "    enum:",
            "      PENDING:  PND",
            "      APPROVED: APR",
            "      REJECTED: REJ",
            "",
            "entity:",
            "  CkClaim:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      claimId: long @id @sequence",
            "      status: CkStatus",
            "      rejectReason: string(500)",
            "    states:",
            "      status:",
            "        initial: PENDING",
            "        approve: PENDING -> APPROVED",
            "        reject:  PENDING -> REJECTED",
            "    commands:",
            "      reject:",
            "        rejectReason: string(500)!",
            "        note: string(100)",
            "");

    /**
     * A command that asks for the current password to confirm: the parameter
     * is named as the @password field, of its type, and must not be stored -
     * the move would write it as it came, unhashed. A @writeonly field the same.
     */
    private static final String SECRETS = String.join(
            "\n",
            "enumeration:",
            "  CkMemberStatus:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(3) @code",
            "    enum:",
            "      ACTIVE:    ACT",
            "      WITHDRAWN: WDR",
            "",
            "entity:",
            "  CkMember:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      memberId: long @id @sequence",
            "      email: string(100)",
            "      password: string(255) @password",
            "      pin: string(10) @writeonly",
            "      withdrawReason: string(200)",
            "      status: CkMemberStatus",
            "    states:",
            "      status:",
            "        initial: ACTIVE",
            "        withdraw: ACTIVE -> WITHDRAWN",
            "    commands:",
            "      withdraw:",
            "        password: string(255)",
            "        pin: string(10)",
            "        withdrawReason: string(200)",
            "        confirmText: string(20)",
            "");

    private final List<File> projects = new ArrayList<File>();

    @Test
    public void javaNeverStoresASecretFieldFromAParameter() throws Exception {
        File project = project(SECRETS);
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        assertEquals(0, run(project, "java", log));
        String withdraw = section(found(project, "CkMemberBase.java"), "public void withdraw(");
        assertFalse(withdraw.contains("this.password"), withdraw);
        assertFalse(withdraw.contains("this.pin"), withdraw);
        assertTrue(withdraw.contains("this.withdrawReason = withdrawReason;"), withdraw);
        String out = new String(log.toByteArray(), StandardCharsets.UTF_8);
        assertSaysSecrets(out);
    }

    @Test
    public void kotlinNeverStoresASecretFieldFromAParameter() throws Exception {
        File project = project(SECRETS);
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        assertEquals(0, run(project, "kotlin", log));
        String withdraw = section(found(project, "CkMemberBase.kt"), "open fun withdraw(");
        assertFalse(withdraw.contains("this.password"), withdraw);
        assertFalse(withdraw.contains("this.pin"), withdraw);
        assertTrue(withdraw.contains("this.withdrawReason = withdrawReason"), withdraw);
        assertSaysSecrets(new String(log.toByteArray(), StandardCharsets.UTF_8));
    }

    /** The move is the same rule under MyBatis and the ddd architecture. */
    @Test
    public void myBatisDddNeverStoresASecretFieldFromAParameter() throws Exception {
        File project = project(SECRETS, "mybatis");
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        assertEquals(0, run(project, "java", "ddd", log));
        String withdraw = section(found(project, "CkMemberBase.java"), "public void withdraw(");
        assertFalse(withdraw.contains("this.password"), withdraw);
        assertFalse(withdraw.contains("this.pin"), withdraw);
        assertTrue(withdraw.contains("this.withdrawReason = withdrawReason;"), withdraw);
        assertSaysSecrets(new String(log.toByteArray(), StandardCharsets.UTF_8));
    }

    private static void assertSaysSecrets(String out) {
        assertTrue(
                out.contains("CkMember.withdraw(password, pin, confirmText): the generated move does not keep"
                        + " password, pin, confirmText"),
                out);
        assertTrue(out.contains("password is a @password field: the move does not store it"), out);
        assertTrue(out.contains("hash it through PasswordHasher"), out);
        assertTrue(out.contains("pin is a @writeonly field: the move does not store it"), out);
    }

    @Test
    public void javaKeepsTheNamedParameterAndSaysTheOther() throws Exception {
        File project = project();
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        assertEquals(0, run(project, "java", log));
        String base = found(project, "CkClaimBase.java");
        String reject = section(base, "public void reject(");
        assertTrue(reject.contains("this.rejectReason = rejectReason;"), reject);
        assertFalse(reject.contains("this.note"), reject);
        // Kept after the move: a refused command keeps nothing.
        assertTrue(reject.indexOf("moveStatus(") < reject.indexOf("this.rejectReason"), reject);
        String out = new String(log.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(out.contains("CkClaim.reject(note): the generated move does not keep note"), out);
        assertFalse(out.contains("reject(rejectReason"), out);
    }

    @Test
    public void kotlinKeepsItToo() throws Exception {
        File project = project();
        assertEquals(0, run(project, "kotlin", new ByteArrayOutputStream()));
        String base = found(project, "CkClaimBase.kt");
        String reject = section(base, "open fun reject(");
        assertTrue(reject.contains("this.rejectReason = rejectReason"), reject);
    }

    /**
     * The warning says to override the command in the behavior class and keep
     * the parameter there; once that is done it is not said again (issue 229).
     */
    @Test
    public void javaOverrideInTheBehaviorClassIsNotWarned() throws Exception {
        File project = project();
        assertEquals(0, run(project, "java", new ByteArrayOutputStream()));
        File behavior = file(project, "CkClaim.java");
        String source = read(behavior);
        int end = source.lastIndexOf('}');
        write(
                behavior,
                source.substring(0, end)
                        + "    // a comment that names void approve(String x) is no override\n"
                        + "    @Override\n"
                        + "    public void reject(String rejectReason, String note) {\n"
                        + "        super.reject(rejectReason, note);\n"
                        + "    }\n"
                        + source.substring(end));
        String out = rerun(project, "java");
        assertFalse(out.contains("the generated move does not keep"), out);
    }

    @Test
    public void javaOverrideOfAnotherCommandStillWarns() throws Exception {
        File project = project();
        assertEquals(0, run(project, "java", new ByteArrayOutputStream()));
        File behavior = file(project, "CkClaim.java");
        String source = read(behavior);
        int end = source.lastIndexOf('}');
        write(
                behavior,
                source.substring(0, end)
                        + "    /* public void reject(String rejectReason, String note) - not yet */\n"
                        + "    @Override\n"
                        + "    public void approve() {\n"
                        + "        super.approve();\n"
                        + "    }\n"
                        + source.substring(end));
        String out = rerun(project, "java");
        assertTrue(out.contains("CkClaim.reject(note): the generated move does not keep note"), out);
    }

    @Test
    public void kotlinOverrideInTheBehaviorClassIsNotWarned() throws Exception {
        File project = project();
        ByteArrayOutputStream first = new ByteArrayOutputStream();
        assertEquals(0, run(project, "kotlin", first));
        String said = new String(first.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(said.contains("CkClaim.reject(note): the generated move does not keep note"), said);
        File behavior = file(project, "CkClaim.kt");
        String source = read(behavior);
        int end = source.lastIndexOf('}');
        write(
                behavior,
                source.substring(0, end)
                        + "    override fun reject(rejectReason: String, note: String?) {\n"
                        + "        super.reject(rejectReason, note)\n"
                        + "    }\n"
                        + source.substring(end));
        String out = rerun(project, "kotlin");
        assertFalse(out.contains("the generated move does not keep"), out);
    }

    // ------------------------------------------------------------------

    /** A second run in this process, as the next build would be. */
    private static String rerun(File project, String language) throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        ModelCheck.reset();
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        assertEquals(0, run(project, language, log));
        return new String(log.toByteArray(), StandardCharsets.UTF_8);
    }

    private static File file(File project, String fileName) {
        List<File> hits = new ArrayList<File>();
        collect(project, fileName, hits);
        assertEquals(1, hits.size(), fileName + " in " + project + ": " + hits);
        return hits.get(0);
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static void write(File file, String text) throws IOException {
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static String section(String source, String head) {
        int from = source.indexOf(head);
        assertTrue(from >= 0, head + "\n" + source);
        int to = source.indexOf("\n    }", from);
        return source.substring(from, to < 0 ? source.length() : to);
    }

    private File project() throws IOException {
        return project(MODEL);
    }

    private File project(String model) throws IOException {
        return project(model, "jpa");
    }

    private File project(String model, String mode) throws IOException {
        File project = Files.createTempDirectory("elcore-command").toFile();
        projects.add(project);
        File dir = new File(project, "src/main/resources/blueprint/ckdesk");
        assertTrue(new File(dir, "model").mkdirs());
        Files.write(
                new File(dir, "env.yml").toPath(),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: ckdesk",
                                "    framework: springboot",
                                "    mode: " + mode,
                                "    j2ee: jakarta",
                                "  namespace:",
                                "    base: io.acme.ckdesk",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
        return project;
    }

    private static int run(File project, String language, ByteArrayOutputStream captured) {
        return run(project, language, "hexagonal", captured);
    }

    private static int run(File project, String language, String architecture, ByteArrayOutputStream captured) {
        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.rules.v3",
            "elasticore.rules.v2",
            "elasticore.rules.ts"
        };
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        PrintStream out = System.out;
        try {
            for (String k : keys) System.clearProperty(k);
            System.setOut(new PrintStream(captured, true, "UTF-8"));
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", architecture);
            System.setProperty("elasticore.language", language);
            System.setProperty("elasticore.rules.force", "true");
            return RulesGenRunner.run(new String[0]);
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        } finally {
            System.setOut(out);
            out.print(new String(captured.toByteArray(), StandardCharsets.UTF_8));
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
        }
    }

    private static String found(File project, String fileName) throws IOException {
        List<File> hits = new ArrayList<File>();
        collect(project, fileName, hits);
        assertEquals(1, hits.size(), fileName + " in " + project + ": " + hits);
        return new String(Files.readAllBytes(hits.get(0).toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static void collect(File dir, String name, List<File> hits) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) collect(f, name, hits);
            else if (f.getName().equals(name)) hits.add(f);
        }
    }

    @AfterEach
    void clean() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        ModelCheck.reset();
        for (File project : projects) delete(project);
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
            public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
