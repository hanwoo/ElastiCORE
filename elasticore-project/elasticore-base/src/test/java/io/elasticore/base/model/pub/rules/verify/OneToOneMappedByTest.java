package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue 407: the side of a one-to-one written @OneToOne(mappedBy="...") is the
 * inverse side in the v3 JPA code - mapped by the other side's field, with no
 * column of its own - as MyBatis, MongoDB and schema.yml already read it. The
 * 2.x-compatible output keeps a column on both sides.
 */
public class OneToOneMappedByTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.rules.force",
        "elasticore.rules.v3",
        "elasticore.rules.v2",
        "elasticore.architecture",
        "elasticore.language",
        DdlConfig.DATABASES,
        DdlConfig.MIGRATION,
        "elasticore.ddl.now"
    };

    private final String[] saved = new String[KEYS.length];
    private final List<File> projects = new ArrayList<File>();

    {
        for (int i = 0; i < KEYS.length; i++) saved[i] = System.getProperty(KEYS[i]);
    }

    @AfterEach
    void clean() throws IOException {
        for (int i = 0; i < KEYS.length; i++) {
            if (saved[i] == null) System.clearProperty(KEYS[i]);
            else System.setProperty(KEYS[i], saved[i]);
        }
        for (File p : projects) delete(p.toPath());
    }

    private static String model(String mappedBy) {
        return model(mappedBy, " @cascade(PERSIST)");
    }

    private static String model(String mappedBy, String cascade) {
        return String.join(
                "\n",
                "entity:",
                "  Customer:",
                "    meta: entity @expose(20) @access(*=public)",
                "    fields:",
                "      customerId: long @id @sequence",
                "      name: string(50)!",
                "      vipProfile: VipProfile @OneToOne @cascade(ALL)",
                "",
                "  VipProfile:",
                "    meta: entity @expose(20) @access(*=public)",
                "    fields:",
                "      profileId: long @id @sequence",
                "      tier: string(20)",
                "      customer: Customer @OneToOne" + (mappedBy == null ? "" : "(mappedBy=\"" + mappedBy + "\")")
                        + cascade,
                "");
    }

    @Test
    public void theInverseSideIsMappedByTheOwningSideInJava() throws Exception {
        File project = project(model("vipProfile"));
        System.setProperty("elasticore.rules.v3", "true");
        System.setProperty(DdlConfig.DATABASES, "h2");
        String log = run(project);

        String profile = read(project, "VipProfile.java");
        assertTrue(profile.contains("@OneToOne(cascade = CascadeType.PERSIST, mappedBy = \"vipProfile\")"), profile);
        assertFalse(profile.contains("@JoinColumn"), profile);
        // The owning side is as it was.
        String customer = read(project, "Customer.java");
        assertTrue(customer.contains("@OneToOne(cascade = CascadeType.ALL)"), customer);
        assertFalse(customer.contains("mappedBy"), customer);

        String ddl = readResource(project, "schema-h2.sql");
        assertTrue(ddl.contains("vip_profile_profile_id"), ddl);
        assertFalse(ddl.contains("customer_customer_id"), ddl);
        assertFalse(log.contains("@OneToOne(mappedBy="), log);
    }

    @Test
    public void theInverseSideIsMappedByTheOwningSideInKotlin() throws Exception {
        File project = project(model("vipProfile"));
        System.setProperty("elasticore.language", "kotlin");
        run(project);

        String profile = read(project, "VipProfile.kt");
        assertTrue(profile.contains("@OneToOne(cascade = [CascadeType.PERSIST], mappedBy = \"vipProfile\")"), profile);
        assertFalse(profile.contains("@JoinColumn"), profile);
    }

    @Test
    public void theInverseSideIsMappedByTheOwningSideInAHexagon() throws Exception {
        File project = project(model("vipProfile"));
        System.setProperty("elasticore.architecture", "hexagonal");
        run(project);

        String profile = read(project, "VipProfile.java");
        assertTrue(profile.contains("mappedBy = \"vipProfile\""), profile);
        assertFalse(profile.contains("@JoinColumn"), profile);
    }

    /** A mappedBy that names no to-one back is said, and the field keeps its column as before. */
    @Test
    public void aMappedByNamingNoWayBackIsSaidAndChangesNothing() throws Exception {
        File project = project(model("vipProfil"));
        System.setProperty("elasticore.rules.v3", "true");
        String log = run(project);

        assertTrue(
                log.contains("VipProfile.customer: @OneToOne(mappedBy=\"vipProfil\") names no field of Customer;"
                        + " the field keeps a column of its own."),
                log);
        String profile = read(project, "VipProfile.java");
        assertFalse(profile.contains("mappedBy"), profile);
        assertTrue(profile.contains("@OneToOne(cascade = CascadeType.PERSIST)"), profile);
    }

    /** A required inverse side has no column to hold NOT NULL: said, and written without one. */
    @Test
    public void aRequiredInverseSideIsSaid() throws Exception {
        File project = project(
                model("vipProfile", "").replace("customer: Customer @OneToOne", "customer: Customer! @OneToOne"));
        String log = run(project);

        assertTrue(
                log.contains("VipProfile.customer: a required (!) @OneToOne(mappedBy=\"vipProfile\") is not enforced"),
                log);
        String profile = read(project, "VipProfile.java");
        assertTrue(profile.contains("@OneToOne(mappedBy = \"vipProfile\")"), profile);
        assertFalse(profile.contains("@JoinColumn"), profile);
    }

    /** A back field that is itself the inverse side holds no key either. */
    @Test
    public void aMappedByNamingAnotherInverseSideIsSaid() throws Exception {
        File project = project(model("vipProfile", "")
                .replace(
                        "vipProfile: VipProfile @OneToOne @cascade(ALL)",
                        "vipProfile: VipProfile @OneToOne(mappedBy=\"customer\")"));
        String log = run(project);

        assertTrue(log.contains("names Customer.vipProfile, which holds no key column either"), log);
        assertFalse(read(project, "VipProfile.java").contains("mappedBy"));
    }

    /** One that names a field of the other entity which is not a to-one back here is said too. */
    @Test
    public void aMappedByNamingAValueIsSaid() throws Exception {
        File project = project(model("name"));
        System.setProperty("elasticore.rules.v3", "true");
        String log = run(project);

        assertTrue(log.contains("names Customer.name, which is no to-one relation to VipProfile"), log);
        assertFalse(read(project, "VipProfile.java").contains("mappedBy"));
    }

    /**
     * The DTO's key of the other row (customerCustomerId) is not written to the inverse side: JPA
     * would drop it on save. The 2.x output, which maps a column there, still writes it.
     */
    @Test
    public void theMapperDoesNotWriteTheKeyOfTheInverseSide() throws Exception {
        File v3 = project(model("vipProfile", ""));
        System.setProperty("elasticore.rules.v3", "true");
        run(v3);
        String mapper = read(v3, "DgshopMapper.java");
        assertTrue(read(v3, "VipProfileDTO.java").contains("customerCustomerId"), "the DTO still shows the key");
        assertFalse(mapper.contains("from.getCustomerCustomerId()"), "no DTO -> entity write of the key: " + mapper);

        System.clearProperty("elasticore.rules.v3");
        System.setProperty("elasticore.rules.v2", "true");
        File twoX = project(model("vipProfile", ""));
        run(twoX);
        assertTrue(read(twoX, "DgshopMapper.java")
                .contains("to.setCustomer(em.getReference(Customer.class, from.getCustomerCustomerId()))"));
    }

    /** The 2.x-compatible output is held byte for byte: a column on both sides, as before. */
    @Test
    public void theTwoXOutputKeepsItsColumn() throws Exception {
        File project = project(model("vipProfile"));
        System.setProperty("elasticore.rules.v2", "true");
        run(project);

        String profile = read(project, "VipProfile.java");
        assertFalse(profile.contains("mappedBy"), profile);
        assertTrue(profile.contains("@OneToOne(cascade = CascadeType.PERSIST)"), profile);
    }

    /**
     * Upgrading a project whose inverse side had a column: the migration
     * drops nothing by itself - the drop waits, commented, for review.
     */
    @Test
    public void theColumnNoLongerMappedWaitsForReviewInTheMigration() throws Exception {
        File project = project(model(null));
        System.setProperty("elasticore.rules.v3", "true");
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        System.setProperty("elasticore.ddl.now", "20260101000000");
        run(project);

        Files.write(
                new File(project, "src/main/resources/blueprint/dgshop/model/model.yml").toPath(),
                model("vipProfile").getBytes(StandardCharsets.UTF_8));
        System.setProperty("elasticore.ddl.now", "20260102000000");
        run(project);

        File change = null;
        File[] h2 = new File(project, "src/main/resources/db/migration/h2").listFiles();
        assertNotNull(h2);
        for (File f : h2) if (f.getName().startsWith("V20260102000000__")) change = f;
        assertNotNull(change, "the change's migration");
        String sql = new String(Files.readAllBytes(change.toPath()), StandardCharsets.UTF_8);
        assertTrue(sql.contains("-- ALTER TABLE vip_profile DROP COLUMN customer_customer_id;"), sql);
    }

    // ---- helpers -----------------------------------------------------------------------

    private String run(File project) throws Exception {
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
        assertEquals(0, code, log);
        return log;
    }

    private File project(String model) throws IOException {
        File dir = Files.createTempDirectory("elcore-o2o").toFile();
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
                                "    mode: jpa",
                                "    j2ee: jakarta",
                                "  namespace:",
                                "    base: io.acme.dgshop",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(blueprint, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
        return dir;
    }

    private static String read(File project, String name) throws IOException {
        Path p = findUnder(new File(project, "src/main"), name);
        assertNotNull(p, name + " was not written");
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    private static String readResource(File project, String name) throws IOException {
        Path p = findUnder(new File(project, "src/main/resources"), name);
        assertNotNull(p, name + " was not written");
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    private static Path findUnder(File root, String name) throws IOException {
        if (!root.isDirectory()) return null;
        try (Stream<Path> all = Files.walk(root.toPath())) {
            return all.filter(p -> p.getFileName().toString().equals(name))
                    .findFirst()
                    .orElse(null);
        }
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
