package io.elasticore.base.model.pub.rules.verify;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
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
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue 320: states: in the layered architecture. Each move is a command of the CoreService - the row loaded,
 * accessWrite with the command's name, the state checked (409), the move, the @stamp times, a hook per move, the
 * save - served as POST /{id}/command and offered by the TypeScript client; the state and the stamps are read-only
 * in requests; delete: refuses a delete in any other state, by id and by search. In each layered mode: JPA, MyBatis
 * and MongoDB, Java and Kotlin. What is left out is said.
 */
public class LayeredLifecycleTest {

    private static final String ENUMS = String.join(
            "\n",
            "enumeration:",
            "  DeviceStatus:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(10) @code",
            "      label: string(50)",
            "    enum:",
            "      REQUESTED: REQUESTED, Requested",
            "      APPROVED: APPROVED, Approved",
            "      REJECTED: REJECTED, Rejected",
            "      REVOKED: REVOKED, Revoked",
            "  FeeStatus:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(3) @code",
            "    enum:",
            "      DUE:  DUE",
            "      PAID: PAD",
            "      VOID: VOD",
            "");

    /**
     * Device: two lifecycles, a move from two states, a command (revoke) of both, a stamp per lifecycle, a delete
     * guard, and a move (reject) commands: gives a parameter. Gadget has no service; Panel is @readonly; Base is an
     * abstract parent with a stamp and no states:.
     */
    private static final String MODEL = ENUMS
            + String.join(
                    "\n",
                    "entity:",
                    "  Device:",
                    "    meta: entity @root @editable @expose(20) @access(read=user, create=user, update=user, approve=admin)",
                    "    fields:",
                    "      deviceId:   long @id @sequence",
                    "      deviceKey:  string(128)! @notblank",
                    "      status:     DeviceStatus!",
                    "      fee:        FeeStatus",
                    "      approvedAt: timestamp @stamp(APPROVED)",
                    "      paidOn:     date @stamp(PAID)",
                    "    states:",
                    "      status:",
                    "        initial: REQUESTED",
                    "        approve: REQUESTED -> APPROVED",
                    "        reject:  REQUESTED -> REJECTED",
                    "        revoke:  REQUESTED, APPROVED -> REVOKED",
                    "        delete:  REJECTED, REVOKED",
                    "      fee:",
                    "        initial: DUE",
                    "        pay:     DUE -> PAID",
                    "        revoke:  DUE, PAID -> VOID",
                    "    commands:",
                    "      reject:",
                    "        reason: string(200)",
                    "  Gadget:",
                    "    meta: entity",
                    "    fields:",
                    "      gadgetId: long @id @sequence",
                    "      status:   DeviceStatus",
                    "    states:",
                    "      status:",
                    "        initial: REQUESTED",
                    "        approve: REQUESTED -> APPROVED",
                    "  Panel:",
                    "    meta: entity @root @expose(20) @readonly",
                    "    fields:",
                    "      panelId: long @id @sequence",
                    "      status:  DeviceStatus",
                    "    states:",
                    "      status:",
                    "        initial: REQUESTED",
                    "        approve: REQUESTED -> APPROVED",
                    "");

    /** A layered entity without states: - its service, controller and DTO are what they were. */
    private static final String PLAIN = String.join(
            "\n",
            "entity:",
            "  Plain:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      plainId: long @id @sequence",
            "      name:    string(30)",
            "");

    /** The modes the layered bundles write: persistence, language, the key the model gives Device. */
    private static final String[][] MODES = {
        {"jpa", "java"}, {"jpa", "kotlin"}, {"mybatis", "java"}, {"mongo", "java"}, {"mongo", "kotlin"},
    };

    private static String model(String mode) {
        // A MongoDB document is keyed by a string here, as the other MongoDB tests key it.
        return "mongo".equals(mode)
                ? MODEL.replace("deviceId:   long @id @sequence", "deviceId:   string(36) @id")
                : MODEL;
    }

    @Test
    @DisplayName("each layered mode: a command per move in the CoreService, with its check, stamps, hook and save")
    public void eachModeWritesTheCommandsInTheCoreService() throws Exception {
        for (String[] mode : MODES) {
            String what = String.join("/", mode);
            boolean kt = "kotlin".equals(mode[1]);
            File project = project(mode[0], model(mode[0]));
            String log = generate(project, mode[1]);
            String service = squeezed(find(project, "DeviceCoreService." + (kt ? "kt" : "java")));
            String id = "mongo".equals(mode[0]) ? (kt ? "String" : "String") : "Long";
            String end = kt ? "" : ";";

            // The command: loaded, who may give it, the state checked, moved, stamped, the hook, saved.
            assertTrue(
                    service.contains(
                            kt
                                    ? "fun approve(deviceId: " + id + "): DeviceDTO? {"
                                    : "public DeviceDTO approve(" + id + " deviceId) {"),
                    what + "\n" + service);
            assertTrue(service.contains("accessWrite(entity, \"approve\")" + end), what + "\n" + service);
            assertTrue(
                    service.contains("requireStatus(entity, \"approve\", DeviceStatus.REQUESTED)" + end),
                    what + "\n" + service);
            assertTrue(
                    service.contains(
                            kt
                                    ? "entity.status = DeviceStatus.APPROVED\nentity.approvedAt = java.time.Instant.now()\n"
                                            + "onApprove(entity)"
                                    : "entity.setStatus(DeviceStatus.APPROVED);\nentity.setApprovedAt(java.time.Instant.now());\n"
                                            + "onApprove(entity);"),
                    what + "\n" + service);
            assertTrue(
                    service.contains(
                            kt
                                    ? "protected open fun onApprove(entity: Device) {"
                                    : "protected void onApprove(Device entity) {"),
                    what + "\n" + service);
            // A move from two states; a command of two lifecycles checks both before either moves.
            assertTrue(
                    service.contains("requireStatus(entity, \"revoke\", DeviceStatus.REQUESTED, DeviceStatus.APPROVED)"
                            + end + "\nrequireFee(entity, \"revoke\", FeeStatus.DUE, FeeStatus.PAID)" + end),
                    what + "\n" + service);
            assertTrue(
                    service.contains(
                            kt
                                    ? "entity.status = DeviceStatus.REVOKED\nentity.fee = FeeStatus.VOID\nonRevoke(entity)"
                                    : "entity.setStatus(DeviceStatus.REVOKED);\nentity.setFee(FeeStatus.VOID);\nonRevoke(entity);"),
                    what + "\n" + service);
            assertTrue(
                    service.contains(
                            kt
                                    ? "entity.paidOn = java.time.LocalDate.now()"
                                    : "entity.setPaidOn(java.time.LocalDate.now());"),
                    what + "\n" + service);
            // The refusal: 409 by the code the DDD rule sets use.
            assertTrue(
                    service.contains("InvariantViolationException(\"state.Device.status.\" + command,"),
                    what + "\n" + service);
            // The store's own save.
            if ("mybatis".equals(mode[0])) {
                assertTrue(service.contains("write(entity);\nreturn PetMapper.toDTO(loaded("), what + "\n" + service);
            } else if ("mongo".equals(mode[0])) {
                assertTrue(service.contains("return PetMapper.toDTO(write(entity))" + end), what + "\n" + service);
            } else {
                assertTrue(service.contains("return PetMapper.toDTO(helper"), what + "\n" + service);
            }
            // A move commands: gives parameters is not written, and said.
            assertFalse(service.contains("onReject"), what + "\n" + service);
            assertTrue(
                    log.contains("[Pet] Device.reject: states.status moves it, and commands: gives it parameters"),
                    what + "\n" + log);
            // Nothing says states: is not enforced.
            assertFalse(log.contains("Device declares states:"), what + "\n" + log);
            assertFalse(log.contains("declares commands:"), what + "\n" + log);
            // The delete guard: by id, and every row a search found, before any is deleted.
            assertTrue(service.contains("checkDeletable("), what + "\n" + service);
            assertTrue(
                    service.contains("InvariantViolationException(\"state.Device.status.delete\","),
                    what + "\n" + service);
            assertTrue(
                    service.contains(
                            kt
                                    ? "for (row in found) checkDeletable(row)"
                                    : "for (Device row : found) checkDeletable(row);"),
                    what + "\n" + service);
            assertTrue(
                    service.contains(kt ? ".ifPresent { checkDeletable(it) }" : ".ifPresent(this::checkDeletable);"),
                    what + "\n" + service);
        }
    }

    @Test
    @DisplayName("each layered mode: POST /{id}/command, the state and stamps read-only, the initial state")
    public void eachModeServesTheCommandsAndKeepsTheStateOutOfRequests() throws Exception {
        for (String[] mode : MODES) {
            String what = String.join("/", mode);
            boolean kt = "kotlin".equals(mode[1]);
            String ext = kt ? "kt" : "java";
            File project = project(mode[0], model(mode[0]));
            generate(project, mode[1]);
            String controller = squeezed(find(project, "DeviceController." + ext));
            assertTrue(controller.contains("@PostMapping(\"/{deviceId}/approve\")"), what + "\n" + controller);
            assertTrue(controller.contains("return deviceService.approve(deviceId)"), what + "\n" + controller);
            assertTrue(controller.contains("@PostMapping(\"/{deviceId}/revoke\")"), what + "\n" + controller);
            assertFalse(controller.contains("/reject"), what + "\n" + controller);
            // @readonly: no command; no service, no controller at all.
            assertFalse(squeezed(find(project, "PanelController." + ext)).contains("approve"), what);
            assertFalse(squeezed(find(project, "PanelCoreService." + ext)).contains("approve"), what);

            String dto = squeezed(find(project, "DeviceDTO." + ext));
            assertTrue(
                    dto.matches("(?s).*@JsonProperty\\(access ?= ?JsonProperty.Access.READ_ONLY\\)[^;]*\\bstatus\\b.*"),
                    what + "\n" + dto);
            assertTrue(
                    dto.matches(
                            "(?s).*@JsonProperty\\(access ?= ?JsonProperty.Access.READ_ONLY\\)[^;]*\\bapprovedAt\\b.*"),
                    what + "\n" + dto);
            // Required in the model, not asked of a request that cannot send it.
            assertFalse(dto.matches("(?s).*@NotNull[^;]*\\bstatus\\b.*"), what + "\n" + dto);

            String entity = squeezed(find(project, "Device." + ext));
            assertTrue(entity.contains("DeviceStatus.REQUESTED"), what + "\n" + entity);
            assertTrue(entity.contains("FeeStatus.DUE"), what + "\n" + entity);

            // The mapper does not write them from a DTO.
            String mapper = squeezed(find(project, "PetMapper." + ext));
            assertFalse(
                    mapper.contains(kt ? "entity.status = dto.status" : "entity.setStatus(dto.getStatus())"),
                    what + "\n" + mapper);
            assertFalse(mapper.contains(kt ? "approvedAt = dto." : "setApprovedAt(dto."), what + "\n" + mapper);
            // As the mapper writes a field - setVal(from.x, to::setX) - in the DTO-to-entity direction: deviceKey
            // is written, the state and the stamp are not.
            String back = between(
                    mapper,
                    kt ? "from: DeviceDTO" : "mapping(DeviceDTO from, Device to",
                    kt ? "fun toEntity(" : "toEntity(DeviceDTO from)");
            assertTrue(back.contains(kt ? "{ v -> to.deviceKey = v }" : "to::setDeviceKey"), what + "\n" + back);
            assertFalse(back.contains(kt ? "{ v -> to.status = v }" : "to::setStatus"), what + "\n" + back);
            assertFalse(back.contains(kt ? "{ v -> to.approvedAt = v }" : "to::setApprovedAt"), what + "\n" + back);
        }
    }

    /** The text from the first start marker to the first end marker after it. */
    private static String between(String text, String start, String end) {
        int from = text.indexOf(start);
        assertTrue(from >= 0, "no " + start + " in\n" + text);
        int to = text.indexOf(end, from);
        assertTrue(to >= 0, "no " + end + " after " + start + " in\n" + text);
        return text.substring(from, to);
    }

    @Test
    @DisplayName("the TypeScript client of a layered server offers its moves and asks whether each may be given")
    public void theClientOffersTheMoves() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis", "mongo"}) {
            File project = project(mode, model(mode));
            generate(project, "java");
            generate(project, "java", "elasticore.rules.ts=true");
            String api = squeezed(read(new File(project, "src/main/ts/DeviceApi.ts")));
            assertTrue(api.contains("import { DeviceStatus } from './DeviceStatus';"), mode + api);
            assertTrue(
                    api.contains("export function canApprove(value: DeviceDTO | null | undefined): boolean {"),
                    mode + api);
            assertTrue(api.contains("return value != null && (value.status === DeviceStatus.REQUESTED);"), mode + api);
            assertTrue(api.contains("export async function approve(deviceId: "), mode + api);
            assertTrue(api.contains("'/approve', undefined, init)"), mode + api);
            assertTrue(api.contains("export function canDelete("), mode + api);
            assertFalse(api.contains("canReject"), mode + api);
            assertFalse(api.contains("'/reject'"), mode + api);
            String dto = read(new File(project, "src/main/ts/DeviceDTO.ts"));
            assertTrue(dto.matches("(?s).*\\bapprovedAt: \\{[^}]*readOnly: true.*"), mode + dto);
            assertTrue(dto.matches("(?s).*\\bstatus: \\{[^}]*readOnly: true.*"), mode + dto);
        }
    }

    @Test
    @DisplayName("GraphQL: one mutation per move, as the DDD rule sets write the commands")
    public void graphQlHasAMutationPerMove() throws Exception {
        for (String[] mode : new String[][] {{"jpa", "java"}, {"jpa", "kotlin"}}) {
            boolean kt = "kotlin".equals(mode[1]);
            File project = project(mode[0], MODEL, "    graphql:\n      enable: true\n");
            generate(project, mode[1]);
            String graphql = squeezed(find(project, "DeviceGraphQlController." + (kt ? "kt" : "java")));
            assertTrue(graphql.contains("@MutationMapping(\"approveDevice\")"), graphql);
            assertTrue(
                    graphql.contains(kt ? "= service.approve(deviceId)" : "return service.approve(deviceId);"),
                    graphql);
            assertFalse(graphql.contains("rejectDevice"), graphql);
        }
    }

    @Test
    @DisplayName("what is not written is said: no service, @readonly, a stamp without states:")
    public void whatIsNotWrittenIsSaid() throws Exception {
        String model = MODEL
                + String.join(
                        "\n",
                        "  Base:",
                        "    meta: entity @abstract",
                        "    fields:",
                        "      postedAt: timestamp @stamp(APPROVED)",
                        "");
        String log = generate(project("jpa", model), "java");
        assertTrue(
                log.contains("[Pet] Gadget states.status: Gadget has no service to write them in (@expose or @service),"
                        + " so its commands, @stamp and the delete: guard are not written; Gadget gets its initial state"
                        + " only."),
                log);
        assertTrue(log.contains("[Pet] Panel states.status: Panel is @readonly, and no command changes it"), log);
        assertTrue(
                log.contains("[Pet] Base.postedAt @stamp: Base has no states:; it is stamped only by an entity that"
                        + " extends Base, declares states: and moves into the state."),
                log);
    }

    @Test
    @DisplayName("a layered entity without states: generates what it did")
    public void anEntityWithoutStatesIsAsItWas() throws Exception {
        for (String[] mode : MODES) {
            boolean kt = "kotlin".equals(mode[1]);
            String model = "mongo".equals(mode[0]) ? PLAIN.replace("long @id @sequence", "string(36) @id") : PLAIN;
            File project = project(mode[0], model);
            generate(project, mode[1]);
            String service = read(find(project, "PlainCoreService." + (kt ? "kt" : "java")));
            assertFalse(service.contains("checkDeletable"), service);
            assertFalse(service.contains("require"), service);
            assertFalse(service.contains("${deleteFound}"), service);
            assertFalse(read(find(project, "PlainController." + (kt ? "kt" : "java")))
                    .contains("/{plainId}/"));
        }
    }

    @Test
    @DisplayName("ddd-state added to a layered bundle: not a plain layered selection - no command, the old warning")
    public void dddStateAddedIsNotPlainLayered() throws Exception {
        File project = project("jpa", MODEL);
        String log = generate(project, "java", "elasticore.publisher.rules.add=ddd-state");
        assertFalse(read(find(project, "DeviceCoreService.java")).contains("approve("));
        assertFalse(read(find(project, "DeviceController.java")).contains("/approve"));
        assertTrue(log.contains("written only for a root with a behaviour class"), log);
    }

    @Test
    @DisplayName("ddd-state and ddd-invariant added: the entity calls no check it does not have")
    public void anInvariantRemovalDoesNotCallACheckTheEntityHasNot() throws Exception {
        File project = project(
                "jpa",
                MODEL.replace(
                        "deviceKey:  string(128)! @notblank",
                        "deviceKey:  string(128)! @notblank\n      rank:       int @min(1)"));
        generate(project, "java", "elasticore.publisher.rules.add=ddd-state,ddd-invariant");
        String entity = read(find(project, "Device.java"));
        assertFalse(entity.contains("checkDeletable"), entity);
        // Not a plain layered selection: the CoreService writes no lifecycle either.
        assertFalse(read(find(project, "DeviceCoreService.java")).contains("checkDeletable"));
    }

    /** The Kotlin composition the rule guide shows: a layered bundle plus domain-model rule sets. */
    private static final String KOTLIN_COMPOSED =
            "    publisher:\n      rules: [jpa-springboot-kt, ddd-aggregate, ddd-reference, ddd-value-object-kt]\n";

    @Test
    @DisplayName("a layered bundle composed with ddd-* rule sets generates what it did: no command, the old warning")
    public void aComposedListIsNotPlainLayered() throws Exception {
        File project = project("jpa", MODEL, KOTLIN_COMPOSED);
        String log = generate(project, "kotlin");
        String service = read(find(project, "DeviceCoreService.kt"));
        assertFalse(service.contains("fun approve("), service);
        assertFalse(service.contains("checkDeletable"), service);
        assertFalse(read(find(project, "DeviceController.kt")).contains("/approve"));
        assertFalse(read(find(project, "DeviceDTO.kt")).contains("READ_ONLY"));
        assertTrue(
                log.contains("Device declares states: and @stamp (ddd-state), which the selected rules do not enforce"),
                log);
        generate(project, "kotlin", "elasticore.rules.ts=true");
        String api = read(new File(project, "src/main/ts/DeviceApi.ts"));
        assertFalse(api.contains("approve("), api);
    }

    @Test
    @DisplayName("a state enum another domain declares is written in full in the CoreService")
    public void aStateEnumOfAnotherDomainIsQualified() throws Exception {
        anotherDomainsEnum("", "com.acme.ref.entity");
    }

    @Test
    @DisplayName("a state enum of another domain is written in that domain's enumeration namespace, where it names one")
    public void aStateEnumOfAnotherDomainTakesItsEnumerationNamespace() throws Exception {
        anotherDomainsEnum("    enumeration: com.acme.ref.enums\n", "com.acme.ref.enums");
    }

    private void anotherDomainsEnum(String enumNamespace, String pkg) throws Exception {
        String model = MODEL.replace(ENUMS, "")
                .replace("      status:     DeviceStatus!", "      status:     RefStatus!")
                .replaceAll("DeviceStatus", "RefStatus");
        File project = project("jpa", model);
        File ref = new File(project, "src/main/resources/blueprint/ref");
        assertTrue(new File(ref, "model").mkdirs());
        Files.write(
                new File(ref, "env.yml").toPath(),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: ref",
                                "    framework: springboot",
                                "    mode: jpa",
                                "    j2ee: jakarta",
                                "  namespace:",
                                "    entity: com.acme.ref.entity",
                                "    dto: com.acme.ref.dto",
                                "    repository: com.acme.ref.repository",
                                "    service: com.acme.ref.service",
                                "    control: com.acme.ref.controller",
                                enumNamespace)
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(
                new File(ref, "model/model.yml").toPath(),
                ENUMS.replace("DeviceStatus", "RefStatus").getBytes(StandardCharsets.UTF_8));
        generate(project, "java");
        String service = read(find(project, "DeviceCoreService.java"));
        assertTrue(service.contains("requireStatus(entity, \"approve\", " + pkg + ".RefStatus.REQUESTED);"), service);
        assertTrue(service.contains(pkg + ".RefStatus... from"), service);
    }

    @Test
    @DisplayName("hexagonal: a split root's generated service test is as it was - no state set by the layered rules")
    public void aSplitRootsServiceTestIsNotTouched() throws Exception {
        File project = project("jpa", MODEL.replace("@root @editable", "@root"), "    testCode: \"true\"\n");
        generate(project, "java", "elasticore.architecture=hexagonal");
        try (Stream<Path> walk = Files.walk(project.toPath())) {
            List<Path> tests = new ArrayList<Path>();
            // Whatever tests the hexagonal run writes (none for a split root today), none sets a state for the guard.
            walk.filter(p -> p.toString().endsWith("Test.java")).forEach(tests::add);
            for (Path t : tests) assertFalse(read(t.toFile()).contains("states: delete"), t.toString());
        }
        assertFalse(read(find(project, "DeviceCoreService.java")).contains("checkDeletable"));
    }

    // ---- the exact output, branch by branch -----------------------------------------
    //
    // Each test below generates one mode and compares whole lines of what it writes, so that a branch of the
    // generator written the other way round shows as a different line.

    /**
     * MODEL with what the other branches need: a stamp only an unwritten move enters (Device.rejectedAt), an
     * entity without @access whose state has a @default and that is never deleted (Note), and one with two keys
     * (Lot).
     */
    private static final String OUT = MODEL.replace(
                    "      paidOn:     date @stamp(PAID)\n",
                    "      paidOn:     date @stamp(PAID)\n      rejectedAt: timestamp @stamp(REJECTED)\n")
            + String.join(
                    "\n",
                    "  Note:",
                    "    meta: entity @root @expose(20)",
                    "    fields:",
                    "      noteId:   long @id @sequence",
                    "      status:   DeviceStatus @default(DeviceStatus.APPROVED)",
                    "      closedAt: timestamp @stamp(REJECTED)",
                    "    states:",
                    "      status:",
                    "        initial: REQUESTED",
                    "        close:   REQUESTED -> REJECTED",
                    "        delete:  []",
                    "  Lot:",
                    "    meta: entity @root @expose(20)",
                    "    fields:",
                    "      lotA:   string(10) @id",
                    "      lotB:   string(10) @id",
                    "      status: DeviceStatus",
                    "    states:",
                    "      status:",
                    "        initial: REQUESTED",
                    "        approve: REQUESTED -> APPROVED",
                    "");

    /** The JPA Java command, its check and its delete guard, line for line. */
    private static final String JPA_APPROVE = lines(
            "/**",
            "* The approve command: status REQUESTED -> APPROVED, as the DSL's states say.",
            "*",
            "* Loads the Device (404), checks who may give it (@access(approve=...)) and the state it is in (409),",
            "* moves it, stamps approvedAt, calls onApprove and saves it. To do more, override onApprove in DeviceService.",
            "*/",
            "@Transactional",
            "public DeviceDTO approve(Long deviceId) {",
            "Device entity = helper.getDevice().findById(deviceId)",
            ".orElseThrow(() -> new EntityNotFoundException(\"Device \" + deviceId + \" not found\"));",
            "accessWrite(entity, \"approve\");",
            "try {",
            "requireStatus(entity, \"approve\", DeviceStatus.REQUESTED);",
            "entity.setStatus(DeviceStatus.APPROVED);",
            "entity.setApprovedAt(java.time.Instant.now());",
            "onApprove(entity);",
            "return PetMapper.toDTO(helper.getDevice().save(entity));",
            "} catch (RuntimeException refused) {",
            "throw io.elasticore.springboot3.entity.RefusedWrite.discard(helper.getEntityManager(), entity, refused);",
            "}",
            "}",
            "",
            "/** Called by approve once the Device has moved, before it is saved. Empty; override it in DeviceService. */",
            "protected void onApprove(Device entity) {",
            "}");

    private static final String JAVA_REQUIRE = lines(
            "/**",
            "* Refuses the command unless status is a state it starts in: 409, and the row stays as it is.",
            "*",
            "* Lifecycle of status (DeviceStatus), from the DSL's states:",
            "*   start:  REQUESTED",
            "*   approve: REQUESTED -> APPROVED",
            "*   reject: REQUESTED -> REJECTED",
            "*   revoke: REQUESTED, APPROVED -> REVOKED  (with fee)",
            "*   end:    REJECTED, REVOKED - no command leaves them",
            "*   stamp:  approvedAt - the time it last entered APPROVED",
            "*   stamp:  rejectedAt - the time it last entered REJECTED",
            "*/",
            "protected void requireStatus(Device entity, String command, DeviceStatus... from) {",
            "for (DeviceStatus allowed : from) {",
            "if (allowed == entity.getStatus()) return;",
            "}",
            "throw new io.elasticore.springboot3.validation.InvariantViolationException(\"state.Device.status.\" + command,",
            "\"Device cannot \" + command + \" when status is \" + entity.getStatus() + \"; it must be \""
                    + " + java.util.Arrays.toString(from),",
            "String.valueOf(entity.getStatus()), java.util.Arrays.toString(from),",
            "io.elasticore.springboot3.validation.Label.of(\"Device.status\"),"
                    + " io.elasticore.springboot3.validation.Label.of(\"Device\"),"
                    + " io.elasticore.springboot3.validation.Label.of(\"DeviceStatus\", entity.getStatus()),"
                    + " io.elasticore.springboot3.validation.Label.listOf(\"DeviceStatus\", from));",
            "}");

    private static final String JAVA_DELETABLE = lines(
            "/** Refuses deleting a Device in a state its lifecycle does not name (states: delete): 409, and the row stays. */",
            "protected void checkDeletable(Device entity) {",
            "if (!(entity.getStatus() == DeviceStatus.REJECTED || entity.getStatus() == DeviceStatus.REVOKED))",
            "throw new io.elasticore.springboot3.validation.InvariantViolationException(\"state.Device.status.delete\",",
            "\"Device cannot be deleted when status is \" + entity.getStatus() + \"; it must be [REJECTED, REVOKED]\",",
            "String.valueOf(entity.getStatus()), \"[REJECTED, REVOKED]\",",
            "io.elasticore.springboot3.validation.Label.of(\"Device.status\"),"
                    + " io.elasticore.springboot3.validation.Label.of(\"Device\"),"
                    + " io.elasticore.springboot3.validation.Label.of(\"DeviceStatus\", entity.getStatus()),"
                    + " io.elasticore.springboot3.validation.Label.listOf(\"DeviceStatus\", DeviceStatus.REJECTED,"
                    + " DeviceStatus.REVOKED));",
            "}");

    private static String lines(String... lines) {
        return String.join("\n", lines);
    }

    @Test
    @DisplayName("JPA Java: the command, its check, the delete guard and its calls, the endpoint, line for line")
    public void jpaJavaLineForLine() throws Exception {
        File project = project("jpa", OUT);
        String log = generate(project, "java");
        String service = squeezed(find(project, "DeviceCoreService.java"));
        assertTrue(service.contains(JPA_APPROVE), service);
        assertTrue(service.contains(JAVA_REQUIRE), service);
        assertTrue(service.contains(JAVA_DELETABLE), service);
        // The lifecycle said in the check's comment: a move from two states, the one another lifecycle shares.
        assertTrue(service.contains("*   revoke: REQUESTED, APPROVED -> REVOKED  (with fee)\n"), service);
        // A command of two lifecycles: no stamp, so its comment says none.
        assertTrue(service.contains("* moves it, calls onRevoke and saves it."), service);
        // The delete guard by id, after the access check and before the delete; by search, every row first.
        assertTrue(
                service.contains(lines(
                        "helper.getDevice().findById(deviceId).ifPresent(e -> accessWrite(e, \"delete\"));",
                        "helper.getDevice().findById(deviceId).ifPresent(this::checkDeletable);",
                        "helper.getDevice().findById(deviceId).ifPresent(helper.getDevice()::delete);")),
                service);
        assertTrue(
                service.contains(lines(
                        "List<Device> found = helper.getDevice().findAll(specification);",
                        "for (Device row : found) checkDeletable(row);",
                        "for (Device each : found) {")),
                service);
        // Each move is a 409 the API can say: the message bundle has its code.
        String messages = read(find(project, "pet-messages.properties"));
        assertTrue(
                messages.contains("state.Device.status.approve={3} cannot approve when {2} is {4}; it must be {5}"),
                messages);
        assertTrue(
                messages.contains("state.Device.status.delete={3} cannot be deleted when {2} is {4}; it must be {5}"),
                messages);

        String controller = squeezed(find(project, "DeviceController.java"));
        assertTrue(
                controller.contains(lines(
                        "@Operation(summary = \"Device: approve\")",
                        "@PostMapping(\"/{deviceId}/approve\")",
                        "public DeviceDTO approve(@PathVariable(\"deviceId\") Long deviceId) {",
                        "return deviceService.approve(deviceId);",
                        "}")),
                controller);

        // No @access: no access check, and the comment does not speak of one.
        String note = squeezed(find(project, "NoteCoreService.java"));
        assertTrue(
                note.contains(
                        lines(
                                "* Loads the Note (404), checks the state it is in (409),",
                                "* moves it, stamps closedAt, calls onClose and saves it. To do more, override onClose in NoteService.")),
                note);
        assertFalse(note.contains("accessWrite"), note);
        // delete: [] - no state may be deleted.
        assertTrue(note.contains("if (!(false))"), note);
        assertTrue(note.contains("io.elasticore.springboot3.validation.Label.listOf(\"DeviceStatus\"));"), note);
        // @default and an initial state: the initial one is kept, and said.
        assertTrue(read(find(project, "Note.java")).contains("DeviceStatus.REQUESTED"));
        assertTrue(
                log.contains(
                        "[Pet] Note.status has @default and states.status.initial; the initial state (REQUESTED) is"
                                + " the one kept."),
                log);
        // Two keys: said, not written.
        assertTrue(
                log.contains("[Pet] Lot states.status: a command names its row by a single key, and Lot has 2, so its"
                        + " commands, @stamp and the delete: guard are not written; Lot gets its initial state only."),
                log);
        assertFalse(read(find(project, "LotCoreService.java")).contains("approve("));
        // A stamp only the unwritten reject enters.
        assertTrue(
                log.contains("[Pet] Device.rejectedAt @stamp(REJECTED): only a move that is not written in layered"
                        + " enters REJECTED, so the field is never stamped."),
                log);
        // A stamp some written move enters is not said.
        assertFalse(log.contains("Device.approvedAt @stamp(APPROVED): only a move"), log);
        assertFalse(log.contains("Note.closedAt @stamp"), log);
    }

    @Test
    @DisplayName("MyBatis Java: the command reads its row with its collections, writes it and reads it back")
    public void myBatisLineForLine() throws Exception {
        File project = project("mybatis", MODEL);
        generate(project, "java");
        String service = squeezed(find(project, "DeviceCoreService.java"));
        assertTrue(
                service.contains(lines(
                        "@Transactional",
                        "public DeviceDTO approve(Long deviceId) {",
                        "Device entity = helper.getDevice().findById(deviceId).map(this::loaded)",
                        ".orElseThrow(() -> new EntityNotFoundException(\"Device \" + deviceId + \" not found\"));",
                        "accessWrite(entity, \"approve\");",
                        "try {",
                        "requireStatus(entity, \"approve\", DeviceStatus.REQUESTED);",
                        "entity.setStatus(DeviceStatus.APPROVED);",
                        "entity.setApprovedAt(java.time.Instant.now());",
                        "onApprove(entity);",
                        "write(entity);",
                        "return PetMapper.toDTO(loaded(helper.getDevice().findById(entity.getDeviceId()).orElse(entity)));",
                        "} catch (RuntimeException refused) {",
                        "throw io.elasticore.springboot3.mybatis.RefusedWrite.discard(refused);",
                        "}",
                        "}")),
                service);
        assertTrue(
                service.contains(lines(
                        "helper.getDevice().findById(deviceId).ifPresent(e -> accessWrite(e, \"delete\"));",
                        "helper.getDevice().findById(deviceId).ifPresent(this::checkDeletable);",
                        "deleteRow(deviceId);")),
                service);
    }

    /** MongoDB with @deleted: the reads leave a deleted document out, and there is no transaction. */
    private static final String MONGO = model("mongo")
            .replace(
                    "      paidOn:     date @stamp(PAID)\n",
                    "      paidOn:     date @stamp(PAID)\n      retiredAt:  timestamp @deleted\n");

    @Test
    @DisplayName("MongoDB Java: the command reads a live document, writes it whole, and has no transaction")
    public void mongoJavaLineForLine() throws Exception {
        File project = project("mongo", MONGO);
        generate(project, "java");
        String service = squeezed(find(project, "DeviceCoreService.java"));
        assertTrue(
                service.contains(lines(
                        "*/",
                        "public DeviceDTO approve(String deviceId) {",
                        "Device entity = helper.getDevice().findById(deviceId).filter(e -> e.getRetiredAt() == null)",
                        ".orElseThrow(() -> new NotFoundException(\"Device \" + deviceId + \" not found\"));",
                        "accessWrite(entity, \"approve\");",
                        "requireStatus(entity, \"approve\", DeviceStatus.REQUESTED);",
                        "entity.setStatus(DeviceStatus.APPROVED);",
                        "entity.setApprovedAt(java.time.Instant.now());",
                        "onApprove(entity);",
                        "return PetMapper.toDTO(write(entity));",
                        "}")),
                service);
        assertTrue(
                service.contains(
                        "helper.getDevice().findById(deviceId).filter(e -> e.getRetiredAt() == null).ifPresent(this::checkDeletable);"),
                service);
        assertTrue(
                service.contains(lines(
                        "List<Device> found = mongo.find(query(searchDTO, ownedOnly()), Device.class);",
                        "for (Device row : found) checkDeletable(row);")),
                service);
    }

    @Test
    @DisplayName("Kotlin JPA: the command, its check and the endpoint, line for line")
    public void kotlinJpaLineForLine() throws Exception {
        File project = project("jpa", MODEL);
        generate(project, "kotlin");
        String service = squeezed(find(project, "DeviceCoreService.kt"));
        assertTrue(
                service.contains(lines(
                        "@Transactional",
                        "open fun approve(deviceId: Long): DeviceDTO? {",
                        "val entity = helper.device.findById(deviceId)",
                        ".orElseThrow { EntityNotFoundException(\"Device \" + deviceId + \" not found\") }",
                        "accessWrite(entity, \"approve\")",
                        "try {",
                        "requireStatus(entity, \"approve\", DeviceStatus.REQUESTED)",
                        "entity.status = DeviceStatus.APPROVED",
                        "entity.approvedAt = java.time.Instant.now()",
                        "onApprove(entity)",
                        "return PetMapper.toDTO(helper.device.save(entity))",
                        "} catch (refused: RuntimeException) {",
                        "throw io.elasticore.springboot3.entity.RefusedWrite.discard(helper.entityManager, entity, refused)",
                        "}",
                        "}",
                        "",
                        "/** Called by approve once the Device has moved, before it is saved. Empty; override it in DeviceService. */",
                        "protected open fun onApprove(entity: Device) {",
                        "}")),
                service);
        assertTrue(
                service.contains(lines(
                        "protected fun requireStatus(entity: Device, command: String, vararg from: DeviceStatus) {",
                        "if (entity.status !in from)",
                        "throw io.elasticore.springboot3.validation.InvariantViolationException(\"state.Device.status.\" + command,",
                        "\"Device cannot \" + command + \" when status is \" + entity.status + \"; it must be \""
                                + " + from.joinToString(\" or \"),",
                        "entity.status.toString(), from.joinToString(\" or \"),",
                        "io.elasticore.springboot3.validation.Label.of(\"Device.status\"),"
                                + " io.elasticore.springboot3.validation.Label.of(\"Device\"),"
                                + " io.elasticore.springboot3.validation.Label.of(\"DeviceStatus\", entity.status),"
                                + " io.elasticore.springboot3.validation.Label.anyOf(\"DeviceStatus\", *from))",
                        "}")),
                service);
        assertTrue(
                service.contains(lines(
                        "protected open fun checkDeletable(entity: Device) {",
                        "if (!(entity.status == DeviceStatus.REJECTED || entity.status == DeviceStatus.REVOKED))",
                        "throw io.elasticore.springboot3.validation.InvariantViolationException(\"state.Device.status.delete\",",
                        "\"Device cannot be deleted when status is \" + entity.status + \"; it must be [REJECTED, REVOKED]\",",
                        "entity.status.toString(), \"[REJECTED, REVOKED]\",")),
                service);
        assertTrue(service.contains("helper.device.findById(deviceId!!).ifPresent { checkDeletable(it) }"), service);
        assertTrue(
                service.contains(
                        "val found = helper.device.findAll(specification)\nfor (row in found) checkDeletable(row)"),
                service);
        String controller = squeezed(find(project, "DeviceController.kt"));
        assertTrue(
                controller.contains(lines(
                        "@Operation(summary = \"Device: approve\")",
                        "@PostMapping(\"/{deviceId}/approve\")",
                        "fun approve(@PathVariable(\"deviceId\") deviceId: Long): DeviceDTO? {",
                        "return deviceService.approve(deviceId)",
                        "}")),
                controller);
    }

    @Test
    @DisplayName("Kotlin MongoDB: public open, a live document, no transaction")
    public void kotlinMongoLineForLine() throws Exception {
        File project = project("mongo", MONGO);
        generate(project, "kotlin");
        String service = squeezed(find(project, "DeviceCoreService.kt"));
        assertTrue(
                service.contains(lines(
                        "*/",
                        "public open fun approve(deviceId: String): DeviceDTO? {",
                        "val entity = helper.device.findById(deviceId).filter { e -> e.retiredAt == null }",
                        ".orElseThrow { NotFoundException(\"Device \" + deviceId + \" not found\") }",
                        "accessWrite(entity, \"approve\")",
                        "requireStatus(entity, \"approve\", DeviceStatus.REQUESTED)",
                        "entity.status = DeviceStatus.APPROVED",
                        "entity.approvedAt = java.time.Instant.now()",
                        "onApprove(entity)",
                        "return PetMapper.toDTO(write(entity))",
                        "}")),
                service);
    }

    @Test
    @DisplayName("GraphQL: the mutations of the moves, one after another, in Java and Kotlin")
    public void graphQlLineForLine() throws Exception {
        File java = project("jpa", MODEL, "    graphql:\n      enable: true\n");
        generate(java, "java");
        String j = squeezed(find(java, "DeviceGraphQlController.java"));
        assertTrue(
                j.contains(lines(
                        "@MutationMapping(\"approveDevice\")",
                        "public DeviceDTO approveDevice(@Argument(\"deviceId\") @NotNull Long deviceId) {",
                        "return service.approve(deviceId);",
                        "}",
                        "",
                        "@MutationMapping(\"revokeDevice\")")),
                j);
        File kotlin = project("jpa", MODEL, "    graphql:\n      enable: true\n");
        generate(kotlin, "kotlin");
        String k = squeezed(find(kotlin, "DeviceGraphQlController.kt"));
        assertTrue(
                k.contains(lines(
                        "@MutationMapping(\"approveDevice\")",
                        "fun approveDevice(@Argument(\"deviceId\") @NotNull deviceId: Long): DeviceDTO? = service.approve(deviceId)",
                        "",
                        "@MutationMapping(\"revokeDevice\")")),
                k);
        // Without GraphQL, no controller of it.
        try (Stream<Path> walk = Files.walk(project("jpa", MODEL).toPath())) {
            assertFalse(walk.anyMatch(p -> p.getFileName().toString().contains("GraphQl")));
        }
    }

    @Test
    @DisplayName("the generated service test starts its row where the lifecycle deletes from; none for delete: []")
    public void theServiceTestRowIsDeletable() throws Exception {
        // The Kotlin skeleton: the one that stubs findById for deleteById.
        File project = project("jpa", OUT, "    testCode: \"true\"\n");
        generate(project, "kotlin");
        String device = squeezed(find(project, "DeviceServiceTest.kt"));
        assertTrue(
                device.contains(lines(
                        "// A state its lifecycle deletes from (states: delete), so deleteById may delete it.",
                        "entity.status = DeviceStatus.REJECTED",
                        "return entity")),
                device);
        // delete: [] names no state to start in.
        assertFalse(squeezed(find(project, "NoteServiceTest.kt")).contains("states: delete"));
    }

    @Test
    @DisplayName("a split root with an invariant checks its delete inside the one @PreRemove (Java and Kotlin)")
    public void aSplitRootWithAnInvariantChecksItsDelete() throws Exception {
        String model = MODEL.replace("@root @editable", "@root")
                .replace(
                        "deviceKey:  string(128)! @notblank",
                        "deviceKey:  string(128)! @notblank\n      rank:       int @min(1)");
        File java = project("jpa", model);
        generate(java, "java", "elasticore.architecture=hexagonal");
        String base = squeezed(find(java, "DeviceBase.java"));
        assertTrue(base.contains("void markBeingRemoved() {\ncheckDeletable();\nthis.beingRemoved = true;"), base);
        File kotlin = project("jpa", model);
        generate(kotlin, "kotlin", "elasticore.architecture=hexagonal");
        String kbase = squeezed(find(kotlin, "DeviceBase.kt"));
        assertTrue(kbase.contains("fun markBeingRemoved() {\ncheckDeletable()\nbeingRemoved = true"), kbase);
    }

    @Test
    @DisplayName("contract tests of a layered lifecycle create a row without its state, and move it by commands")
    public void theContractTestsLeaveTheStateToTheMoves() throws Exception {
        File project = project("jpa", MODEL, "    testCode: \"contract\"\n");
        generate(project, "java");
        String t = read(find(project, "DeviceContractTest.java"));
        assertTrue(t.contains("command("), t);
        // The row a test makes: the key it needs, never the state the lifecycle sets.
        String row = t.substring(t.indexOf("newDevice()"));
        row = row.substring(0, row.indexOf('}') + 1);
        assertTrue(row.contains("deviceKey"), row);
        assertFalse(row.contains("\"status\""), row);
    }

    // ---- the harness ----------------------------------------------------------------

    /** The text with every line's indentation taken off: the lines are what is checked. */
    private static String squeezed(File f) throws IOException {
        return read(f).replace("\r", "").replaceAll("(?m)^[ \t]+", "");
    }

    private static String squeezed(String text) {
        return text.replace("\r", "").replaceAll("(?m)^[ \t]+", "");
    }

    private static String read(File f) throws IOException {
        assertTrue(f.isFile(), "not generated: " + f);
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static File find(File root, String name) throws IOException {
        try (Stream<Path> walk = Files.walk(root.toPath())) {
            Path found = walk.filter(p -> p.getFileName().toString().equals(name))
                    .findFirst()
                    .orElse(null);
            assertTrue(found != null, "not generated: " + name);
            return found.toFile();
        }
    }

    private final List<File> projects = new ArrayList<File>();

    private File project(String mode, String model) throws IOException {
        return project(mode, model, "");
    }

    /** A project whose env.yml config: holds the lines given too. */
    private File project(String mode, String model, String config) throws IOException {
        File project = Files.createTempDirectory("elcore-lc320").toFile();
        projects.add(project);
        File dir = new File(project, "src/main/resources/blueprint/pet");
        assertTrue(new File(dir, "model").mkdirs());
        List<String> env = new ArrayList<String>(Arrays.asList(
                "elasticore:",
                "  enable: true",
                "  config:",
                "    domainName: pet",
                "    framework: springboot",
                "    mode: " + mode,
                "    j2ee: jakarta",
                config + "  namespace:",
                "    entity: com.acme.pet.entity",
                "    dto: com.acme.pet.dto",
                "    repository: com.acme.pet.repository",
                "    service: com.acme.pet.service",
                "    control: com.acme.pet.controller",
                ""));
        Files.write(new File(dir, "env.yml").toPath(), String.join("\n", env).getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
        return project;
    }

    /** One layered generation in the language given; its log. */
    private static String generate(File project, String language, String... switches) throws Exception {
        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.publisher.rules.add",
            "elasticore.rules.ts"
        };
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = System.out;
        int code;
        try {
            for (String k : keys) System.clearProperty(k);
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", "layered");
            System.setProperty("elasticore.language", language);
            System.setProperty("elasticore.rules.force", "true");
            for (String s : switches) {
                int eq = s.indexOf('=');
                System.setProperty(s.substring(0, eq), s.substring(eq + 1));
            }
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            code = RulesGenRunner.run(new String[0]);
        } finally {
            System.setOut(out);
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
        }
        String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        out.print(log);
        assertEquals(0, code, log);
        return log;
    }

    @AfterEach
    void clean() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        io.elasticore.base.model.pub.rules.ModelCheck.reset();
        SpecFactory.valueObjectsInDto(false);
        SpecFactory.rootsSplitByDefault(false);
        SpecFactory.commandOnlyRoots(false);
        SpecFactory.lifecyclesInService(false);
        // LC320_KEEP: the generated projects stay, for a reader to look at.
        if (System.getenv("LC320_KEEP") != null) {
            for (File project : projects) System.out.println("[kept] " + project);
            return;
        }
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
