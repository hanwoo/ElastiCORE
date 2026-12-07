package io.elasticore.base.model.pub.rules.ddd;

import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.ErrorCatalog;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;

import java.util.ArrayList;
import java.util.List;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * A lifecycle, said once in the DSL:
 *
 * <pre>
 * PurchaseOrder:
 *   states:
 *     status:
 *       initial: PLACED
 *       ship:    PLACED -> SHIPPED
 *       cancel:  PLACED -> CANCELLED
 * </pre>
 *
 * Each move becomes its command, written: the command checks the state it is
 * given in, moves to the next one and raises the event named for it
 * (SHIPPED raises Shipped, when @event declares one). A move from a state it
 * does not start in is refused - 409, it conflicts with the row as it is - in the
 * domain's words. A new row starts in the initial state.
 *
 * The command was an abstract method the developer had to write; with a move
 * it is a method of the regenerated base, and the developer's class may
 * override it to do more and call super for the move.
 */
public class DddStateRules implements CodeRules {

    /**
     * The first state, as the field's initial value. After the field's
     * @default (70), which it replaces - and says so, since two starting
     * states is one too many. Before the class shell renders fields (90).
     */
    @Rule(value = "ddd-state-initial", target = "entity", order = 71)
    void initial(EntitySpec e, FieldSpec f) {
        for (EntitySpec.StateMachine m : e.stateMachines()) {
            if (!m.field().equals(f.name())) continue;
            // Without a behaviour class moves() never runs, so the warning is said here.
            boolean ok = usable(e, m, null, !DddBehaviorRules.splits(e));
            if (m.initial() == null || !ok) continue;
            if (f.hasDsl("default")) {
                io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", String.format(
                        "[%s] %s.%s has @default and states.%s.initial; the initial state (%s) is the one kept.",
                        e.domainClassName(), e.getName(), f.name(), f.name(), m.initial()));
            }
            ctx(e).field(f).initial("%s.%s", simple(f.typeName()), m.initial());
        }
    }

    /**
     * Whether the base writes this command as a move: every lifecycle it
     * moves is one the generator accepts. Otherwise the command stays the
     * developer's promise - an abstract method and a stub - so nothing calls
     * a method that was never written.
     */
    public static boolean writesMove(EntitySpec e, String command) {
        // A layered entity's CoreService writes it too (ServiceStateRules, issue 320).
        return (DddBehaviorRules.splits(e) && e.lifecycleAccepts(command))
                || io.elasticore.base.model.pub.rules.base.ServiceStateRules.writesMove(e, command);
    }

    /**
     * Whether the lifecycle can be written at all: an enum field of the
     * entity, every state a constant of that enum. The set is no longer read
     * (a command may move several lifecycles) and is kept for callers.
     */
    public static boolean usable(EntitySpec e, EntitySpec.StateMachine m, java.util.Set<String> seen, boolean warn) {
        String why = e.lifecycleProblem(m);
        if (why != null && warn) {
            io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", String.format(
                    "[%s] %s states%s; the lifecycle is left out.", e.domainClassName(), e.getName(),
                    why.startsWith(".") ? why : " " + why));
        }
        return why == null;
    }

    /** The rule that writes the lifecycle's moves. */
    public static final String MOVES_RULE = "ddd-state-moves";

    /**
     * One method per command, and the checks they share. A command that
     * moves one lifecycle is checked and moved by that lifecycle's mover; one
     * that moves several (cancel: the order CANCELLED and the payment
     * REFUNDED) is checked against every lifecycle before any of them moves,
     * so a refusal leaves the row as it was. After the command promises (97).
     */
    @Rule(value = MOVES_RULE, target = "entity", order = 98, phase = Rule.Phase.TAIL)
    void moves(EntitySpec e) {
        if (!DddBehaviorRules.splits(e)) {
            // A layered run writes the lifecycle in the CoreService and says what it does not write itself.
            if (!io.elasticore.base.model.pub.rules.base.ServiceStateRules.handles(e)) {
                warnUnmoved(e);
                warnUnstamped(e);
            }
            return;
        }
        if (e.stateMachines().isEmpty()) {
            stamps(e, true);
            return;
        }
        SourceCode c = ctx(e);
        boolean kt = c.syntax() == Syntax.KOTLIN;
        List<Stamp> stamps = stamps(e, true);

        java.util.Set<String> written = new java.util.HashSet<String>();
        for (EntitySpec.StateMachine m : e.stateMachines()) {
            if (!usable(e, m, null, true)) continue;
            FieldSpec field = field(e, m.field());
            String type = simple(field.typeName());
            String mover = "move" + cap(m.field());
            boolean shares = false;
            // The mover is written only where a command of this lifecycle alone calls it.
            boolean usesMover = false;

            for (EntitySpec.Move move : m.moves()) {
                List<EntitySpec.StateMachine> machines = e.machinesOf(move.command());
                if (machines.size() > 1 && e.lifecycleAccepts(move.command())) shares = true;
                // Every lifecycle a command moves can refuse it, each with its own code.
                if (e.lifecycleAccepts(move.command())) {
                    ErrorCatalog.record(
                            refusalCode(e, m.field(), move.command()),
                            String.format("{3} cannot %s when {2} is {4}; it must be {5}", move.command()));
                }
                if (!e.lifecycleAccepts(move.command()) || !written.add(move.command())) continue;
                if (machines.size() > 1) {
                    together(c, e, move.command(), machines, kt, stamps);
                    continue;
                }
                usesMover = true;
                EntitySpec.CommandSpec cmd = command(e, move.command());
                String params = cmd == null ? "" : DddCommandRules.paramsOf(c, cmd, e);
                List<String> from = new ArrayList<String>();
                for (String s : move.from()) from.add(type + "." + s);
                String event = eventFor(e, move.to());

                c.varLine("fieldList", "")
                 .varLine("fieldList", "/**")
                 .varLine("fieldList", " * The %s command: %s -> %s, as the DSL's states say.", move.command(),
                         join(move.from(), ", "), move.to())
                 .varLine("fieldList", " * To do more, override it in %s and call super.%s(%s) for the move.", e.getName(), move.command(),
                         params.isEmpty() ? "" : "...")
                 .varLine("fieldList", " */");
                if (kt) {
                    c.varLine("fieldList", "open fun %s(%s) {", move.command(), params)
                     .varLine("fieldList", "    %s(\"%s\", %s.%s, %s)", mover, move.command(), type, move.to(), join(from, ", "));
                    for (String line : stampLines(stamps, m, move.to(), kt)) c.varLine("fieldList", "%s", line);
                    for (String line : kept(e, cmd, kt)) c.varLine("fieldList", "%s", line);
                    if (event != null) c.varLine("fieldList", "    raise%s()", event);
                    c.varLine("fieldList", "}");
                } else {
                    c.varLine("fieldList", "public void %s(%s) {", move.command(), params)
                     .varLine("fieldList", "    %s(\"%s\", %s.%s, %s);", mover, move.command(), type, move.to(), join(from, ", "));
                    for (String line : stampLines(stamps, m, move.to(), kt)) c.varLine("fieldList", "%s", line);
                    for (String line : kept(e, cmd, kt)) c.varLine("fieldList", "%s", line);
                    if (event != null) c.varLine("fieldList", "    raise%s();", event);
                    c.varLine("fieldList", "}");
                }

                // Whether the command may be given now - for a screen deciding
                // which buttons to show as much as for the domain itself.
                c.varLine("fieldList", "")
                 .varLine("fieldList", "/** Whether %s may be given now: the %s is %s. */", move.command(),
                         m.field(), join(move.from(), " or "));
                String test = anyOf(m.field(), from);
                if (kt) {
                    c.varLine("fieldList", "fun can%s(): Boolean = %s", cap(move.command()), test);
                } else {
                    c.varLine("fieldList", "public boolean can%s() {", cap(move.command()))
                     .varLine("fieldList", "    return %s;", test)
                     .varLine("fieldList", "}");
                }
            }

            if (usesMover) {
            c.varLine("fieldList", "")
             .varLine("fieldList", "/**")
             .varLine("fieldList", " * Moves %s to the next state, or refuses: the command was given in a state it does not start in.", m.field());
            for (String line : lifecycle(e, m, type)) c.varLine("fieldList", "%s", line.isEmpty() ? " *" : " * " + line);
            c.varLine("fieldList", " */");
            if (kt) {
                    c.varLine(
                                    "fieldList",
                                    "private fun %s(command: String, to: %s, vararg from: %s) {",
                                    mover,
                                    type,
                                    type)
                            .varLine("fieldList", "    if (this.%s !in from)", m.field())
                            .varLine(
                                    "fieldList",
                                    "        throw io.elasticore.springboot3.validation.InvariantViolationException(\"%s\" + command,",
                                    refusalCode(e, m.field(), ""))
                            .varLine(
                                    "fieldList",
                                    "            \"%s cannot \" + command + \" when %s is \" + this.%s + \"; it must be \" + from.joinToString(\" or \"),",
                                    e.getName(),
                                    m.field(),
                                    m.field())
                            .varLine(
                                    "fieldList",
                                    "            this.%s.toString(), from.joinToString(\" or \"),",
                                    m.field())
                            .varLine("fieldList", "            %s)", labels(e, m.field(), type, true))
                            .varLine("fieldList", "    this.%s = to", m.field())
                            .varLine("fieldList", "}");
            } else {
                    c.varLine("fieldList", "private void %s(String command, %s to, %s... from) {", mover, type, type)
                            .varLine("fieldList", "    for (%s allowed : from) {", type)
                            .varLine("fieldList", "        if (allowed == this.%s) {", m.field())
                            .varLine("fieldList", "            this.%s = to;", m.field())
                            .varLine("fieldList", "            return;")
                            .varLine("fieldList", "        }")
                            .varLine("fieldList", "    }")
                            .varLine(
                                    "fieldList",
                                    "    throw new io.elasticore.springboot3.validation.InvariantViolationException(\"%s\" + command,",
                                    refusalCode(e, m.field(), ""))
                            .varLine(
                                    "fieldList",
                                    "            \"%s cannot \" + command + \" when %s is \" + this.%s + \"; it must be \" + java.util.Arrays.toString(from),",
                                    e.getName(),
                                    m.field(),
                                    m.field())
                            .varLine(
                                    "fieldList",
                                    "            String.valueOf(this.%s), java.util.Arrays.toString(from),",
                                    m.field())
                            .varLine("fieldList", "            %s);", labels(e, m.field(), type, false))
                            .varLine("fieldList", "}");
            }
            }
            // Where no command uses the mover, the lifecycle is said above the check instead.
            if (shares) requirer(c, e, m, type, kt, !usesMover);
        }
    }

    /**
     * What a lifecycle command keeps of what it is given: a parameter named as
     * a field of the entity, of the same type, is stored there once the move is
     * made - reject(rejectReason) keeps the reason. Any other parameter is said:
     * the generated move cannot know where it goes, the request has to send it,
     * and it was dropped without a word (issue 170) - unless the behavior class
     * overrides the command, where the parameter is the developer's to use.
     *
     * A secret field - @password, @writeonly, @nooutput - is never filled from a
     * parameter of its name: a command that asks for the current password to
     * confirm (withdraw, change of e-mail) would store it as it came, unhashed.
     * Such a parameter is not kept, and the warning says why.
     */
    private static List<String> kept(EntitySpec e, EntitySpec.CommandSpec cmd, boolean kt) {
        List<String> out = new ArrayList<String>();
        if (cmd == null) return out;
        List<String> unused = new ArrayList<String>();
        List<String> secrets = new ArrayList<String>();
        for (FieldSpec p : cmd.params()) {
            FieldSpec field = field(e, p.name());
            // In Kotlin an optional parameter cannot fill a required field.
            boolean fits = !kt || p.required() || field == null || !field.required();
            boolean same = field != null
                    && fits
                    && !field.isEntityRef()
                    && !field.isList()
                    && simple(field.typeName()).equals(simple(p.typeName()));
            String secret = field == null ? null : secretOf(field);
            if (same && secret == null) {
                out.add(String.format("    this.%s = %s%s", field.name(), p.name(), kt ? "" : ";"));
            } else {
                unused.add(p.name());
                if (secret != null) secrets.add(secretReason(p.name(), secret));
            }
        }
        // Overridden in the behavior class: that is where the warning sends
        // the parameter, so it is not said again (issue 229).
        if (!unused.isEmpty() && !io.elasticore.base.model.pub.rules.BehaviorOverrides.overrides(e, cmd.name())) {
            StringBuilder why = new StringBuilder();
            for (String s : secrets) why.append("; ").append(s);
            io.elasticore.base.model.pub.rules.ModelCheck.warn(String.format(
                    "[%s] %s.%s(%s): the generated move does not keep %s - name a parameter as the field it fills"
                            + " (a field of %s of the same type is set by the move), or override %s in %s and keep it"
                            + " there%s",
                    e.domainClassName(),
                    e.getName(),
                    cmd.name(),
                    String.join(", ", unused),
                    String.join(", ", unused),
                    e.getName(),
                    cmd.name(),
                    e.getName(),
                    why));
        }
        return out;
    }

    /** The annotations of a field a move never fills from a parameter, in the order they are named. */
    private static final String[] SECRET = {"password", "writeonly", "nooutput"};

    /** The annotation that makes the field secret to a move, or null for a field a move may fill. */
    static String secretOf(FieldSpec field) {
        for (String a : SECRET) {
            if (field.hasDsl(a)) return a;
        }
        return null;
    }

    private static String secretReason(String name, String annotation) {
        String said = name + " is a @" + annotation + " field: the move does not store it";
        if ("password".equals(annotation)) {
            return said + "; if the command sets a new password, hash it through PasswordHasher and store it in"
                    + " your own code";
        }
        return said + "; if the command sets it, store it in your own code";
    }

    /**
     * A command that moves several lifecycles: every one is checked before
     * any moves, so a refusal - in whichever lifecycle - changes nothing.
     */
    private void together(
            SourceCode c,
            EntitySpec e,
            String command,
            List<EntitySpec.StateMachine> machines,
            boolean kt,
            List<Stamp> stamps) {
        EntitySpec.CommandSpec cmd = command(e, command);
        String params = cmd == null ? "" : DddCommandRules.paramsOf(c, cmd, e);
        String end = kt ? "" : ";";

        c.varLine("fieldList", "")
         .varLine("fieldList", "/**")
         .varLine("fieldList", " * The %s command, as the DSL's states say. It moves %d lifecycles, each checked", command, machines.size())
         .varLine("fieldList", " * before any of them moves:");
        List<String> body = new ArrayList<String>();
        List<String> moves = new ArrayList<String>();
        List<String> tests = new ArrayList<String>();
        List<String> said = new ArrayList<String>();
        java.util.Set<String> events = new java.util.LinkedHashSet<String>();
        for (EntitySpec.StateMachine m : machines) {
            EntitySpec.Move move = m.moveOf(command);
            String type = simple(field(e, m.field()).typeName());
            List<String> from = new ArrayList<String>();
            for (String s : move.from()) from.add(type + "." + s);
            c.varLine("fieldList", " *   %s: %s -> %s", m.field(), join(move.from(), ", "), move.to());
            body.add(String.format("    require%s(\"%s\", %s)%s", cap(m.field()), command, join(from, ", "), end));
            moves.add(String.format("    this.%s = %s.%s%s", m.field(), type, move.to(), end));
            moves.addAll(stampLines(stamps, m, move.to(), kt));
            tests.add("(" + anyOf(m.field(), from) + ")");
            said.add("the " + m.field() + " is " + join(move.from(), " or "));
            String event = eventFor(e, move.to());
            if (event != null) events.add(event);
        }
        c.varLine("fieldList", " * To do more, override it in %s and call super.%s(%s) for the move.", e.getName(), command,
                params.isEmpty() ? "" : "...")
         .varLine("fieldList", " */")
         .varLine("fieldList", kt ? "open fun %s(%s) {" : "public void %s(%s) {", command, params);
        for (String line : body) c.varLine("fieldList", "%s", line);
        for (String line : moves) c.varLine("fieldList", "%s", line);
        for (String line : kept(e, cmd, kt)) c.varLine("fieldList", "%s", line);
        for (String event : events) c.varLine("fieldList", "    raise%s()%s", event, end);
        c.varLine("fieldList", "}");

        c.varLine("fieldList", "")
         .varLine("fieldList", "/** Whether %s may be given now: %s. */", command, join(said, " and "));
        if (kt) {
            c.varLine("fieldList", "fun can%s(): Boolean = %s", cap(command), join(tests, " && "));
        } else {
            c.varLine("fieldList", "public boolean can%s() {", cap(command))
             .varLine("fieldList", "    return %s;", join(tests, " && "))
             .varLine("fieldList", "}");
        }
    }

    /**
     * A time field a lifecycle writes when it enters a state:
     *
     * <pre>
     * shippedAt:   timestamp @stamp(SHIPPED)
     * refundedOn:  date @stamp(fee.REFUNDED)     # the lifecycle named, where two have the state
     * </pre>
     *
     * Whichever command moves the row there, the field gets the time it did
     * - again on each entry, so it holds the last one.
     */
    public static final class Stamp {
        final FieldSpec field;
        final EntitySpec.StateMachine machine;
        final String state;

        Stamp(FieldSpec field, EntitySpec.StateMachine machine, String state) {
            this.field = field;
            this.machine = machine;
            this.state = state;
        }
    }

    /** The annotation of a stamped field. */
    public static final String STAMP = "stamp";

    /**
     * The stamps the generator writes, inherited fields among them. One it
     * cannot - not a time field, a state no lifecycle has or two have, a state
     * no move enters - fails the model check when warn is set: the field is the
     * lifecycle's (read-only to requests, a protected setter), so left out it
     * would be a column nothing ever writes.
     */
    static List<Stamp> stamps(EntitySpec e, boolean warn) {
        List<Stamp> out = new ArrayList<Stamp>();
        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (FieldSpec f : e.allFields()) {
            if (!f.hasDsl(STAMP)) continue;
            String value = f.dslValue(STAMP);
            List<String> states = value == null ? new ArrayList<String>() : splitList(value);
            if (states.isEmpty()) {
                if (warn) warnStamp(e, f, "names no state - write @stamp(STATE)");
                continue;
            }
            if (nowOf(f) == null) {
                if (warn)
                    warnStamp(e, f, "is " + f.typeName() + ", not a time - a stamp is a date, datetime or timestamp");
                continue;
            }
            for (String named : states) {
                int dot = named.indexOf('.');
                String lifecycle = dot > 0 ? named.substring(0, dot).trim() : null;
                String state = dot > 0 ? named.substring(dot + 1).trim() : named;
                List<EntitySpec.StateMachine> found = new ArrayList<EntitySpec.StateMachine>();
                List<String> fields = new ArrayList<String>();
                for (EntitySpec.StateMachine m : e.stateMachines()) {
                    if (e.lifecycleProblem(m) != null) continue;
                    if (lifecycle != null && !lifecycle.equals(m.field())) continue;
                    List<String> constants =
                            e.enumConstantNamesOf(simple(field(e, m.field()).typeName()));
                    if (constants != null && constants.contains(state)) {
                        found.add(m);
                        fields.add(m.field());
                    }
                }
                if (found.isEmpty()) {
                    if (warn)
                        warnStamp(
                                e,
                                f,
                                "names " + named + ", which no lifecycle of " + e.getName()
                                        + " has (states:, with the state a constant of its field's enum)");
                    continue;
                }
                if (found.size() > 1) {
                    if (warn)
                        warnStamp(
                                e,
                                f,
                                "names " + state + ", which " + join(fields, " and ") + " both have - write @stamp("
                                        + fields.get(0) + "." + state + ")");
                    continue;
                }
                EntitySpec.StateMachine m = found.get(0);
                boolean entered = false;
                for (EntitySpec.Move move : m.moves()) {
                    if (move.to().equals(state) && e.lifecycleAccepts(move.command())) entered = true;
                }
                if (!entered) {
                    if (warn)
                        warnStamp(
                                e,
                                f,
                                "names " + state + ", which no move of states." + m.field() + " enters"
                                        + (state.equals(m.initial())
                                                ? " (it is where a row starts: for when a row is made, write @default(now))"
                                                : ""));
                    continue;
                }
                // @stamp(SENT, status.SENT) names one state twice: one line.
                if (seen.add(f.name() + "|" + m.field() + "|" + state)) out.add(new Stamp(f, m, state));
            }
        }
        return out;
    }

    /**
     * The stamps the moves write, as {field, lifecycle field, state}: the field set when the lifecycle enters
     * the state. For the contract tests (testCode: contract); says nothing about a stamp it cannot write.
     */
    public static List<String[]> stampedStates(EntitySpec e) {
        return stampedStates(e, false);
    }

    /** The same; with warn set, a stamp that cannot be written fails the model check (the layered CoreService). */
    public static List<String[]> stampedStates(EntitySpec e, boolean warn) {
        List<String[]> out = new ArrayList<String[]>();
        for (Stamp s : stamps(e, warn)) out.add(new String[] {s.field.name(), s.machine.field(), s.state});
        return out;
    }

    private static void warnStamp(EntitySpec e, FieldSpec f, String why) {
        io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                "[elcore3] %s.%s @stamp %s - nothing else writes the field (it is the lifecycle's), so fix the @stamp.",
                e.getName(), f.name(), why));
    }

    /**
     * An entity without a behaviour class has no commands written. A root
     * with states: (an @editable one) is said, and the field stays writable; an
     * entity without states: - a parent - is stamped by the split root that
     * extends it, if one does.
     */
    /** The entities whose lifecycle is written: said in each warning about one that is not. */
    static final String SPLIT_ROOT = "a root that is not @editable, with architecture = 'ddd' or 'hexagonal'";

    /**
     * An entity without a behaviour class has no command written for its
     * moves - no endpoint, no check of the state - and only its initial state
     * set: said, rather than left for the missing endpoints to show it.
     */
    private static void warnUnmoved(EntitySpec e) {
        for (EntitySpec.StateMachine m : e.stateMachines()) {
            if (m.moves().isEmpty() || e.lifecycleProblem(m) != null) continue;
            java.util.Set<String> commands = new java.util.LinkedHashSet<String>();
            for (EntitySpec.Move move : m.moves()) commands.add(move.command());
            io.elasticore.base.util.ConsoleLog.storeLog(
                    "DSL_WARN",
                    String.format(
                            "[%s] %s states.%s: the commands %s are written only for a root with a behaviour class (%s);"
                                    + " %s gets its initial state only.",
                            e.domainClassName(),
                            e.getName(),
                            m.field(),
                            String.join(", ", commands),
                            SPLIT_ROOT,
                            e.getName()));
        }
    }

    private static void warnUnstamped(EntitySpec e) {
        for (FieldSpec f : e.fields()) {
            if (!f.hasDsl(STAMP)) continue;
            String why = e.stateMachines().isEmpty()
                    ? String.format(
                            "%s has no states:; it is stamped only by a root with a behaviour class that extends %s"
                                    + " and moves into the state",
                            e.getName(), e.getName())
                    : "written only for a root with a behaviour class (" + SPLIT_ROOT + "); the field is not stamped"
                            + " and stays writable";
            io.elasticore.base.util.ConsoleLog.storeLog(
                    "DSL_WARN",
                    String.format("[%s] %s.%s @stamp: %s.", e.domainClassName(), e.getName(), f.name(), why));
        }
    }

    /** The lines that stamp the fields of this lifecycle's state, in the command that moves it there. */
    static List<String> stampLines(List<Stamp> stamps, EntitySpec.StateMachine m, String state, boolean kt) {
        List<String> out = new ArrayList<String>();
        for (Stamp s : stamps) {
            if (s.machine == m && s.state.equals(state)) {
                out.add(String.format("    this.%s = %s%s", s.field.name(), nowOf(s.field), kt ? "" : ";"));
            }
        }
        return out;
    }

    /** The time now, in the field's own type; null for a type that is no time a stamp can hold. */
    public static String nowOf(FieldSpec f) {
        String base = f.baseTypeName();
        if ("DATE".equals(base)) return "java.time.LocalDate.now()";
        if ("DATETIME".equals(base)) return "java.time.LocalDateTime.now()";
        if ("INSTANT".equals(base)) return "java.time.Instant.now()";
        return null;
    }

    /** "SHIPPED, LOST" or "[SHIPPED, LOST]", quotes taken off. */
    private static List<String> splitList(String text) {
        List<String> out = new ArrayList<String>();
        String t = text.trim();
        if (t.startsWith("[") && t.endsWith("]")) t = t.substring(1, t.length() - 1);
        for (String s : t.split(",", -1)) {
            String v = s.trim();
            if (v.length() >= 2
                    && ((v.startsWith("\"") && v.endsWith("\"")) || (v.startsWith("'") && v.endsWith("'")))) {
                v = v.substring(1, v.length() - 1).trim();
            }
            if (!v.isEmpty()) out.add(v);
        }
        return out;
    }

    /**
     * The lifecycles that say when a row may be deleted ("delete: CANCELLED")
     * and can be written. Empty when none does.
     */
    public static List<EntitySpec.StateMachine> deleteGuards(EntitySpec e) {
        List<EntitySpec.StateMachine> out = new ArrayList<EntitySpec.StateMachine>();
        // A split root checks it itself; a layered entity's CoreService checks it (ServiceStateRules).
        if (!DddBehaviorRules.splits(e) && !io.elasticore.base.model.pub.rules.base.ServiceStateRules.writes(e))
            return out;
        for (EntitySpec.StateMachine m : e.stateMachines()) {
            if (m.deletable() != null && e.lifecycleProblem(m) == null) out.add(m);
        }
        return out;
    }

    /** Whether the row's lifecycle is checked before it is deleted: by the split root, or a layered CoreService. */
    public static boolean guardsDelete(EntitySpec e) {
        return !deleteGuards(e).isEmpty();
    }

    /** Whether the entity itself has the check (checkDeletable, @PreRemove): a split root that guards its delete. */
    public static boolean entityGuardsDelete(EntitySpec e) {
        return DddBehaviorRules.splits(e) && guardsDelete(e);
    }

    /**
     * delete: CANCELLED - a row is deleted only in the states its lifecycle
     * names. canDelete() says whether it may be now (a screen hides the
     * button); checkDeletable() refuses (409) before JPA removes it, on every
     * path a delete takes - by id, by search, by cascade. JPA allows one
     * @PreRemove per class: where the invariant rules already mark the root
     * as being removed, that method calls this check and this one is not
     * annotated (DddInvariantRules.marksRemoval).
     */
    /** The rule that writes the delete check. */
    public static final String DELETE_RULE = "ddd-state-delete";

    @Rule(value = DELETE_RULE, target = "entity", order = 99, phase = Rule.Phase.TAIL)
    void deleteGuard(EntitySpec e) {
        // The entity's own check is a split root's; a layered CoreService writes its own (ServiceStateRules).
        List<EntitySpec.StateMachine> guards =
                entityGuardsDelete(e) ? deleteGuards(e) : new ArrayList<EntitySpec.StateMachine>();
        if (guards.isEmpty()) {
            // Said rather than dropped: the guard lives in the base of a split root.
            for (EntitySpec.StateMachine m : e.stateMachines()) {
                if (m.deletable() != null
                        && !DddBehaviorRules.splits(e)
                        && !io.elasticore.base.model.pub.rules.base.ServiceStateRules.handles(e)) {
                    io.elasticore.base.util.ConsoleLog.storeLog(
                            "DSL_WARN",
                            String.format(
                                    "[%s] %s states.%s.delete: written only for a root with a behaviour class (%s);"
                                            + " deleting %s is not guarded.",
                                    e.domainClassName(), e.getName(), m.field(), SPLIT_ROOT, e.getName()));
                }
            }
            return;
        }
        SourceCode c = ctx(e);
        boolean kt = c.syntax() == Syntax.KOTLIN;
        if (!kt && c.syntax() != Syntax.JAVA) return;
        // The invariant rule writes the class's one @PreRemove and calls this check from it.
        boolean annotate = !(DddInvariantRules.marksRemoval(e) && c.hasRule(DddInvariantRules.REMOVING_RULE));

        List<String> tests = new ArrayList<String>();
        for (EntitySpec.StateMachine m : guards) {
            String type = simple(field(e, m.field()).typeName());
            tests.add(m.deletable().isEmpty() ? "false" : anyOf(m.field(), qualified(type, m.deletable())));
            ErrorCatalog.record(
                    refusalCode(e, m.field(), EntitySpec.DELETE),
                    "{3} cannot be deleted when {2} is {4}; it must be {5}");
        }
        String test = tests.size() == 1 ? tests.get(0) : "(" + join(tests, ") && (") + ")";

        c.varLine("fieldList", "")
         .varLine("fieldList", "/** Whether this row may be deleted now: the states its lifecycle names (states: delete). */");
        if (kt) c.varLine("fieldList", "fun canDelete(): Boolean = %s", test);
        else c.varLine("fieldList", "public boolean canDelete() {")
              .varLine("fieldList", "    return %s;", test)
              .varLine("fieldList", "}");

        c.varLine("fieldList", "")
         .varLine("fieldList", "/** Refuses a delete in any other state: 409, and the row stays. */");
        if (annotate) c.varLine("fieldList", "@jakarta.persistence.PreRemove");
        c.varLine("fieldList", kt ? "fun checkDeletable() {" : "void checkDeletable() {");
        for (EntitySpec.StateMachine m : guards) {
            String type = simple(field(e, m.field()).typeName());
            String allowed = "[" + join(m.deletable(), ", ") + "]";
            c.varLine(
                            "fieldList",
                            "    if (!(%s))",
                            m.deletable().isEmpty() ? "false" : anyOf(m.field(), qualified(type, m.deletable())))
                    .varLine(
                            "fieldList",
                            kt
                                    ? "        throw io.elasticore.springboot3.validation.InvariantViolationException(\"%s\","
                                    : "        throw new io.elasticore.springboot3.validation.InvariantViolationException(\"%s\",",
                            refusalCode(e, m.field(), EntitySpec.DELETE))
                    .varLine(
                            "fieldList",
                            "            \"%s cannot be deleted when %s is \" + this.%s + \"; it must be %s\",",
                            e.getName(),
                            m.field(),
                            m.field(),
                            allowed)
                    .varLine(
                            "fieldList",
                            kt
                                    ? "            this.%s.toString(), \"%s\","
                                    : "            String.valueOf(this.%s), \"%s\",",
                            m.field(),
                            allowed)
                    .varLine(
                            "fieldList",
                            kt ? "            %s)" : "            %s);",
                            labels(e, m.field(), type, kt, qualified(type, m.deletable())));
        }
        c.varLine("fieldList", "}");
    }

    private static List<String> qualified(String type, List<String> states) {
        List<String> out = new ArrayList<String>();
        for (String s : states) out.add(type + "." + s);
        return out;
    }

    /**
     * The values a refusal adds after the two codes, said by their labels in
     * the response's language: {2} the field, {3} the entity, {4} the state
     * it is in, {5} the states the step needs - here the mover's "from".
     * Without a label each reads as {0} and {1} do: the list framed as the
     * code list beside it (Java: Arrays.toString, Kotlin: joinToString(" or ")).
     */
    private static String labels(EntitySpec e, String field, String type, boolean kt) {
        return labels(e, field, type, kt, null);
    }

    /**
     * The same, the states the step needs named (a delete's, whose {1} is
     * "[A, B]" in both languages); null for the method's "from".
     */
    private static String labels(EntitySpec e, String field, String type, boolean kt, List<String> allowed) {
        String label = "io.elasticore.springboot3.validation.Label";
        String states = allowed == null ? (kt ? "*from" : "from") : join(allowed, ", ");
        String list = allowed == null && kt ? "anyOf" : "listOf";
        return String.format(
                "%s, %s, %s.of(\"%s\", this.%s), %s." + list + "(\"%s\"%s)",
                DddInvariantRules.label(DddInvariantRules.fieldKey(e, field(e, field)), kt),
                DddInvariantRules.label(e.getName(), kt),
                label,
                type,
                field,
                label,
                type,
                states.isEmpty() ? "" : ", " + states);
    }

    /** The message code of a refused lifecycle step: state.<Entity>.<field>.<command>. */
    public static String refusalCode(EntitySpec e, String field, String command) {
        return "state." + e.getName() + "." + field + "." + command;
    }

    /** The check alone, for the commands that move this lifecycle together with another. */
    private void requirer(SourceCode c, EntitySpec e, EntitySpec.StateMachine m, String type, boolean kt, boolean summary) {
        String field = m.field();
        c.varLine("fieldList", "");
        if (summary) {
            c.varLine("fieldList", "/**")
             .varLine("fieldList", " * Refuses the command unless %s is a state it starts in; moves nothing.", field);
            for (String line : lifecycle(e, m, type)) c.varLine("fieldList", "%s", line.isEmpty() ? " *" : " * " + line);
            c.varLine("fieldList", " */");
        } else {
            c.varLine("fieldList", "/** Refuses the command unless %s is a state it starts in; moves nothing. */", field);
        }
        if (kt) {
            c.varLine("fieldList", "private fun require%s(command: String, vararg from: %s) {", cap(field), type)
                    .varLine("fieldList", "    if (this.%s !in from)", field)
                    .varLine(
                            "fieldList",
                            "        throw io.elasticore.springboot3.validation.InvariantViolationException(\"%s\" + command,",
                            refusalCode(e, field, ""))
                    .varLine(
                            "fieldList",
                            "            \"%s cannot \" + command + \" when %s is \" + this.%s + \"; it must be \" + from.joinToString(\" or \"),",
                            e.getName(),
                            field,
                            field)
                    .varLine("fieldList", "            this.%s.toString(), from.joinToString(\" or \"),", field)
                    .varLine("fieldList", "            %s)", labels(e, field, type, true))
                    .varLine("fieldList", "}");
        } else {
            c.varLine("fieldList", "private void require%s(String command, %s... from) {", cap(field), type)
                    .varLine("fieldList", "    for (%s allowed : from) {", type)
                    .varLine("fieldList", "        if (allowed == this.%s) return;", field)
                    .varLine("fieldList", "    }")
                    .varLine(
                            "fieldList",
                            "    throw new io.elasticore.springboot3.validation.InvariantViolationException(\"%s\" + command,",
                            refusalCode(e, field, ""))
                    .varLine(
                            "fieldList",
                            "            \"%s cannot \" + command + \" when %s is \" + this.%s + \"; it must be \" + java.util.Arrays.toString(from),",
                            e.getName(),
                            field,
                            field)
                    .varLine(
                            "fieldList", "            String.valueOf(this.%s), java.util.Arrays.toString(from),", field)
                    .varLine("fieldList", "            %s);", labels(e, field, type, false))
                    .varLine("fieldList", "}");
        }
    }

    private static String anyOf(String field, List<String> states) {
        StringBuilder test = new StringBuilder();
        for (String s : states) {
            if (test.length() > 0) test.append(" || ");
            test.append("this.").append(field).append(" == ").append(s);
        }
        return test.toString();
    }

    /**
     * The lifecycle in words, for the reader of the generated class: where a
     * row starts, each move, the states no command leaves, and the states no
     * command reaches.
     */
    public static List<String> lifecycle(EntitySpec e, EntitySpec.StateMachine m, String type) {
        List<String> out = new ArrayList<String>();
        out.add("");
        out.add("Lifecycle of " + m.field() + " (" + type + "), from the DSL's states:");
        if (m.initial() != null) out.add("  start:  " + m.initial());
        java.util.Set<String> leaves = new java.util.LinkedHashSet<String>();
        java.util.Set<String> reached = new java.util.LinkedHashSet<String>();
        if (m.initial() != null) reached.add(m.initial());
        for (EntitySpec.Move move : m.moves()) {
            String with = "";
            for (EntitySpec.StateMachine other : e.machinesOf(move.command())) {
                if (other != m && e.lifecycleProblem(other) == null) with += (with.isEmpty() ? "  (with " : ", ") + other.field();
            }
            if (!with.isEmpty()) with += ")";
            out.add("  " + move.command() + ":" + pad(move.command()) + join(move.from(), ", ") + " -> " + move.to() + with);
            leaves.addAll(move.from());
            reached.add(move.to());
        }
        List<String> end = new ArrayList<String>();
        for (String s : reached) {
            if (!leaves.contains(s)) end.add(s);
        }
        if (!end.isEmpty()) out.add("  end:    " + join(end, ", ") + (end.size() == 1
                ? " - no command leaves it" : " - no command leaves them"));
        List<String> constants = e.enumConstantNamesOf(type);
        if (constants != null) {
            List<String> never = new ArrayList<String>();
            for (String s : constants) {
                if (!reached.contains(s) && !leaves.contains(s)) never.add(s);
            }
            if (!never.isEmpty()) out.add("  unused: " + join(never, ", ") + " - no command moves a row there");
        }
        for (Stamp s : stamps(e, false)) {
            if (s.machine == m) out.add("  stamp:  " + s.field.name() + " - the time it last entered " + s.state);
        }
        return out;
    }

    private static String pad(String command) {
        StringBuilder sb = new StringBuilder(" ");
        for (int i = command.length() + 1; i < 7; i++) sb.append(' ');
        return sb.toString();
    }

    /** SHIPPED raises Shipped: the event @event declares under the state's name, if any. */
    static String eventFor(EntitySpec e, String state) {
        String wanted = state.replace("_", "");
        for (String event : e.events()) {
            if (event.equalsIgnoreCase(wanted)) return event;
        }
        return null;
    }

    private static EntitySpec.CommandSpec command(EntitySpec e, String name) {
        for (EntitySpec.CommandSpec cmd : e.commands()) {
            if (cmd.name().equals(name)) return cmd;
        }
        return null;
    }

    static FieldSpec field(EntitySpec e, String name) {
        for (FieldSpec f : e.fields()) {
            if (f.name().equals(name)) return f;
        }
        return null;
    }

    private static String simple(String type) {
        if (type == null) return null;
        String t = type.trim();
        if (t.endsWith("?")) t = t.substring(0, t.length() - 1);
        int dot = t.lastIndexOf('.');
        return dot >= 0 ? t.substring(dot + 1) : t;
    }

    private static String cap(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String join(List<String> items, String sep) {
        StringBuilder out = new StringBuilder();
        for (String s : items) {
            if (out.length() > 0) out.append(sep);
            out.append(s);
        }
        return out.toString();
    }
}
