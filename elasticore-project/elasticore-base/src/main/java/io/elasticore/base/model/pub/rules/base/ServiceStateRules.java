package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.ErrorCatalog;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.ddd.DddBehaviorRules;
import io.elasticore.base.model.pub.rules.ddd.DddStateRules;
import io.elasticore.base.model.pub.rules.verify.SpecFactory;

import java.util.ArrayList;
import java.util.List;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * A lifecycle (states:) in the layered architecture (issue 320): the entity stays plain data, and the rule is
 * written in its CoreService, where a layered team looks for it.
 *
 * <pre>
 * Device:
 *   meta: entity @root @expose(20) @access(read=user, approve=admin)
 *   fields:
 *     status:     DeviceStatus
 *     approvedAt: timestamp @stamp(APPROVED)
 *   states:
 *     status:
 *       initial: REQUESTED
 *       approve: REQUESTED -> APPROVED
 *       delete:  REJECTED, REVOKED
 * </pre>
 *
 * Each move becomes a command, written as the DDD rule sets write it from outside: {@code POST /{id}/approve},
 * {@code DeviceCoreService.approve(id)} - the row loaded (404), {@code accessWrite(entity, "approve")}, the
 * state it is in checked (409 {@code state.Device.status.approve}), the move, the {@code @stamp} times, the hook
 * {@code onApprove(entity)} the developer's DeviceService may override, and the save. The state field and the
 * stamps are read-only in requests, so an update cannot skip a move; {@code delete:} refuses a delete in any
 * other state (409), by id and by search. A new row starts in the initial state.
 *
 * Only the moves: a command that commands: gives parameters is the DDD rule sets' (ddd, hexagonal) and is said
 * here. Under the DDD bundles, which hold this set through the layered one, it writes nothing - a root there
 * has its behaviour class - and an @editable root there keeps what it had.
 */
public class ServiceStateRules implements CodeRules {

    /** The rule that sets where a new row starts. */
    public static final String INITIAL_RULE = "service-state-initial";

    /** The rule that says what of a lifecycle is not written. */
    public static final String ENTITY_RULE = "service-state-entity";

    /** The rule that writes the commands in the CoreService. */
    public static final String SERVICE_RULE = "service-state-service";

    /** The rule that writes the command endpoints. */
    public static final String CONTROL_RULE = "service-state-control";

    private static final String RUNTIME = "io.elasticore.springboot3.validation.";

    /**
     * Whether the run writes this entity's lifecycle in its CoreService: a layered run, an entity that is not
     * split for its behaviour, with states:, a service (@expose or @service), a single key and no @readonly.
     * Asked by name, as a DTO or mapper spec carries the DTO's meta annotations (SpecFactory).
     */
    public static boolean writes(EntitySpec e) {
        return e != null && e.isLifecycleInService(e.getName());
    }

    /** Whether the run is one whose lifecycles this set writes, and the entity one it would write: not split. */
    public static boolean handles(EntitySpec e) {
        return e != null && SpecFactory.lifecyclesInService() && !DddBehaviorRules.splits(e);
    }

    /**
     * The commands written for the entity: each move of a lifecycle the generator accepts, once, in the order
     * the DSL declares them - not one that commands: gives parameters. Empty where the lifecycle is not written.
     */
    public static List<String> commands(EntitySpec e) {
        List<String> out = new ArrayList<String>();
        if (!writes(e)) return out;
        for (EntitySpec.StateMachine m : e.stateMachines()) {
            for (EntitySpec.Move move : m.moves()) {
                String cmd = move.command();
                if (out.contains(cmd) || !e.lifecycleAccepts(cmd) || takesParameters(e, cmd)) continue;
                out.add(cmd);
            }
        }
        return out;
    }

    /** Whether the CoreService writes this command as a move. */
    public static boolean writesMove(EntitySpec e, String command) {
        return commands(e).contains(command);
    }

    /** Whether commands: gives the command parameters. */
    static boolean takesParameters(EntitySpec e, String command) {
        for (EntitySpec.CommandSpec cmd : e.commands()) {
            if (cmd.name().equals(command)) return !cmd.params().isEmpty();
        }
        return false;
    }

    // ---- the entity: where a row starts, and what is said ---------------------------------------

    /**
     * The first state, as the field's initial value - unless ddd-state, added to the bundle, sets it (and says
     * what it says about it). After the field's @default (70), which it replaces; before the class shell (90).
     */
    @Rule(value = INITIAL_RULE, target = "entity", order = 71)
    void initial(EntitySpec e, FieldSpec f) {
        if (!handles(e)) return;
        SourceCode c = ctx(e);
        if (c.hasRule("ddd-state-initial")) return;
        for (EntitySpec.StateMachine m : e.stateMachines()) {
            if (!m.field().equals(f.name()) || m.initial() == null || e.lifecycleProblem(m) != null) continue;
            if (f.hasDsl("default")) {
                SourceCode.dslWarnOnce(String.format(
                        "[%s] %s.%s has @default and states.%s.initial; the initial state (%s) is the one kept.",
                        e.domainClassName(), e.getName(), f.name(), f.name(), m.initial()));
            }
            c.field(f).initial("%s.%s", simple(f.typeName()), m.initial());
        }
    }

    /**
     * What of a lifecycle is not written, said: a lifecycle the generator cannot write, an entity without a
     * service, a composite key or @readonly, a move whose command takes parameters, a stamp on an entity
     * without states:. A stamp it cannot write fails the model check, as in the DDD rule sets.
     */
    @Rule(value = ENTITY_RULE, target = "entity", order = 98, phase = Rule.Phase.TAIL)
    void said(EntitySpec e) {
        if (!handles(e)) return;
        SourceCode c = ctx(e);
        // ddd-state, added to the bundle, says what it cannot write itself.
        boolean dddState = c.hasRule("ddd-state-initial");
        if (e.stateMachines().isEmpty()) {
            if (!dddState) unstamped(e);
            return;
        }
        for (EntitySpec.StateMachine m : e.stateMachines()) DddStateRules.usable(e, m, null, !dddState);
        if (!writes(e)) {
            String why = whyNot(e);
            for (EntitySpec.StateMachine m : e.stateMachines()) {
                if (m.moves().isEmpty() || e.lifecycleProblem(m) != null) continue;
                SourceCode.dslWarnOnce(String.format(
                        "[%s] %s states.%s: %s, so its commands, @stamp and the delete: guard are not written;"
                                + " %s gets its initial state only.",
                        e.domainClassName(), e.getName(), m.field(), why, e.getName()));
            }
            return;
        }
        // A stamp that cannot be written stops the build, as it does where a behaviour class writes it.
        List<String> written = commands(e);
        for (String[] stamp : DddStateRules.stampedStates(e, true)) {
            boolean entered = false;
            for (EntitySpec.StateMachine m : e.stateMachines()) {
                if (!m.field().equals(stamp[1])) continue;
                for (EntitySpec.Move move : m.moves()) {
                    if (move.to().equals(stamp[2]) && written.contains(move.command())) entered = true;
                }
            }
            // Entered only by a move that is not written here (its command takes parameters): never stamped.
            if (!entered) {
                SourceCode.dslWarnOnce(String.format(
                        "[%s] %s.%s @stamp(%s): only a move that is not written in layered enters %s, so the field"
                                + " is never stamped.",
                        e.domainClassName(), e.getName(), stamp[0], stamp[2], stamp[2]));
            }
        }
        for (EntitySpec.StateMachine m : e.stateMachines()) {
            if (e.lifecycleProblem(m) != null) continue;
            for (EntitySpec.Move move : m.moves()) {
                if (!takesParameters(e, move.command())) continue;
                SourceCode.dslWarnOnce(String.format(
                        "[%s] %s.%s: states.%s moves it, and commands: gives it parameters - a command with"
                                + " parameters is written for architecture = 'ddd' or 'hexagonal' only. In layered the"
                                + " move is not written: no endpoint, no check of the state. Drop its parameters to"
                                + " have it written, or write it in %sService.",
                        e.domainClassName(), e.getName(), move.command(), m.field(), e.getName()));
            }
        }
    }

    /** Why the lifecycle of an entity with states: is not written, in words; for its warning. */
    static String whyNot(EntitySpec e) {
        if (!e.hasMeta("expose") && !e.hasMeta("service")) {
            return e.getName() + " has no service to write them in (@expose or @service)";
        }
        if (e.hasMeta("readonly")) return e.getName() + " is @readonly, and no command changes it";
        if (e.hasMeta("abstract") || e.hasMeta("embeddable")) return e.getName() + " has no row of its own";
        if (e.pkFields().size() != 1)
            return "a command names its row by a single key, and " + e.getName() + " has "
                    + e.pkFields().size();
        return e.getName() + " is not written by the layered rule sets";
    }

    /** A stamp on an entity without states: is written only by an entity that extends it and moves. */
    private static void unstamped(EntitySpec e) {
        for (FieldSpec f : e.fields()) {
            if (!f.hasDsl(DddStateRules.STAMP)) continue;
            SourceCode.dslWarnOnce(String.format(
                    "[%s] %s.%s @stamp: %s has no states:; it is stamped only by an entity that extends %s, declares"
                            + " states: and moves into the state.",
                    e.domainClassName(), e.getName(), f.name(), e.getName(), e.getName()));
        }
    }

    // ---- what a request may write ----------------------------------------------------------------

    /**
     * Whether a field of an entity whose lifecycle is written is the lifecycle's to write: its state, or a time
     * it stamps. The state by its name too: a DTO's field is read from the DSL again, without the entity's mark.
     */
    public static boolean lifecycleField(EntitySpec e, FieldSpec f) {
        if (!writes(e) || f.isList() || f.hasDslAny("id", "pk")) return false;
        return f.hasDslAny("statefield", DddStateRules.STAMP)
                || e.lifecycleStateFields(e.getName()).contains(f.name());
    }

    /**
     * And a request cannot send it: shown, not taken - nor asked for, so a required state does not refuse a
     * create that cannot carry it. After dto-json (25) and the validation (20).
     */
    @Rule(value = "service-state-dto", target = "dto", order = 26)
    void dtoReadOnly(EntitySpec e, FieldSpec f) {
        if (!lifecycleField(e, f)) return;
        ctx(e).field(f)
                .ensure(AnnoCode.raw(
                        "com.fasterxml.jackson.annotation.JsonProperty",
                        "@JsonProperty(access=JsonProperty.Access.READ_ONLY)"))
                .removeAnnotation("jakarta.validation.constraints.NotNull");
    }

    /** The mapper does not write them from a DTO either. Before its fields (20). */
    @Rule(value = "service-state-mapper", target = "mapper", order = 12)
    void mapperSkips(EntitySpec e) {
        if (!writes(e)) return;
        SourceCode c = ctx(e);
        for (FieldSpec f : e.allFields().isEmpty() ? e.fields() : e.allFields()) {
            if (lifecycleField(e, f)) c.systemManaged(f.name());
        }
    }

    // ---- the CoreService -------------------------------------------------------------------------

    /**
     * What 3.0 did not write for a layered entity with states: - its commands, and the fields a request no longer
     * writes - for elcoreMigrationCheck (issue 406). Value: the commands, a tab, the read-only fields.
     */
    private static void noteLifecycle(EntitySpec e, List<String> commands) {
        java.util.Set<String> readOnly = new java.util.LinkedHashSet<String>();
        for (FieldSpec f : e.allFields().isEmpty() ? e.fields() : e.allFields()) {
            if (lifecycleField(e, f)) readOnly.add(f.name());
        }
        io.elasticore.base.model.pub.rules.UpgradeNotes.record(
                io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.LAYERED_LIFECYCLE,
                "[" + e.domainClassName() + "] " + e.getName(),
                String.join(", ", commands) + "\t" + String.join(", ", readOnly));
    }

    /**
     * One method per command, a hook each, a check per lifecycle, and the delete guard. After the access
     * checks (40), whose accessWrite the commands call and after whose line the delete check goes; before the
     * {@code @onDelete} and {@code @count} lines of a delete (90, 91).
     */
    @Rule(value = SERVICE_RULE, target = "service", order = 45)
    void service(EntitySpec e) {
        if (!writes(e)) return;
        SourceCode c = ctx(e);
        boolean kt = c.syntax() == Syntax.KOTLIN;
        if (!kt && c.syntax() != Syntax.JAVA) return;
        Store store = new Store(c, e);
        List<String> commands = commands(e);
        noteLifecycle(e, commands);
        java.util.Set<EntitySpec.StateMachine> checked = new java.util.LinkedHashSet<EntitySpec.StateMachine>();
        for (String command : commands) {
            for (EntitySpec.StateMachine m : e.machinesOf(command)) {
                checked.add(m);
                ErrorCatalog.record(
                        DddStateRules.refusalCode(e, m.field(), command),
                        String.format("{3} cannot %s when {2} is {4}; it must be {5}", command));
            }
            c.addMethod(command(c, e, store, command, kt));
            c.addMethod(hook(e, command, kt));
        }
        for (EntitySpec.StateMachine m : checked) c.addMethod(requirer(c, e, m, kt));
        deleteGuard(c, e, store, kt);
    }

    /** How the store this CoreService is written over loads a row and saves it. */
    private static final class Store {
        final String repo;
        final String mapper;
        final String notFound;
        final boolean mybatis;
        final boolean mongo;
        final String live;

        Store(SourceCode c, EntitySpec e) {
            String persistence = c.varValue("persistence");
            this.mybatis = "mybatis".equals(persistence);
            this.mongo = "mongo".equals(persistence);
            this.repo = orDefault(c.varValue("cmdRef"), "repository");
            this.mapper = orDefault(c.varValue("mapperName"), e.domainClassName() + "Mapper");
            this.notFound = orDefault(c.varValue("notFoundException"), "EntityNotFoundException");
            this.live = mongo ? orDefault(c.varValue("liveFilter"), "") : "";
        }
    }

    private static String command(SourceCode c, EntitySpec e, Store store, String command, boolean kt) {
        Syntax s = c.syntax();
        FieldSpec pk = e.pkFields().get(0);
        String id = pk.name();
        String dto = e.getName() + "DTO";
        String end = kt ? "" : ";";
        List<EntitySpec.StateMachine> machines = e.machinesOf(command);
        List<String[]> stamps = DddStateRules.stampedStates(e, false);

        List<String> moved = new ArrayList<String>();
        List<String> stamped = new ArrayList<String>();
        List<String> body = new ArrayList<String>();
        for (EntitySpec.StateMachine m : machines) {
            EntitySpec.Move move = m.moveOf(command);
            String type = enumType(e, m);
            moved.add(m.field() + " " + join(move.from(), ", ") + " -> " + move.to());
            body.add(String.format(
                    "require%s(entity, \"%s\", %s)%s", cap(m.field()), command, qualified(type, move.from()), end));
        }
        for (EntitySpec.StateMachine m : machines) {
            EntitySpec.Move move = m.moveOf(command);
            body.add(s.statement(s.setter("entity", m.field(), enumType(e, m) + "." + move.to())));
            for (String[] stamp : stamps) {
                if (!stamp[1].equals(m.field()) || !stamp[2].equals(move.to())) continue;
                FieldSpec field = fieldOf(e, stamp[0]);
                if (field == null) continue;
                body.add(s.statement(s.setter("entity", stamp[0], DddStateRules.nowOf(field))));
                if (!stamped.contains(stamp[0])) stamped.add(stamp[0]);
            }
        }
        // @count is touched. (ddd-derive is a domain-model set: with it the bundle is not plain layered, and no
        // lifecycle is written here.)
        if (c.varValue("countsAfterCommand") != null) body.add(c.varValue("countsAfterCommand"));
        body.add(String.format("on%s(entity)%s", cap(command), end));

        String loaded = String.format(
                "%s.findById(%s)%s%s",
                store.repo, id, store.mybatis ? (kt ? ".map { loaded(it) }" : ".map(this::loaded)") : "", store.live);
        String answer;
        if (store.mybatis) {
            body.add(String.format("write(entity)%s", end));
            answer = String.format(
                    "%s.toDTO(loaded(%s.findById(%s).orElse(entity)))",
                    store.mapper, store.repo, s.getter("entity", id));
        } else if (store.mongo) {
            answer = String.format("%s.toDTO(write(entity))", store.mapper);
        } else {
            answer = String.format(
                    "%s.toDTO(%s%s.save(entity)%s)",
                    store.mapper,
                    orDefault(c.varValue("readBackOpen"), ""),
                    store.repo,
                    orDefault(c.varValue("readBackClose"), ""));
        }
        body.add(String.format("return %s%s", ServiceAccessRules.answered(e, answer), end));

        String rethrow = RefusedWrites.rethrow(c, e, "entity");
        StringBuilder m = new StringBuilder();
        m.append("    /**\n")
                .append(String.format(
                        "     * The %s command: %s, as the DSL's states say.%n", command, join(moved, "; ")))
                .append("     *\n")
                .append(String.format(
                        "     * Loads the %s (404), checks %sthe state it is in (409),%n",
                        e.getName(),
                        ServiceAccessRules.guarded(e) ? "who may give it (@access(" + command + "=...)) and " : ""))
                .append(String.format(
                        "     * moves it%s, calls on%s and saves it. To do more, override on%s in %sService.%n",
                        stamped.isEmpty() ? "" : ", stamps " + join(stamped, ", "),
                        cap(command),
                        cap(command),
                        e.getName()))
                .append("     */\n");
        if (!store.mongo) m.append("    @Transactional\n");
        String pkType = kt ? s.typeName(pk.typeName()) : pk.typeName();
        if (kt) {
            m.append(String.format(
                    "    %sopen fun %s(%s: %s): %s? {%n", store.mongo ? "public " : "", command, id, pkType, dto));
            m.append(String.format("        val entity = %s%n", loaded))
                    .append(String.format(
                            "                .orElseThrow { %s(\"%s \" + %s + \" not found\") }%n",
                            store.notFound, e.getName(), id));
        } else {
            m.append(String.format("    public %s %s(%s %s) {%n", dto, command, pkType, id));
            m.append(String.format("        %s entity = %s%n", e.getName(), loaded))
                    .append(String.format(
                            "                .orElseThrow(() -> new %s(\"%s \" + %s + \" not found\"));%n",
                            store.notFound, e.getName(), id));
        }
        // Who may give the command: @access(approve=admin), against the row's owner - as an update is.
        if (ServiceAccessRules.guarded(e)) {
            m.append(String.format("        accessWrite(entity, \"%s\")%s%n", command, end));
        }
        String in = rethrow == null ? "        " : "            ";
        if (rethrow != null) m.append("        try {\n");
        for (String line : body)
            m.append(in).append(line.replace("\n        ", "\n" + in)).append('\n');
        if (rethrow != null) {
            m.append(String.format("        %s%n", RefusedWrites.catchClause(c)))
                    .append(String.format("            %s%n", rethrow))
                    .append("        }\n");
        }
        m.append("    }");
        return m.toString();
    }

    /** The place for what the developer adds to a command: empty, overridden in the extension service. */
    private static String hook(EntitySpec e, String command, boolean kt) {
        StringBuilder m = new StringBuilder();
        m.append(String.format(
                "    /** Called by %s once the %s has moved, before it is saved. Empty; override it in %sService. */%n",
                command, e.getName(), e.getName()));
        if (kt) {
            m.append(String.format("    protected open fun on%s(entity: %s) {%n", cap(command), e.getName()));
        } else {
            m.append(String.format("    protected void on%s(%s entity) {%n", cap(command), e.getName()));
        }
        m.append("    }");
        return m.toString();
    }

    /** The check of one lifecycle: the command is refused (409) unless the row is in a state it starts in. */
    private static String requirer(SourceCode c, EntitySpec e, EntitySpec.StateMachine m, boolean kt) {
        String field = m.field();
        String type = enumType(e, m);
        String state = c.syntax().getter("entity", field);
        String labels = String.format(
                "%sLabel.of(\"%s.%s\"), %sLabel.of(\"%s\"), %sLabel.of(\"%s\", %s), %sLabel.%s(\"%s\", %s)",
                RUNTIME,
                e.getName(),
                field,
                RUNTIME,
                e.getName(),
                RUNTIME,
                simple(type),
                state,
                RUNTIME,
                kt ? "anyOf" : "listOf",
                simple(type),
                kt ? "*from" : "from");
        StringBuilder out = new StringBuilder();
        out.append("    /**\n")
                .append(String.format(
                        "     * Refuses the command unless %s is a state it starts in: 409, and the row stays as it is.%n",
                        field));
        for (String line : DddStateRules.lifecycle(e, m, simple(type))) {
            out.append(line.isEmpty() ? "     *\n" : "     * " + line + "\n");
        }
        out.append("     */\n");
        if (kt) {
            out.append(String.format(
                            "    protected fun require%s(entity: %s, command: String, vararg from: %s) {%n",
                            cap(field), e.getName(), type))
                    .append(String.format("        if (%s !in from)%n", state))
                    .append(String.format(
                            "            throw %sInvariantViolationException(\"%s\" + command,%n",
                            RUNTIME, DddStateRules.refusalCode(e, field, "")))
                    .append(String.format(
                            "                \"%s cannot \" + command + \" when %s is \" + %s + \"; it must be \""
                                    + " + from.joinToString(\" or \"),%n",
                            e.getName(), field, state))
                    .append(String.format("                %s.toString(), from.joinToString(\" or \"),%n", state))
                    .append(String.format("                %s)%n", labels))
                    .append("    }");
        } else {
            out.append(String.format(
                            "    protected void require%s(%s entity, String command, %s... from) {%n",
                            cap(field), e.getName(), type))
                    .append(String.format("        for (%s allowed : from) {%n", type))
                    .append(String.format("            if (allowed == %s) return;%n", state))
                    .append("        }\n")
                    .append(String.format(
                            "        throw new %sInvariantViolationException(\"%s\" + command,%n",
                            RUNTIME, DddStateRules.refusalCode(e, field, "")))
                    .append(String.format(
                            "                \"%s cannot \" + command + \" when %s is \" + %s + \"; it must be \""
                                    + " + java.util.Arrays.toString(from),%n",
                            e.getName(), field, state))
                    .append(String.format(
                            "                String.valueOf(%s), java.util.Arrays.toString(from),%n", state))
                    .append(String.format("                %s);%n", labels))
                    .append("    }");
        }
        return out.toString();
    }

    /**
     * delete: CANCELLED - a row is deleted only in the states its lifecycle names: checkDeletable refuses (409),
     * before a delete by id - and so by key (POST /delete) - and before a delete by search removes any row.
     */
    private static void deleteGuard(SourceCode c, EntitySpec e, Store store, boolean kt) {
        List<EntitySpec.StateMachine> guards = DddStateRules.deleteGuards(e);
        if (guards.isEmpty()) return;
        Syntax s = c.syntax();
        StringBuilder m = new StringBuilder();
        m.append(String.format(
                "    /** Refuses deleting a %s in a state its lifecycle does not name (states: delete): 409, and the row stays. */%n",
                e.getName()));
        m.append(
                kt
                        ? String.format("    protected open fun checkDeletable(entity: %s) {%n", e.getName())
                        : String.format("    protected void checkDeletable(%s entity) {%n", e.getName()));
        for (EntitySpec.StateMachine g : guards) {
            String type = enumType(e, g);
            String state = s.getter("entity", g.field());
            String allowed = "[" + join(g.deletable(), ", ") + "]";
            List<String> tests = new ArrayList<String>();
            for (String st : g.deletable()) tests.add(state + " == " + type + "." + st);
            String test = tests.isEmpty() ? "false" : join(tests, " || ");
            ErrorCatalog.record(
                    DddStateRules.refusalCode(e, g.field(), EntitySpec.DELETE),
                    "{3} cannot be deleted when {2} is {4}; it must be {5}");
            String labels = String.format(
                    "%sLabel.of(\"%s.%s\"), %sLabel.of(\"%s\"), %sLabel.of(\"%s\", %s), %sLabel.listOf(\"%s\"%s)",
                    RUNTIME,
                    e.getName(),
                    g.field(),
                    RUNTIME,
                    e.getName(),
                    RUNTIME,
                    simple(type),
                    state,
                    RUNTIME,
                    simple(type),
                    g.deletable().isEmpty() ? "" : ", " + qualified(type, g.deletable()));
            m.append(String.format("        if (!(%s))%n", test))
                    .append(String.format(
                            kt
                                    ? "            throw %sInvariantViolationException(\"%s\",%n"
                                    : "            throw new %sInvariantViolationException(\"%s\",%n",
                            RUNTIME,
                            DddStateRules.refusalCode(e, g.field(), EntitySpec.DELETE)))
                    .append(String.format(
                            "                    \"%s cannot be deleted when %s is \" + %s + \"; it must be %s\",%n",
                            e.getName(), g.field(), state, allowed))
                    .append(String.format(
                            kt
                                    ? "                    %s.toString(), \"%s\",%n"
                                    : "                    String.valueOf(%s), \"%s\",%n",
                            state,
                            allowed))
                    .append(String.format(kt ? "                    %s)%n" : "                    %s);%n", labels));
        }
        m.append("    }");
        c.addMethod(m.toString());

        // By id (and by key: POST /delete deletes each by id), after the access check.
        String id = orDefault(c.varValue("pkDtoInfo2"), e.pkFields().get(0).name());
        c.varLine(
                "accessDelete",
                kt
                        ? String.format(
                                "%s.findById(%s)%s.ifPresent { checkDeletable(it) }", store.repo, id, store.live)
                        : String.format(
                                "%s.findById(%s)%s.ifPresent(this::checkDeletable);", store.repo, id, store.live));
        // By search: every row found is checked before any is deleted.
        c.var(
                "deleteFound",
                kt
                        ? "\n        for (row in found) checkDeletable(row)"
                        : String.format("\n        for (%s row : found) checkDeletable(row);", e.getName()));
    }

    /**
     * The generated service test deletes its fixture row by id: the row starts in a state its lifecycle deletes
     * from, or the delete guard would refuse it. After the test's own data (ServiceTestBaseRules).
     */
    @Rule(value = "service-state-service-test", target = "service_test", order = 95, phase = Rule.Phase.TAIL)
    void serviceTestFixture(EntitySpec e) {
        // A split root's check is its @PreRemove, which the mocked repository never calls: nothing to do.
        if (!writes(e)) return;
        List<EntitySpec.StateMachine> guards = DddStateRules.deleteGuards(e);
        if (guards.isEmpty()) return;
        SourceCode c = ctx(e);
        StringBuilder more = new StringBuilder(orDefault(c.varValue("testDataCreation"), ""));
        for (EntitySpec.StateMachine g : guards) {
            if (g.deletable().isEmpty()) continue;
            more.append(
                            "        // A state its lifecycle deletes from (states: delete), so deleteById may delete it.\n")
                    .append("        ")
                    .append(c.syntax()
                            .statement(c.syntax()
                                    .setter(
                                            "entity",
                                            g.field(),
                                            enumType(e, g) + "." + g.deletable().get(0))))
                    .append('\n');
        }
        c.var("testDataCreation", "%s", more.toString());
    }

    // ---- the controller, the client's GraphQL -----------------------------------------------------

    /** One endpoint per command: POST /{id}/approve. After the method filter (20). */
    @Rule(value = CONTROL_RULE, target = "control", order = 30)
    void control(EntitySpec e) {
        List<String> commands = commands(e);
        if (commands.isEmpty()) return;
        SourceCode c = ctx(e);
        boolean kt = c.syntax() == Syntax.KOTLIN;
        FieldSpec pk = e.pkFields().get(0);
        String service = orDefault(c.varValue("entityName"), e.varName()) + "Service";
        String dto = e.getName() + "DTO";
        String pkType = kt ? c.syntax().typeName(pk.typeName()) : pk.typeName();
        for (String command : commands) {
            StringBuilder m = new StringBuilder();
            m.append(String.format("    @Operation(summary = \"%s: %s\")%n", e.getName(), command))
                    .append(String.format(
                            "    @PostMapping(\"/{%s}/%s\")%n",
                            pk.name(), io.elasticore.base.model.pub.rules.ddd.DddCommandRules.kebab(command)));
            if (kt) {
                m.append(String.format(
                                "    fun %s(@PathVariable(\"%s\") %s: %s): %s? {%n",
                                command, pk.name(), pk.name(), pkType, dto))
                        .append(String.format("        return %s.%s(%s)%n", service, command, pk.name()))
                        .append("    }");
            } else {
                m.append(String.format(
                                "    public %s %s(@PathVariable(\"%s\") %s %s) {%n",
                                dto, command, pk.name(), pkType, pk.name()))
                        .append(String.format("        return %s.%s(%s);%n", service, command, pk.name()))
                        .append("    }");
            }
            c.addMethod(m.toString());
        }
    }

    /** One GraphQL mutation per command, as the DDD rule sets write them: approveDevice(id). */
    @Rule(value = "service-state-graphql", target = "graphql", order = 30)
    void graphql(EntitySpec e) {
        List<String> commands = commands(e);
        if (commands.isEmpty()) return;
        SourceCode c = ctx(e);
        boolean kt = c.syntax() == Syntax.KOTLIN;
        FieldSpec pk = e.pkFields().get(0);
        String dto = e.getName() + "DTO";
        String pkType = kt ? c.syntax().typeName(pk.typeName()) : pk.typeName();
        StringBuilder all = new StringBuilder();
        for (String command : commands) {
            String op = command + e.getName();
            if (all.length() > 0) all.append("\n\n");
            all.append(String.format("    @MutationMapping(\"%s\")%n", op));
            if (kt) {
                all.append(String.format(
                        "    fun %s(@Argument(\"%s\") @NotNull %s: %s): %s? = service.%s(%s)",
                        op, pk.name(), pk.name(), pkType, dto, command, pk.name()));
            } else {
                all.append(String.format(
                        "    public %s %s(@Argument(\"%s\") @NotNull %s %s) {%n        return service.%s(%s);%n    }",
                        dto, op, pk.name(), pkType, pk.name(), command, pk.name()));
            }
        }
        c.var("graphqlCommands", all.toString().replace("\r\n", "\n"));
    }

    // ---- shapes ----------------------------------------------------------------------------------

    /**
     * The state's enum as the CoreService writes it: by its simple name where the service imports it (the
     * entity's package), in full where it is declared elsewhere.
     */
    private static String enumType(EntitySpec e, EntitySpec.StateMachine m) {
        FieldSpec field = fieldOf(e, m.field());
        String type = simple(field == null ? null : field.typeName());
        String pkg = e.typePackageOf(type);
        return pkg == null || pkg.equals(e.pkg("entity")) ? type : pkg + "." + type;
    }

    private static FieldSpec fieldOf(EntitySpec e, String name) {
        for (FieldSpec f : e.allFields().isEmpty() ? e.fields() : e.allFields()) {
            if (f.name().equals(name)) return f;
        }
        return null;
    }

    private static String qualified(String type, List<String> states) {
        List<String> out = new ArrayList<String>();
        for (String st : states) out.add(type + "." + st);
        return join(out, ", ");
    }

    private static String simple(String type) {
        if (type == null) return "";
        String t = type.replace("?", "").trim();
        int dot = t.lastIndexOf('.');
        return dot >= 0 ? t.substring(dot + 1) : t;
    }

    private static String cap(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String join(List<String> items, String sep) {
        return String.join(sep, items);
    }

    private static String orDefault(String v, String d) {
        return v == null || v.isEmpty() ? d : v;
    }
}
