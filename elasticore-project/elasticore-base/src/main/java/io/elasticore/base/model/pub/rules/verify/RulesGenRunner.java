package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.ModelDomain;
import io.elasticore.base.extract.FileBasedSourceFileAccessFactory;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.pub.rules.ArtifactTarget;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.RuleCatalog;
import io.elasticore.base.model.pub.rules.RuleEngine;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.util.FileOrder;
import io.elasticore.base.util.HashUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Source generation through the 3.0 rule pipeline. Driven by the elcore3
 * gradle task, alongside - never replacing - the existing elcore task.
 *
 *   ./gradlew elcore3 [-Pdomain=content] [-Pv3|-Pv2] [-Pforce]
 *
 * Modes (layered Java; DDD, hexagonal and Kotlin are always v3):
 *   default : v3 since 3.0.261028-rc3 - the v3 templates (used-imports only,
 *             rule-emitted class annotations, per-entity method selection);
 *             a project that chose nothing and holds code 2.x generated is
 *             stopped instead (twoXGenerated)
 *   -Pv3    : v3, chosen - also output = 'v3' in the elasticore block
 *   -Pv2    : the 2.x templates, output verified byte-identical by
 *             elcoreRulesCheck - also output = 'v2', or jpa-springboot named
 *             in a domain's env.yml
 *
 * File safety mirrors 2.x writeSrcCode: a file carrying the generate-once
 * marker is never touched, and a file whose //ecd: hash shows developer
 * edits is skipped unless -Pforce is given. Diff-based merging of developer
 * edits is improvement 2 and not wired yet, so skipping is the safe default.
 */
public final class RulesGenRunner {

    private final String projectRoot;
    private final boolean v3;
    private final boolean force;

    /**
     * Kotlin output: the kt bundle, the kt skeletons, and .kt files under
     * src/main/kotlin. Only the artifacts the kt bundle covers are emitted -
     * an artifact whose rules still write Java signatures is skipped rather
     * than written in the wrong language.
     */
    private final boolean kotlin;

    /**
     * TypeScript output: the model a browser sees, as .ts under src/main/ts.
     * Only the data artifacts - a DTO and an enum are the whole surface, since
     * nothing else the DSL declares runs on that side.
     */
    private final boolean typescript;

    /** The house style the build asked for, or none. */
    private final io.elasticore.base.model.pub.rules.CodeStyle style =
            io.elasticore.base.model.pub.rules.CodeStyle.fromSystemProperties();

    /** Module alias -> root path, for a namespace that redirects across modules. */
    private Map<String, String> moduleRoots = java.util.Collections.emptyMap();

    /** Where the domain being generated writes, when the project has modules. */
    private String domainRoot;

    /** The folder of the domain being generated, for -PlistRules to show its settings. */
    private File domainDir;

    /** Package prefix -> module alias, as the domain's env.yml declares it. */
    private Map<String, String> packageModuleMap;

    private int wrote = 0;
    private int unchanged = 0;
    private int skipped = 0;

    /**
     * Artifacts that could not be written.
     *
     * Counted apart from a skip because the two mean opposite things: a skip
     * is a decision some rule made about a file, and this is the absence of
     * one. Both used to land in the same number, so a rule set that threw on
     * every entity of a domain ended the run the same way a clean one did -
     * zero exit, a line in the log, and a project missing files nobody was
     * told about.
     */
    private int failed = 0;
    private final List<String> notes = new ArrayList<String>();

    /** The notices of removed DSL this run has said (RemovedDsl): one per declaration. */
    private final java.util.Set<String> deprecationsSaid = new java.util.HashSet<String>();

    private RulesGenRunner(String projectRoot, boolean v3, boolean force,
                           boolean kotlin, boolean typescript) {
        this.projectRoot = projectRoot;
        this.v3 = v3;
        this.force = force;
        this.kotlin = kotlin;
        this.typescript = typescript;
        SpecFactory.valueObjectsInDto(false);
        SpecFactory.embeddedDtos(SpecFactory.EmbeddedDtos.TOWARD_DTO, false);
        SpecFactory.valueListsInDto(false);
        SpecFactory.sortsShownOnly(false);
        SpecFactory.rootsSplitByDefault(false);
        SpecFactory.lifecyclesInService(false);
        SpecFactory.commandOnlyRoots(false);
        SpecFactory.referenceRequiredByKey(false);
        SpecFactory.compatibleServer(false);
    }

    /**
     * The first domain whose own rule selection exists only in v3, as a line
     * for the log - or null when every domain is content with the 2.x mode.
     */
    static String domainAskingForV3(List<ECoreModel> models) {
        if (models == null) return null;
        for (ECoreModel model : models) {
            java.util.List<String> rules = RulesConfig.domainList(model, "publisher.rules");
            if (rules == null) continue;
            for (String rule : rules) {
                if (needsV3(rule)) {
                    return "domain '" + model.getInternalDomainName() + "' names " + rule;
                }
            }
        }
        return null;
    }

    /**
     * The first domain whose env.yml names the 2.x bundle, jpa-springboot -
     * the initialization wizard wrote it for a layered Java domain before
     * 3.0.261028-rc3 - as a line for the log, or null.
     */
    static String domainKeepingTwoX(List<ECoreModel> models) {
        if (models == null) return null;
        for (ECoreModel model : models) {
            java.util.List<String> rules = RulesConfig.domainList(model, "publisher.rules");
            if (rules == null) continue;
            for (String rule : rules) {
                if (RulesConfig.DEFAULT_BUNDLE.equals(rule.trim())) {
                    return "domain '" + model.getInternalDomainName() + "' names " + RulesConfig.DEFAULT_BUNDLE;
                }
            }
        }
        return null;
    }

    /**
     * A source file a 2.x generator wrote, under any of the roots, or null.
     *
     * Every generated file starts with its hash line, which ends in the
     * version of the generator that last changed it: "//ecd:...H..._V2.1".
     * One from 1.x or 2.x is a project that has run before 3.0. A project
     * that ran a 3.0 release candidate in the 2.x-compatible mode carries
     * "_V3.0" like any other and is not seen here - its env.yml names
     * jpa-springboot when the wizard wrote it (domainKeepingTwoX), and its
     * last run is in build/elasticore/server.mode, which generateAll reads
     * too. A clean build deletes that file: such a project, cleaned and
     * never told, is the one case left that gets the 3.0 code unasked.
     */
    static String twoXGenerated(java.util.Collection<String> roots) {
        for (String root : roots) {
            File sources = new File(root, "src/main/java");
            if (!sources.isDirectory()) continue;
            final String[] found = new String[1];
            try {
                java.nio.file.Files.walkFileTree(sources.toPath(), new java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
                    @Override
                    public java.nio.file.FileVisitResult visitFile(java.nio.file.Path file,
                            java.nio.file.attribute.BasicFileAttributes attrs) {
                        if (!file.toString().endsWith(".java")) return java.nio.file.FileVisitResult.CONTINUE;
                        String first = firstLine(file.toFile());
                        if (first != null && first.startsWith(String.valueOf((char) 0xFEFF))) first = first.substring(1);
                        if (first != null && first.startsWith("//ecd:")
                                && (first.contains("_V1.") || first.contains("_V2."))) {
                            found[0] = sources.toPath().relativize(file).toString().replace('\\', '/');
                            return java.nio.file.FileVisitResult.TERMINATE;
                        }
                        return java.nio.file.FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException unreadable) {
                // A tree that cannot be walked holds nothing this can name.
            }
            if (found[0] != null) return found[0];
        }
        return null;
    }

    private static String firstLine(File file) {
        try (java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(
                new java.io.FileInputStream(file), StandardCharsets.UTF_8))) {
            return in.readLine();
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * A domain rule the DSL states and the selected rules do not carry - an
     * @access on a 2.x bundle, states: without the DDD rules - would be
     * ignored without a word, and a password stored as typed. Said instead.
     */
    private void warnUnenforced(ECoreModel model) {
        // The selection the engine runs (RulesConfig.resolveRules): the
        // domain's list, else the build's property, else the bundle - plus
        // the rule sets the build adds. Where it came from decides the
        // advice: a list replaces the architecture's bundle, so declaring an
        // architecture does nothing for it.
        java.util.List<String> declared = configuredRules();
        String property = System.getProperty(RulesConfig.PROP_RULES);
        String listKey = null;
        java.util.List<String> named = declared;
        if (declared != null) {
            listKey = kotlin && domainConfig("publisher.rules.kt") != null ? "publisher.rules.kt" : "publisher.rules";
        } else if (property != null && !property.trim().isEmpty()) {
            listKey = RulesConfig.PROP_RULES;
            named = RulesConfig.configuredList(property);
        }
        java.util.List<String> selection =
                withAddedRules(named != null ? named : java.util.Collections.singletonList(defaultBundle()));
        String bundle = named == null ? defaultBundle() : namesTwoXBundle(named) ? RulesConfig.DEFAULT_BUNDLE : null;
        boolean access = selectsNamed("ServiceAccessRules", selection);
        // A layered bundle writes states: and @stamp in the CoreService (jpa-service-state, issue 320), and
        // says itself what it leaves out.
        boolean dddStates = selectsNamed("DddStateRules", selection);
        // Not where a domain-model rule set is added to the bundle: that selection is not a plain layered one.
        boolean serviceStates = selectsNamed("ServiceStateRules", selection) && !composesDomainModel();
        boolean derive = selectsNamed("DddDeriveRules", selection);
        boolean commands = selectsNamed("DddCommandRules", selection);
        boolean keeps = selectsNamed("JpaEntityAnnotationRules", selection)
                || selectsNamed("MyBatisMapperRules", selection)
                || selectsNamed("MongoServiceFileRules", selection);
        RulesConfig.Persistence persistence = persistence();
        String keepingSet = keepingRuleSet(persistence);
        // The bundles that carry the lifecycle and the derived values: none over MongoDB.
        String domainModelBundles;
        RulesConfig.Language language = kotlin ? RulesConfig.Language.KOTLIN : RulesConfig.Language.JAVA;
        try {
            domainModelBundles = RulesConfig.bundleFor(RulesConfig.Architecture.HEXAGONAL, language, persistence)
                    + " or " + RulesConfig.bundleFor(RulesConfig.Architecture.DOMAIN_MODEL, language, persistence);
        } catch (IllegalArgumentException noDomainModel) {
            domainModelBundles = null;
        }
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity entity = all.get(i);
            String name = entity.getIdentity().getName();
            java.util.Map<String, io.elasticore.base.model.core.Annotation> meta = entity.getMetaInfo().getMetaAnnotationMap();
            boolean wantsAccess = meta != null && (meta.containsKey("access") || meta.containsKey("owner"));
            boolean wantsDerive = false;
            boolean wantsStamp = false;
            boolean wantsKept = false;
            ModelComponentItems<io.elasticore.base.model.entity.Field> fields = entity.getItems();
            for (int j = 0; fields != null && j < fields.size(); j++) {
                io.elasticore.base.model.entity.Field f = fields.get(j);
                if (f.hasAnnotation("password") || f.hasAnnotation("access")) wantsAccess = true;
                if (f.hasAnnotation("snapshot") || f.hasAnnotation("compute")) wantsDerive = true;
                if (f.hasAnnotation("stamp")) wantsStamp = true;
                if (f.hasAnnotation(io.elasticore.base.model.pub.rules.base.SoftDelete.DELETED)) wantsKept = true;
            }
            // The CoreService writes the lifecycle of an entity that is not split for its behaviour (@behavior).
            boolean states =
                    dddStates || (serviceStates && !entity.getMetaInfo().hasMetaAnnotation("behavior"));
            String missing = null;
            String ruleSet = null;
            if (wantsAccess && !access) {
                missing = "@access, @owner and @password (jpa-service-access)";
                ruleSet = "jpa-service-access";
            } else if (!entity.getStates().isEmpty() && !states) {
                missing = wantsStamp ? "states: and @stamp (ddd-state)" : "states: (ddd-state)";
                ruleSet = "ddd-state";
            } else if (wantsStamp && !states) {
                missing = "@stamp (ddd-state)";
                ruleSet = "ddd-state";
            } else if (!commands && declaresCommands(entity, states)) {
                // Without the rule set the commands are not served, and nothing said so.
                missing = "commands: (ddd-command)";
                ruleSet = "ddd-command";
            } else if (wantsKept && !keeps) {
                // The 2.x-compatible bundle writes no delete that keeps the row: a delete would remove it.
                missing = "@deleted (" + keepingSet + ")";
                ruleSet = keepingSet;
            } else if (wantsDerive && !derive) {
                missing = "@snapshot and @compute (ddd-derive)";
                ruleSet = "ddd-derive";
            }
            if (missing != null) {
                io.elasticore.base.util.ConsoleLog.storeLog(
                        "DSL_WARN",
                        unenforcedWarning(
                                model.getInternalDomainName(),
                                name,
                                missing,
                                ruleSet,
                                listKey,
                                bundle,
                                domainModelBundles));
            }
        }
    }

    /**
     * Whether the entity declares a command the selection leaves to ddd-command: any, or - where the lifecycle
     * is written (states) - one that is no move of states:, which the lifecycle's rules write or say.
     */
    static boolean declaresCommands(Entity entity, boolean states) {
        if (entity.getCommands() == null || entity.getCommands().isEmpty()) return false;
        if (!states) return true;
        for (String command : entity.getCommands().keySet()) {
            boolean move = false;
            for (java.util.Map<String, String> machine : entity.getStates().values()) {
                if (machine.containsKey(command)) move = true;
            }
            if (!move) return true;
        }
        return false;
    }

    /** Whether a rule list names the 2.x bundle, which the wizard wrote for a layered Java domain before 3.0.261028-rc3. */
    static boolean namesTwoXBundle(java.util.List<String> rules) {
        for (String rule : rules) {
            if (RulesConfig.DEFAULT_BUNDLE.equals(rule.trim())) return true;
        }
        return false;
    }

    /** The rule set that writes a delete keeping the row (@deleted) for a domain of this persistence. */
    static String keepingRuleSet(RulesConfig.Persistence persistence) {
        if (persistence == RulesConfig.Persistence.MYBATIS) return "mybatis-mapper";
        if (persistence == RulesConfig.Persistence.MONGO) return "mongo-service-file";
        return "jpa-entity-annotations";
    }

    /**
     * The warning for a rule the DSL states and the selection does not carry,
     * with the advice that fits where the selection came from.
     *
     * listKey: where the list that is the selection was named - the env.yml
     * key (publisher.rules, publisher.rules.kt) or the build's property
     * (RulesConfig.PROP_RULES) - or null when the selection is a bundle.
     * bundle: the bundle that is the selection, or jpa-springboot when a
     * list names it, else null. domainModelBundles: the bundles that carry
     * the lifecycle and the derived values for this domain, or null where
     * there are none (MongoDB).
     *
     * A list replaces the architecture's bundle, so the advice is the list or
     * the adding form; the 2.x bundle takes neither an architecture nor an
     * added rule set, so the advice is the 3.0 code; any other bundle is a
     * layered one, which the domain-model bundles extend.
     */
    static String unenforcedWarning(
            String domain,
            String entity,
            String missing,
            String ruleSet,
            String listKey,
            String bundle,
            String domainModelBundles) {
        String head = String.format(
                "[%s] %s declares %s, which the selected rules do not enforce - nothing is checked, derived or hashed. ",
                domain, entity, missing);
        boolean domainModel =
                "ddd-state".equals(ruleSet) || "ddd-derive".equals(ruleSet) || "ddd-command".equals(ruleSet);
        boolean fromProperty = RulesConfig.PROP_RULES.equals(listKey);
        String list = fromProperty ? "-D" + RulesConfig.PROP_RULES : listKey;
        String where = fromProperty ? "The build's " + list : listKey + " in env.yml";
        if (domainModel && domainModelBundles == null) {
            return head
                    + String.format(
                            "This domain's mode has no domain-model bundle: %s and the domain-model rule sets it works on"
                                    + " are generated for JPA and MyBatis (architecture = 'ddd' or 'hexagonal').",
                            ruleSet);
        }
        if (RulesConfig.DEFAULT_BUNDLE.equals(bundle)) {
            String move = listKey != null
                    ? String.format(
                            "%s names %s, the code 2.x generates, which has no %s; the 3.0 code carries it: take %s"
                                    + " out of the list (leave the list out for the architecture's bundle), and output ="
                                    + " 'v2' out of the elasticore { } block if it is there",
                            where, bundle, ruleSet, bundle)
                    : String.format(
                            "The code 2.x generates (output = 'v2', bundle %s) has no %s; the 3.0 code carries it:"
                                    + " elasticore { output = 'v3' }",
                            bundle, ruleSet);
            String architecture = !domainModel
                    ? ""
                    : listKey != null
                            ? ", and declare architecture = 'ddd' or 'hexagonal'"
                            : " with architecture = 'ddd' or 'hexagonal'";
            return head + move + architecture + " - see elasticore-migration-guide.md.";
        }
        if (listKey != null) {
            return head
                    + String.format(
                            "%s replaces the architecture's bundle rather than adding to it, and its list does not name"
                                    + " %s. To add rule sets to the bundle, leave %s out and name them in rules = [...]"
                                    + " in the elasticore { } block (-Delasticore.publisher.rules.add=...); to keep the"
                                    + " list, name %s in it.",
                            where,
                            ruleSet,
                            list,
                            domainModel
                                    ? "a bundle that carries " + ruleSet
                                            + " with the domain-model rule sets it works on (" + domainModelBundles
                                            + ")"
                                    : ruleSet);
        }
        if ("ddd-state".equals(ruleSet)) {
            // Added to a layered bundle, ddd-state writes the initial state alone: the rest lives in a behaviour class.
            return head
                    + String.format(
                            "The %s bundle does not carry %s, and adding it to this bundle sets the initial state only:"
                                    + " the commands, the moves they check, @stamp and the delete: guard are written for"
                                    + " a root with a behaviour class - a root that is not @editable, with architecture ="
                                    + " 'ddd' or 'hexagonal'.",
                            bundle, ruleSet);
        }
        if ("ddd-command".equals(ruleSet)) {
            // Added to a layered bundle, ddd-command writes nothing: a command lives in a behaviour class.
            return head
                    + String.format(
                            "The %s bundle does not carry %s, which writes a command in the root's behaviour class"
                                    + " and serves it as POST /{id}/<command> - a root that is not @editable, with"
                                    + " architecture = 'ddd' or 'hexagonal'. The commands are not served, and the"
                                    + " TypeScript client offers none.",
                            bundle, ruleSet);
        }
        return head
                + String.format(
                        "The %s bundle does not carry %s. Declare architecture = 'ddd' or 'hexagonal', or add the rule set.",
                        bundle, ruleSet);
    }

    /**
     * A command given a move in states: after its behaviour class was written
     * still has the stub that throws - and the stub overrides the move, so
     * every call is a 500. The class is the developer's; it is said rather
     * than rewritten.
     */
    private void warnStubsOverMoves(List<EntitySpec> specs) {
        for (EntitySpec e : specs) {
            if (e.stateMachines().isEmpty()) continue;
            ArtifactTarget behavior = target(e.pkg("entity"), e.getName());
            File file = new File(rootFor(behavior) + "/" + behavior.relativePath());
            if (!file.isFile()) continue;
            String text;
            try {
                text = new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            } catch (java.io.IOException ex) {
                continue;
            }
            java.util.Set<String> warned = new java.util.HashSet<String>();
            for (EntitySpec.StateMachine m : e.stateMachines()) {
                for (EntitySpec.Move move : m.moves()) {
                    // A lifecycle left out keeps its commands abstract: the stub is then needed.
                    if (!e.lifecycleAccepts(move.command()) || !warned.add(move.command())) continue;
                    if (text.contains(e.getName() + "." + move.command() + ": write the rule")) {
                        io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", String.format(
                                "[%s] %s.%s is a move of states:, but %s still has the stub that throws and"
                                        + " overrides it - delete the stub from %s.",
                                e.domainClassName(), e.getName(), move.command(), e.getName(), behavior.relativePath()));
                    }
                }
            }
        }
    }

    /** Whether the selection includes a rule set of this class name (named, so the runner imports no rule set). */
    private boolean selectsNamed(String simpleName) {
        return selectsNamed(simpleName, contributingRules());
    }

    /** Whether these rule names include a rule set of this class name. */
    private static boolean selectsNamed(String simpleName, java.util.List<String> names) {
        for (String name : names) {
            try {
                for (io.elasticore.base.model.pub.rules.CodeRules rs : RuleCatalog.standard().rulesOf(name)) {
                    if (rs.getClass().getSimpleName().equals(simpleName)) return true;
                }
            } catch (IllegalArgumentException notOnThisClasspath) {
                // a project's own rule set: not one of these
            }
        }
        return false;
    }

    /**
     * The rule sets the build adds that write code: all of them but
     * ossie-export, the opt-in for the semantic model, which the 2.x generator
     * exports too (ModelExtractor) - a build keeping 2.x's code may name it.
     */
    static java.util.List<String> addedCodeRules() {
        java.util.List<String> added = new ArrayList<String>(RulesConfig.addedRules());
        added.removeAll(java.util.Collections.singleton(
                io.elasticore.base.model.pub.ossie.OssieSemanticModelExporter.RULE_SET));
        return added;
    }

    /** Whether a rule name exists only as a v3 reading (the DDD, hexagonal and clean bundles). */
    static boolean needsV3(String rule) {
        if (rule == null) return false;
        String r = rule.trim();
        return r.startsWith("ddd-")
                || r.startsWith("hexagonal-")
                || r.startsWith("hex-")
                || r.endsWith("-v3")
                || r.equals("jpa-write-guard")
                || r.equals("spring-api-errors")
                || r.equals("jpa-value-object-boundary")
                || r.equals("jpa-service-access")
                || r.equals("spring-signin-refresh");
    }

    /** Where an artifact of the language being generated goes. */
    private ArtifactTarget target(String packageName, String className) {
        if (typescript) {
            // One flat directory: a module path is a path, and the package
            // a Java type sits in says nothing about where a browser would
            // look for it.
            return ArtifactTarget.of("ts", "src/main/ts", "ts", "", className, false);
        }
        return kotlin
                ? ArtifactTarget.kotlin(packageName, className)
                : ArtifactTarget.java(packageName, className);
    }

    public static void main(String[] args) {
        int status = run(args);
        if (status != 0) System.exit(status);
    }

    /**
     * One generation, and the answer a build acts on: 0, or 1 when the build
     * has to stop. main exits with it. A test calls this instead, so that a
     * model the generator refuses fails the test with the generator's own
     * explanation, rather than ending the JVM every other test runs in.
     */
    static int run(String[] args) {
        // The value types this engine writes and the 2.x generator does not
        // (Instant, UUID, short ...): on for this run, off after it, so a 2.x
        // generation in the same JVM resolves them as it always did.
        io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes(true);
        // The @expose search DTOs' fields, collected once for this run and forgotten at its end (issue 376).
        SpecFactory.exposedSearchPerRun(true);
        try {
            return generateAll(args);
        } finally {
            SpecFactory.exposedSearchPerRun(false);
            // A run that ended on an exception has still written what it
            // wrote: the cache follows the files (a no-op when it already has).
            if (merging != null) {
                merging.saveCache();
                merging = null;
            }
            io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes(false);
            // A migration check that ended on an exception: its output goes back, nothing was written.
            if (preview != null) {
                System.setOut(preview.shown());
                preview = null;
            }
            // What this run said of its applications is not the next caller's.
            SpecFactory.applicationSignIns(-1, null);
            // Nor what it said of the server a client talks to.
            SpecFactory.compatibleServer(false);
            // Nor where it wrote the lifecycles (issue 320).
            SpecFactory.lifecyclesInService(false);
            // Nor what it found 3.1 changes (issue 406).
            io.elasticore.base.model.pub.rules.UpgradeNotes.reset();
        }
    }

    private static int generateAll(String[] args) {
        String basePath = System.getProperty("elasticore.base.path");
        if (basePath == null) basePath = System.getProperty("user.dir");

        // What an earlier run in this JVM found is not this run's to report.
        io.elasticore.base.model.pub.rules.ModelCheck.reset();
        io.elasticore.base.model.pub.rules.UpgradeNotes.reset();
        io.elasticore.base.model.pub.rules.SourceCode.resetWarnings();
        SpecFactory.applicationSignIns(-1, null);
        io.elasticore.base.model.pub.rules.mybatis.MyBatisTables.forgetOutboxes();
        io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.aggregateBoundaries(null);

        // The generation the build chose: -Pv3 / output = 'v3', or -Pv2 /
        // output = 'v2' for the code 2.x generates. Neither is the default -
        // the 3.0 code since 3.0.261028-rc3 - decided once the model is read.
        // elcoreMigrationCheck: the 3.0 build as it would run, whatever the build keeps now.
        boolean checking = Boolean.getBoolean(PROP_MIGRATION_CHECK);
        // elcoreValidate: the build as it is configured, nothing written, and whether the project is up to date.
        boolean validating = Boolean.getBoolean(PROP_VALIDATE);
        if (checking && validating) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] run the migration check and the validation apart");
            return 1;
        }
        // A report of an earlier validation must not stand for a run that stops before it writes its own.
        if (validating) {
            new File(basePath, "build/elasticore/validate.md").delete();
            new File(basePath, "build/elasticore/validate.json").delete();
        }
        // Nor the reason an earlier check failed for (issue 481).
        String failureFile = System.getProperty(PROP_FAILURE_FILE);
        if ((checking || validating)
                && failureFile != null
                && !failureFile.trim().isEmpty()) {
            new File(failureFile.trim()).delete();
        }
        boolean v3Asked = checking || Boolean.getBoolean("elasticore.rules.v3");
        boolean v2Asked = !checking && Boolean.getBoolean("elasticore.rules.v2");
        if (v3Asked && v2Asked) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] both generations asked for (-Pv2 and -Pv3, or"
                    + " output and the other switch) - choose one");
            return 1;
        }
        // elasticore { runtimePackages }: checked before the model is read, so a mistyped mapping says so at once.
        RuntimePackages runtimePackages;
        try {
            runtimePackages = RuntimePackages.fromSystemProperties();
        } catch (IllegalArgumentException e) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + e.getMessage() + ". No source was written.");
            return 1;
        }
        boolean v3 = v3Asked;
        boolean force = Boolean.getBoolean("elasticore.rules.force");
        boolean kotlin = Boolean.getBoolean("elasticore.rules.kt");
        boolean typescript = Boolean.getBoolean("elasticore.rules.ts");

        // A build that declared a language gets the switch derived from it
        // rather than set beside it. The two used to be spelled separately -
        // a bundle naming Kotlin and a property naming the tree - and the
        // pairing that disagrees is what the rule guide warns about and what
        // SourceCode.requireSyntax throws on much later. One word decides it.
        RulesConfig.Language declaredLanguage = RulesConfig.declaredLanguage();
        if (declaredLanguage != null) {
            kotlin = kotlin || declaredLanguage == RulesConfig.Language.KOTLIN;
            typescript = typescript || declaredLanguage == RulesConfig.Language.TYPESCRIPT;
        }
        // The architecture decides the mode the same way the language decides
        // its switch. A domain model and a hexagon exist only as v3 bundles -
        // their skeletons live under v3/ - so declaring either and getting the
        // 2.x mode sent every DDD artifact looking for a template that does
        // not exist. The samples never showed it because their builds set
        // elasticore.rules.v3 by hand; a real project declares two words.
        RulesConfig.Architecture declaredArchitecture = RulesConfig.declaredArchitecture();
        if (declaredArchitecture == RulesConfig.Architecture.DOMAIN_MODEL
                || declaredArchitecture == RulesConfig.Architecture.HEXAGONAL) {
            v3 = true;
        }
        // 2.x's code is layered Java: there is no 2.x domain model, hexagon
        // or Kotlin to keep.
        if (v2Asked && (v3 || kotlin)) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] -Pv2 / output = 'v2' asks for the code 2.x generates,"
                    + " which is layered Java - not " + (kotlin ? "Kotlin" : "architecture " + declaredArchitecture));
            return 1;
        }
        String domainFilter = System.getProperty("elasticore.domain");

        // A multi-module project keeps its blueprints per module, and names
        // those modules the same way the 2.x extractor is told about them.
        String modulePaths = System.getProperty("elasticore.modules");

        if (checking && (typescript || kotlin)) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] the migration check reads a Java project - not "
                    + (kotlin
                            ? "Kotlin: run elcoreValidate, which lists the files the build would change"
                            : "the TypeScript client"));
            return 1;
        }
        if (typescript || kotlin) {
            System.out.println("[elcore3] mode      : " + (typescript ? "typescript" : "kotlin"));
        }
        System.out.println("[elcore3] project   : " + basePath);

        // The guides go beside the model here as well as in ModelExtractor.
        // A project on a bundle is the one meeting these documents for the
        // first time, and until now it was the only one that never received
        // them - both rule-engine sample modules had an empty blueprint root.
        if (!Boolean.getBoolean("elasticore.rules.list") && captured == null && !checking && !validating) {
            io.elasticore.base.util.GuideDeployer.deployTo(
                    basePath + "/src/main/resources/blueprint", basePath);
        }
        if (modulePaths != null && !modulePaths.trim().isEmpty()) {
            System.out.println("[elcore3] modules   : " + modulePaths);
        } else {
            System.out.println("[elcore3] blueprint : "
                    + basePath + "/src/main/resources/blueprint");
        }

        io.elasticore.base.model.pub.rules.CodeStyle declared =
                io.elasticore.base.model.pub.rules.CodeStyle.fromSystemProperties();
        System.out.println("[elcore3] style     : "
                + (declared.isAsWritten() ? "as written" : declared.describe()));

        BlueprintLoader loader = (modulePaths != null && !modulePaths.trim().isEmpty())
                ? BlueprintLoader.loadModules(modulePaths)
                : BlueprintLoader.load(basePath + "/src/main/resources/blueprint");
        if (loader.isEmpty()) {
            System.out.println("[elcore3] no blueprint domain found - run ./gradlew elcore to create one,"
                    + " or write src/main/resources/blueprint/<domain>/env.yml and model/ by hand");
            return 1;
        }

        // The checks the other entry point has always run, and this one
        // silently did not. A bundle was a downgrade nobody had announced: a
        // duplicate entity across domains, or a reference to a type that
        // exists nowhere, sailed through here and surfaced as a compile error
        // in generated code - or worse, compiled. Same inputs, same warnings,
        // whichever door the project came in through.
        io.elasticore.base.extract.ModelExtractor.validateGlobalTypeReferences(
                new ArrayList<io.elasticore.base.ECoreModelContext>(loader.contexts().values()));
        RulesConfig.settleSpringBoot(loader.contexts().values());

        // The generation, where the build chose none. A domain that names a
        // v3 bundle in its env.yml gets v3, one that names the 2.x bundle
        // (jpa-springboot) keeps 2.x's code - the rule names say what they
        // need. Otherwise the 3.0 code, the default since 3.0.261028-rc3; but not
        // over a project that holds what 2.x generated: an upgrade that
        // rewrote its sources, and changed how its search and its refusals
        // behave, without the project asking, is stopped and the choice put
        // to it instead.
        // A domain's mode (env.yml config.mode, "jpa" when unsaid) names what the
        // 2.x generator writes for it: jpa code, mongo code, uml and dsl
        // documents. The rule engine writes JPA code only, and read no mode at
        // all: a MongoDB domain got JPA entities and repositories without a
        // word - since 3.0.261028-rc3 the default for a build that says nothing.
        // A domain whose modes leave out jpa is refused; documents beside it
        // are said to be the 2.x generator's.
        // The persistence is one word of that mode (RulesConfig.persistenceOfMode):
        // jpa, or mybatis, which the rule engine writes in Java, in every architecture.
        String mybatisDomain = null;
        String mongoDomain = null;
        for (ECoreModel model : loader.allModels()) {
            String mode = String.valueOf(model.getConfig("mode", "jpa"));
            java.util.List<String> modes = new ArrayList<String>();
            for (String m : mode.split(",")) {
                if (!m.trim().isEmpty()) modes.add(m.trim().toLowerCase());
            }
            RulesConfig.Persistence persistence = RulesConfig.persistenceOfMode(mode);
            if (persistence == null || !persistence.generated()) {
                io.elasticore.base.util.ConsoleLog.printWarn(
                        "[elcore3] domain '" + model.getInternalDomainName()
                                + "' is mode: " + String.join(",", modes)
                                + ". The rule engine writes JPA, MyBatis and MongoDB"
                                + " code; this mode comes from the 2.x generator -"
                                + " elasticore { output = 'v2' }, whose build runs it, or ./gradlew elcore. No source was written.");
                return 1;
            }
            if (persistence == RulesConfig.Persistence.MONGO) {
                String refusal = v2Asked
                        ? "the code 2.x generates (-Pv2 / output = 'v2') for mode: mongo is the 2.x generator's"
                                + " (./gradlew elcore)"
                        : RulesConfig.mongoRefusal(
                                declaredArchitecture,
                                typescript
                                        ? RulesConfig.Language.TYPESCRIPT
                                        : kotlin ? RulesConfig.Language.KOTLIN : RulesConfig.Language.JAVA);
                if (refusal == null) {
                    // The server's language: a client run of a Kotlin project (elcore3ts) reads the
                    // server's bundle names as the Kotlin server run does.
                    RulesConfig.Language language = kotlin ? RulesConfig.Language.KOTLIN : RulesConfig.Language.JAVA;
                    String own = language == RulesConfig.Language.KOTLIN
                            ? RulesConfig.MONGO_BUNDLE_KT
                            : RulesConfig.MONGO_BUNDLE;
                    java.util.List<String> named = RulesConfig.domainList(model, "publisher.rules");
                    if (language == RulesConfig.Language.KOTLIN) {
                        java.util.List<String> kt = RulesConfig.domainList(model, "publisher.rules.kt");
                        if (kt != null) named = kt;
                    }
                    // The sets the names stand for, a MongoDB bundle's included: the domain rules
                    // over MongoDB need what stands in for JPA's callbacks (mongo-ddd).
                    java.util.Set<String> sets = new java.util.HashSet<String>();
                    RuleCatalog catalog = RuleCatalog.standard();
                    for (String rule : named == null ? java.util.Collections.<String>emptyList() : named) {
                        String mongo = RulesConfig.mongoBundleOf(rule, language);
                        sets.addAll(catalog.setNamesOf(mongo != null ? mongo : rule.trim()));
                    }
                    for (String rule : named == null ? java.util.Collections.<String>emptyList() : named) {
                        if (RulesConfig.mongoBundleOf(rule, language) != null) continue;
                        if ((rule.startsWith("ddd-") || rule.startsWith("hex-"))
                                && !rule.contains("springboot")
                                && sets.contains("mongo-ddd")) {
                            continue;
                        }
                        if ((rule.startsWith("ddd-") || rule.startsWith("hex-")) && !rule.contains("springboot")) {
                            refusal = "its publisher.rules names " + rule + " without mongo-ddd, which turns the"
                                    + " JPA callbacks into the Lifecycle the MongoDB adapter calls"
                                    + " - add mongo-ddd, or name the architecture's bundle";
                            break;
                        }
                        if (rule.endsWith("-kt")
                                || rule.startsWith("jpa-springboot")
                                || rule.startsWith("mongo-springboot")
                                || rule.contains("mybatis")
                                || rule.startsWith("ddd-")
                                || rule.startsWith("hex")) {
                            refusal = "its publisher.rules names " + rule + ", which is not written for MongoDB"
                                    + (language == RulesConfig.Language.KOTLIN ? " in Kotlin" : "")
                                    + " - name " + own + ", or leave publisher.rules out";
                            break;
                        }
                    }
                }
                if (refusal != null) {
                    io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] domain '" + model.getInternalDomainName()
                            + "' is mode: mongo, but " + refusal + ". No source was written.");
                    return 1;
                }
                if (mongoDomain == null) mongoDomain = model.getInternalDomainName();
            }
            if (persistence == RulesConfig.Persistence.MYBATIS) {
                String refusal = v2Asked
                        ? "the code 2.x generates (-Pv2 / output = 'v2') is JPA code"
                        : RulesConfig.mybatisRefusal(declaredArchitecture,
                                typescript ? RulesConfig.Language.TYPESCRIPT
                                        : kotlin ? RulesConfig.Language.KOTLIN : RulesConfig.Language.JAVA);
                // What the domain's own env.yml names counts as much as the build's word.
                if (refusal == null) {
                    // The server's language: a Kotlin build reads publisher.rules.kt where the domain has it.
                    RulesConfig.Language language = kotlin ? RulesConfig.Language.KOTLIN : RulesConfig.Language.JAVA;
                    java.util.List<String> named = RulesConfig.domainList(model, "publisher.rules");
                    if (language == RulesConfig.Language.KOTLIN) {
                        java.util.List<String> kt = RulesConfig.domainList(model, "publisher.rules.kt");
                        if (kt != null) named = kt;
                    }
                    if (named != null) {
                        // The sets the names stand for, a MyBatis bundle's included.
                        java.util.Set<String> sets = new java.util.HashSet<String>();
                        RuleCatalog catalog = RuleCatalog.standard();
                        for (String rule : named) {
                            String mybatis = RulesConfig.mybatisBundleOf(rule, language);
                            sets.addAll(catalog.setNamesOf(mybatis != null ? mybatis : rule.trim()));
                        }
                        for (String rule : named) {
                            // The architecture bundles are read as their MyBatis ones
                            // (RulesConfig.mybatisBundleOf); the rest are JPA's own.
                            if (RulesConfig.mybatisBundleOf(rule, language) != null) continue;
                            if (rule.contains("mybatis") && rule.trim().endsWith("-kt")) {
                                String java =
                                        rule.trim().substring(0, rule.trim().length() - "-kt".length());
                                refusal = "its publisher.rules names " + rule + ", which is Kotlin code - name " + java
                                        + ", or leave publisher.rules out";
                                break;
                            }
                            // A Kotlin build naming a Java architecture bundle: its Kotlin name is the one read.
                            String javaBundle = RulesConfig.mybatisBundleOf(rule);
                            if (language == RulesConfig.Language.KOTLIN
                                    && (javaBundle != null || rule.contains("mybatis-springboot"))) {
                                String kt = RulesConfig.kotlinCounterpartOf(javaBundle != null ? javaBundle : rule);
                                refusal = "its publisher.rules names " + rule + ", which is Java code - name "
                                        + (kt != null ? kt : RulesConfig.MYBATIS_BUNDLE_KT)
                                        + ", or leave publisher.rules out";
                                break;
                            }
                            if (rule.endsWith("-kt") || rule.startsWith("jpa-springboot")) {
                                refusal = "its publisher.rules names " + rule + ", which is JPA code"
                                        + (language == RulesConfig.Language.KOTLIN
                                                ? " - name " + RulesConfig.MYBATIS_BUNDLE_KT
                                                        + ", or leave publisher.rules out"
                                                : "");
                                break;
                            }
                            // The domain rules over MyBatis need what stands in for JPA's callbacks.
                            if ((rule.startsWith("ddd-") || rule.startsWith("hex-")) && !sets.contains("mybatis-ddd")) {
                                refusal = "its publisher.rules names " + rule + " without mybatis-ddd, which turns the"
                                        + " JPA callbacks into the Lifecycle the MyBatis adapter calls"
                                        + " - add mybatis-ddd, or name the architecture's bundle";
                                break;
                            }
                        }
                    }
                }
                if (refusal != null) {
                    io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] domain '" + model.getInternalDomainName()
                            + "' is mode: mybatis, but " + refusal + ". No source was written.");
                    return 1;
                }
                if (mybatisDomain == null) mybatisDomain = model.getInternalDomainName();
            }
            // A Kotlin build reads the Kotlin key, or the server's one; a Java
            // set named there writes Java into the .kt files - Lombok and all -
            // which only the Kotlin compiler would find. The other way round a
            // Kotlin shell says so itself (SourceCode.requireSyntax).
            if (kotlin && !typescript) {
                String refusal = javaRulesInKotlin(model);
                if (refusal != null) {
                    io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + refusal + " No source was written.");
                    return 1;
                }
            }
            String unread = RulesConfig.unreadRulesKeys(model);
            if (unread != null) io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", unread);
            for (String m : modes) {
                if (RulesConfig.persistenceNamed(m) == persistence) continue;
                io.elasticore.base.util.ConsoleLog.storeLog(
                        "DSL_WARN",
                        "[" + model.getInternalDomainName()
                                + "] mode " + m + " is not written by elcore3 - only the "
                                + (persistence == RulesConfig.Persistence.MYBATIS
                                        ? "MyBatis"
                                        : persistence == RulesConfig.Persistence.MONGO ? "MongoDB" : "JPA")
                                + " code is. "
                                + (RulesConfig.persistenceNamed(m) != null
                                                && RulesConfig.persistenceNamed(m)
                                                        .generated()
                                        ? "A domain is generated for one persistence."
                                        : "The 2.x generator (./gradlew elcore) writes the " + m + " output."));
            }
        }

        // A JPA entity cannot hold a MyBatis one: Hibernate maps a relation only
        // to an @Entity, and the JPA mapper attaches the target as a reference.
        // The other way round - MyBatis holding a JPA entity - reads its key.
        String crossing = jpaReachingMyBatis(loader.allModels());
        String mongoCrossing = crossingMongo(loader.allModels());
        if (mongoCrossing != null) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + mongoCrossing + ". A relation reaches"
                    + " only entities kept in the same store - hold the key as a value (customerId: long), or keep"
                    + " both domains on one persistence. No source was written.");
            return 1;
        }
        if (crossing != null) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + crossing + ". A JPA entity can point only at"
                    + " JPA entities - hold the key as a value (customerId: long), or keep both domains on one"
                    + " persistence. No source was written.");
            return 1;
        }

        String why = v2Asked ? "-Pv2 / output = 'v2'" : v3Asked ? "-Pv3 / output = 'v3'"
                : v3 ? "architecture " + declaredArchitecture : null;
        // 2.x's code is the 2.x bundle on the 2.x templates. A rule that
        // exists only in v3 - named by a domain, or the project's own rule
        // sets - would be rendered on templates it was not written for, or,
        // through the 2.x generator the build then runs, not at all.
        if (v2Asked) {
            String asking = domainAskingForV3(loader.allModels());
            java.util.List<String> added = addedCodeRules();
            if (asking != null || !added.isEmpty()) {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] -Pv2 / output = 'v2' asks for the code 2.x"
                        + " generates, but "
                        + (asking != null ? asking : "the build adds rule sets of its own " + added)
                        + ", which only the 3.0 code carries - remove one or the other");
                return 1;
            }
        }
        if (!v3 && !v2Asked && !kotlin) {
            String asking = domainAskingForV3(loader.allModels());
            String keeping = asking == null ? domainKeepingTwoX(loader.allModels()) : null;
            java.util.List<String> sourceRoots = new ArrayList<String>(loader.moduleRoots().values());
            if (sourceRoots.isEmpty()) sourceRoots.add(basePath);
            String twoX = asking == null && keeping == null ? twoXGenerated(sourceRoots) : null;
            // A 3.0 pre-release that generated the 2.x-compatible code stamps
            // its files _V3.0 like any other; what its run left in
            // build/elasticore/server.mode is what says so.
            String lastRun = null;
            for (String root : sourceRoots) {
                if ("compatible".equals(readText(serverMode(root)))) lastRun = root;
            }
            boolean listing = Boolean.getBoolean("elasticore.rules.list");
            if (asking != null) {
                v3 = true;
                why = asking;
            } else if (keeping != null) {
                why = keeping;
            } else if ((twoX != null || lastRun != null) && !typescript && !listing) {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] This project holds the code 2.x generates ("
                        + (twoX != null ? twoX : "the last run of elcore3 wrote it: build/elasticore/server.mode")
                        + "). Since 3.0.261028-rc3 the generator writes the 3.0 code unless told otherwise,"
                        + " which would rewrite these sources and change how search, refusals and access behave."
                        + " Choose in build.gradle: elasticore { output = 'v2' } keeps the 2.x code;"
                        + " elasticore { output = 'v3' } moves to the 3.0 code - see elasticore-migration-guide.md."
                        + " No source was written.");
                return 1;
            } else if ((twoX != null || lastRun != null) && typescript) {
                // A client of that server: the server is 2.x's until the project moves.
                why = twoX != null ? "the server holds code 2.x generated" : "the server's last run";
            } else {
                v3 = true;
                why = "the default";
            }
        }
        // MyBatis code is 3.0 code, and a run writes one generation: a domain
        // that keeps 2.x's code (jpa-springboot) beside one that is MyBatis
        // would be rewritten if this run took the 3.0 side for it.
        if (mybatisDomain != null && !v3 && !kotlin && !typescript) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] domain '" + mybatisDomain + "' is mode: mybatis,"
                    + " which is 3.0 code, but " + (why != null ? why : "the project keeps the code 2.x generates")
                    + " - set elasticore { output = 'v3' } to move the project, or keep the MyBatis domain in a"
                    + " project of its own. No source was written.");
            return 1;
        }
        if (mongoDomain != null && !v3 && !kotlin && !typescript) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] domain '" + mongoDomain + "' is mode: mongo,"
                    + " which elcore3 writes as 3.0 code, but "
                    + (why != null ? why : "the project keeps the code 2.x" + " generates")
                    + " - set elasticore { output = 'v3' } to move the project, or run the 2.x"
                    + " generator (./gradlew elcore) for it. No source was written.");
            return 1;
        }
        if (!kotlin) {
            System.out.println("[elcore3] mode      : " + (typescript ? "typescript, for a server in " : "")
                    + (v3 ? "v3" : "2.x-compatible") + (why != null ? " - " + why : ""));
        }

        // The project's own rule sets, checked once before anything is
        // generated: a misspelt class otherwise failed every file in turn.
        for (String name : RulesConfig.addedRules()) {
            try {
                RuleCatalog.standard().rulesOf(name);
            } catch (IllegalArgumentException e) {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + e.getMessage());
                return 1;
            } catch (LinkageError e) {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] Rule set '" + name + "' cannot be loaded: " + e
                        + (e instanceof UnsupportedClassVersionError
                                ? " - it is compiled for a newer Java than the generator runs on."
                                : " - a class it uses is not on the generator's classpath; add it to the rules module's dependencies."));
                return 1;
            }
        }

        RulesGenRunner runner = new RulesGenRunner(basePath, v3, force, kotlin, typescript);
        runner.moduleRoots = loader.moduleRoots();
        // The runtime's packages, rewritten in the 3.0 code only: the code 2.x
        // generates stays byte for byte what 2.x wrote. The TypeScript client
        // names no Java package.
        if (runtimePackages != null && !typescript) {
            if (v3 || kotlin) {
                String refused = refusedByNamespaces(runtimePackages, loader.allModels());
                if (refused != null) {
                    io.elasticore.base.util.ConsoleLog.printWarn(refused + " No source was written.");
                    return 1;
                }
                runner.runtimePackages = runtimePackages;
                System.out.println("[elcore3] runtime   : " + runtimePackages.describe());
            } else {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] runtimePackages is ignored: it rewrites the"
                        + " 3.0 code, and this build writes the code 2.x generates, which keeps io.elasticore");
            }
        }
        if (domainFilter != null) {
            // A package a generated domain uses too is not only theirs: its
            // classes this run did not map are stale, not someone else's.
            java.util.Set<String> others = new java.util.HashSet<String>();
            java.util.Set<String> generated = new java.util.HashSet<String>();
            for (String key : loader.contexts().keySet()) {
                boolean left = !domainFilter.contains(loader.domainDirNameOf(key));
                for (ECoreModel m : loader.modelsOf(key)) {
                    for (String ns : new String[]{"entity", "enumeration"}) {
                        String pkg = m.getNamespace(ns);
                        if (pkg != null && !pkg.isEmpty()) (left ? others : generated).add(pkg);
                    }
                }
            }
            others.removeAll(generated);
            runner.otherDomainPackages = others;
        }
        // What was generated last, to merge the developer's edits against. One
        // that cannot be read stops the run - without it an edited file can
        // only be overwritten or left behind.
        if (merges(v3, kotlin)) {
            try {
                runner.cache = GeneratedCache.load(new File(basePath));
                // A run that writes nothing saves nothing - also one refused before its preview began.
                runner.readOnly = checking || validating || Boolean.getBoolean("elasticore.rules.list");
                merging = runner;
                // Both names there - a branch merged the old one back: the new one is read, the old one is the
                // developer's to delete (a committed file), not this run's.
                if (runner.cache.oldLeftBeside() != null) {
                    io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + GeneratedCache.OLD_PATH
                            + " is no longer read - " + GeneratedCache.PATH + " is the base of the merge;"
                            + " delete " + GeneratedCache.OLD_PATH + " and commit the delete");
                }
                // The mapping the cached texts were renamed with, against this run's.
                if (!typescript && (v3 || kotlin)) runner.readCachedMappings(loader.allModels());
                // A 2.x project's first merging run: the code 2.x generated is
                // the base of every file the developer edited since.
                java.util.List<String> sourceRoots = new ArrayList<String>(loader.moduleRoots().values());
                if (sourceRoots.isEmpty()) sourceRoots.add(basePath);
                if (!runner.cache.existed() && !kotlin && !typescript && twoXGenerated(sourceRoots) != null) {
                    // Only this run reads them: the cache it leaves says the
                    // project has moved, and the next run would find the other
                    // domains' edited files with no base to merge against.
                    if (domainFilter != null) {
                        io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] The first 3.0 build of a project 2.x"
                                + " generated reads the 2.x code of every domain as the bases of the files edited"
                                + " since - run it without -Pdomain once. No source was written.");
                        merging = null;
                        return 1;
                    }
                    runner.upgradeBases = twoXBases();
                    System.out.println("[elcore3] upgrade   : the code 2.x generates, " + runner.upgradeBases.size()
                            + " file(s), read as the bases of the files edited since");
                    // That run loaded the model into the shared context of its
                    // own, never shaped for 3.0: this one generates from a load
                    // of its own again, as a run without the upgrade would.
                    loader = (modulePaths != null && !modulePaths.trim().isEmpty())
                            ? BlueprintLoader.loadModules(modulePaths)
                            : BlueprintLoader.load(basePath + "/src/main/resources/blueprint");
                    RulesConfig.settleSpringBoot(loader.contexts().values());
                    runner.moduleRoots = loader.moduleRoots();
                }
            } catch (IOException e) {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + GeneratedCache.pathIn(new File(basePath))
                        + " cannot be read (" + e.getMessage() + ") - take it from git again;"
                        + " deleting it keeps every generated file that differs from what is generated now");
                return 1;
            }
        }
        List<ECoreModel> allModels = loader.allModels();
        runner.countSignIns(loader);

        // The bounded contexts the domains declare (config.context), checked
        // before anything is written: a type taken across a boundary nobody
        // opened is the model's problem, said once for the whole project.
        ContextMap contextMap = ContextMap.of(loader);
        for (String w : contextMap.warnings()) io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", w);
        for (String p : contextMap.problems()) io.elasticore.base.model.pub.rules.ModelCheck.fail("[elcore3] context: " + p);
        // The domains that turn GraphQL on share one schema and one endpoint.
        for (String p : io.elasticore.base.model.pub.rules.graphql.GraphQlSettings.problems(allModels)) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail(p);
        }
        // After the context map, which reads the model as the DSL wrote it.
        runner.shapeReferences(allModels);
        io.elasticore.base.extract.ModelExtractor.validateListedNames(
                new ArrayList<io.elasticore.base.ECoreModelContext>(
                        loader.contexts().values()),
                runner::dtoCarriesValueObjects);

        // The DDL alone (elcoreDdl): for a project whose code another task
        // wrote - the 2.x generator - the tables are read off that code. The
        // diagrams (elcoreErd) take the same path, and write no DDL.
        boolean erd = Boolean.getBoolean(io.elasticore.base.model.pub.rules.schema.DdlConfig.ERD);
        if (Boolean.getBoolean("elasticore.ddl.only") || erd) {
            for (Map.Entry<String, ECoreModelContext> en : loader.contexts().entrySet()) {
                String domainDirName = loader.domainDirNameOf(en.getKey());
                if (domainFilter != null && !domainFilter.contains(domainDirName)) continue;
                runner.domainRoot = loader.moduleRootOf(en.getKey());
                for (ECoreModel m : loader.modelsOf(en.getKey())) {
                    runner.currentModel = m;
                    // A MyBatis domain's tables come from its model: the diagram builds it as elcore3 does.
                    if (erd && RulesConfig.mybatis(m.getConfig("mode"))) {
                        runner.recordDdl(domainDirName, m, runner.tableSpecs(domainDirName, m, allModels));
                        continue;
                    }
                    // A MyBatis domain's tables come from its generated model, which elcore3 builds and writes itself.
                    if (RulesConfig.mybatis(m.getConfig("mode")) && runner.ddlOf(m).enabled()) {
                        io.elasticore.base.model.pub.rules.ModelCheck.fail("[elcore3] ddl: domain " + domainDirName
                                + " is mode: mybatis - its DDL is written by elcore3, not elcoreDdl");
                        continue;
                    }
                    runner.recordDdl(domainDirName, m, new ArrayList<EntitySpec>());
                }
            }
            if (io.elasticore.base.model.pub.rules.ModelCheck.failures().isEmpty()) runner.writeDdl();
            runner.saveCache();
            io.elasticore.base.util.ConsoleLog.printStoredWarnLog("DSL_WARN", "  ");
            for (String f : io.elasticore.base.model.pub.rules.ModelCheck.failures()) {
                io.elasticore.base.util.ConsoleLog.printWarn(f);
            }
            // A schema left with conflict marks, or one that could not be written, is the build's answer too.
            for (String n : runner.notes) System.out.println("  " + n);
            return io.elasticore.base.model.pub.rules.ModelCheck.failures().isEmpty() && runner.succeeded() ? 0 : 1;
        }

        java.io.PrintStream shown = System.out;
        if (checking || validating) {
            String what = checking ? "the migration check" : "the validation";
            if (domainFilter != null) {
                io.elasticore.base.util.ConsoleLog.printWarn(
                        "[elcore3] " + what + " reads the whole project" + " - run it without -Pdomain");
                return 1;
            }
            if (Boolean.getBoolean("elasticore.rules.list")) {
                io.elasticore.base.util.ConsoleLog.printWarn(
                        "[elcore3] " + what + " runs the build itself - run it without -PlistRules");
                return 1;
            }
            preview = new MigrationPreview();
            System.setOut(preview.tee(shown));
        }
        for (Map.Entry<String, ECoreModelContext> en : loader.contexts().entrySet()) {
            String domainDirName = loader.domainDirNameOf(en.getKey());
            if (domainFilter != null && !domainFilter.contains(domainDirName)) continue;
            runner.domainRoot = loader.moduleRootOf(en.getKey());
            runner.domainDir = loader.domainDirOf(en.getKey());
            // A domain that still sets the removed supportAI is told so by the
            // run that writes its Java or Kotlin services, not by the
            // TypeScript one or a listing beside it.
            if (!typescript && captured == null && !Boolean.getBoolean("elasticore.rules.list")) {
                for (ECoreModel m : loader.modelsOf(en.getKey())) {
                    if (io.elasticore.base.model.pub.jpa.ServiceSrcPublisher.warnIfSupportAI(
                            m.getInternalDomainName(), m.getConfig("supportAI", "false"))) break;
                }
            }
            runner.generate(domainDirName, loader.modelsOf(en.getKey()), allModels);
        }
        // twoXBases wanted the files' texts only: nothing after this writes for it.
        if (captured != null) return runner.succeeded() ? 0 : 1;
        if (checking) return finishMigrationCheck(runner, basePath, shown);
        if (validating) return finishValidate(runner, basePath, shown);
        // A listing wrote nothing, so it must not tidy up either: removeStale
        // would read every generated file as no longer produced.
        // A listing also ends non-zero when the model check refused the model: the same model fails the build.
        if (Boolean.getBoolean("elasticore.rules.list")) return refusedByModelCheck() ? 1 : 0;
        runner.writeOrmXml();
        // Nor when the model check failed: a model file that was not read leaves
        // everything it declares unproduced, and those files are not stale - the
        // run stops so the YAML is fixed, and the next one writes them again.
        boolean modelChecked = io.elasticore.base.model.pub.rules.ModelCheck.failures().isEmpty();
        // The DDL reads every domain's tables, and a migration is written once:
        // only from a whole run that succeeded.
        if (domainFilter == null && runner.succeeded() && modelChecked) {
            runner.writeDdl();
            modelChecked = io.elasticore.base.model.pub.rules.ModelCheck.failures().isEmpty();
        }
        if (domainFilter == null && runner.succeeded() && modelChecked) {
            runner.removeStale();
            runner.removeStaleMerged();
            runner.removeUnused();
        }
        if (domainFilter == null) {
            runner.checkAdviceOrder();
            runner.checkStringLobs();
        }
        // Whatever else happened: the files this run wrote are on disk, and
        // the next run merges against what it wrote into them.
        runner.saveCache();
        // The setting removed: the list of the classes it had the project provide goes with it, once a run
        // of every domain has renamed the files back. Each cached text records its own mapping (GeneratedCache).
        if (domainFilter == null && runner.runtimePackages == null && !runner.previousMappings.isEmpty()) {
            File list = new File(basePath, RuntimePackages.REPORT);
            if (list.isFile() && !list.delete()) runner.notes.add(RuntimePackages.REPORT + ": cannot be removed");
        }
        if (domainFilter == null && runner.succeeded() && !modelChecked) {
            System.out.println("[elcore3] generated files the DSL no longer produces are kept until the model check passes");
        }
        runner.printSummary();
        runner.reportRuntimePackages(basePath, domainFilter == null);
        java.util.List<String> roots = new ArrayList<String>();
        if (modulePaths != null && !modulePaths.trim().isEmpty()) {
            for (String m : modulePaths.split(",")) if (!m.trim().isEmpty()) roots.add(m.trim());
        } else {
            roots.add(basePath);
        }
        // The client of every domain, made from the model as it is: the
        // server run that follows has nothing to say about it.
        if (typescript && domainFilter == null && runner.succeeded() && modelChecked) {
            for (String root : roots) writeStamp(root);
        }
        // And the server's mode, for a client generated by a run that was not
        // told it: -Pv3 given to elcore3 alone.
        if (!typescript && runner.succeeded()) {
            for (String root : roots) writeText(serverMode(root), v3 || kotlin ? "clean" : "compatible");
            // GraphQL: the endpoint path the domains named (the schema is the build's
            // elcoreGraphQl step, after compiling).
            for (String root : roots) {
                try {
                    io.elasticore.base.model.pub.rules.graphql.GraphQlSettings.writeProperties(
                            new File(root), allModels);
                } catch (IOException e) {
                    io.elasticore.base.util.ConsoleLog.printWarn(
                            "[elcore3] graphql settings not written in " + root + ": " + e.getMessage());
                    return 1;
                }
            }
        }
        if (!typescript && !Boolean.getBoolean("elasticore.rules.list")
                && !Boolean.getBoolean("elasticore.rules.tsWithBuild")) {
            String stale = staleClient(roots, runner.cachedFiles());
            if (stale != null) io.elasticore.base.util.ConsoleLog.printWarn(stale);
        }

        // What the DSL validation found, said where the person who can fix it
        // is looking. The extractor prints these; a rule-engine project used
        // to get them stored and never shown.
        io.elasticore.base.util.ConsoleLog.printRemainingAsOrphans("DSL_WARN",
                "[elcore3] DSL validation warnings:", "  ", true);
        RemovedDsl.print();

        // The schema every domain contributes to, written beside the model it
        // describes. Every domain is loaded regardless of the filter, so the
        // file reflects the whole project and is safe to regenerate - the same
        // guarantee the extractor gives it.
        writeSchema(loader, basePath, modulePaths);

        // The context map beside it, where a domain declared itself a context.
        if (contextMap.declared()) writeContextMap(contextMap, schemaRootOf(basePath, modulePaths));

        // The Ossie semantic model, where a project asked for it. Beside the
        // schema because it is the same kind of thing: a side-car describing
        // the whole model, regenerated with it, never edited.
        if (io.elasticore.base.model.pub.ossie.OssieSemanticModelExporter.requested(allModels, kotlin)) {
            io.elasticore.base.model.pub.ossie.OssieSemanticModelExporter.export(
                    new ArrayList<io.elasticore.base.ECoreModelContext>(loader.contexts().values()),
                    schemaRootOf(basePath, modulePaths));
        }

        // A generation error used to be a line in the log the build walked
        // past. It is the build's answer now: the sources a compile is about
        // to run on are not the ones the model describes.
        if (!runner.succeeded()) {
            return 1;
        }
        // A project's model check that refused the model: every file was
        // still generated, so all of its findings were said in this one run.
        return refusedByModelCheck() ? 1 : 0;
    }

    /** Says the model check's failures, if any, and whether there were. */
    private static boolean refusedByModelCheck() {
        return refusedByModelCheck("build again");
    }

    /** The same, ending with what to run once they are fixed. */
    private static boolean refusedByModelCheck(String then) {
        java.util.List<String> refused = io.elasticore.base.model.pub.rules.ModelCheck.failures();
        if (refused.isEmpty()) return false;
        io.elasticore.base.util.ConsoleLog.printWarn(
                "[elcore3] the model check failed (" + refused.size() + ") - fix these and " + then + ":");
        for (String r : refused) io.elasticore.base.util.ConsoleLog.printWarn("  " + r);
        return true;
    }

    /**
     * What to say when a project holds a generated TypeScript client made
     * from an older model: src/main/ts is written only by elcore3ts, which a
     * build never ran, so after a model change the client silently lacked
     * the new fields and entities. A client elcore3ts made from the model as
     * it is now (clientStamp) is not stale, whichever task the build runs
     * it from. Null when there is none. Said once.
     */
    static String staleClient(java.util.List<String> roots) {
        return staleClient(roots, java.util.Collections.<String>emptySet());
    }

    /** cached: the files .elasticore/generated-base.zip holds, by absolute path - a merged client has no stamp. */
    static String staleClient(java.util.List<String> roots, java.util.Set<String> cached) {
        for (String root : roots) {
            if (!holdsGeneratedClient(root, cached)) continue;
            if (modelDigest(root).equals(readStamp(root))) continue;
            return "[elcore3] " + new File(root, "src/main/ts").getPath() + " holds a generated TypeScript client"
                    + " made from an older model - run the elcore3ts task after a model change, or set"
                    + " typescriptClient = true in the elasticore { } block so the build runs it.";
        }
        return null;
    }

    private static boolean holdsGeneratedClient(String root, java.util.Set<String> cached) {
        File[] files = new File(root, "src/main/ts").listFiles();
        if (files == null) return false;
        for (File f : files) {
            if (!f.isFile() || !f.getName().endsWith(".ts")) continue;
            if (cached.contains(absolute(f))) return true;
            try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(
                    new java.io.FileInputStream(f), StandardCharsets.UTF_8))) {
                String first = r.readLine();
                if (first != null && first.startsWith("//ecd:")) return true;
            } catch (IOException e) {
                // unreadable: not the generator's
            }
        }
        return false;
    }

    /**
     * Where elcore3ts records the model it made the client from: in the
     * build directory, so nothing the project commits changes, and a clean
     * build forgets it - the next server run then asks for the client once.
     */
    static File clientStamp(String root) {
        return new File(root, "build/elasticore/ts-client.model");
    }

    /** Records that the client under root was made from the model as it is now. */
    static void writeStamp(String root) {
        writeText(clientStamp(root), modelDigest(root));
    }

    private static String readStamp(String root) {
        return readText(clientStamp(root));
    }

    /** Where a server run records whether it rendered the clean or the 2.x-compatible skeletons. */
    static File serverMode(String root) {
        return new File(root, "build/elasticore/server.mode");
    }

    private static void writeText(File file, String text) {
        try {
            if (file.getParentFile() != null) file.getParentFile().mkdirs();
            java.nio.file.Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            // A record for the next run only; without it that run decides as it did before.
        }
    }

    private static String readText(File file) {
        if (file == null || !file.isFile()) return null;
        try {
            return new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * A digest of the model the client is made from: every .yml of every
     * domain folder under the blueprint, and blueprint/env.yml, by path and
     * content (line endings aside). The other files at the blueprint root -
     * schema.yml and the guides - are written by the generator and are left out.
     */
    static String modelDigest(String root) {
        File blueprint = new File(root, "src/main/resources/blueprint");
        java.util.List<String> paths = new ArrayList<String>();
        File[] domains = blueprint.listFiles();
        if (domains != null) {
            for (File d : domains) if (d.isDirectory()) collectYaml(d, d.getName(), paths);
        }
        // blueprint/env.yml is the domains' settings too (issue 248): that one
        // file of the root, not the others the generator writes there.
        if (io.elasticore.base.model.loader.RootEnv.fileIn(blueprint) != null) {
            paths.add(io.elasticore.base.model.loader.RootEnv.FILE_NAME);
        }
        java.util.Collections.sort(paths);
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            // What the build declares beside the model, and the generator itself:
            // a changed architecture, language, added rule set or ElastiCORE
            // version changes the client as a model change does.
            for (String key : new String[]{"elasticore.architecture", "elasticore.language",
                    "elasticore.publisher.rules.add"}) {
                md.update((key + "=" + System.getProperty(key, "")).getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
            }
            md.update(io.elasticore.base.Version.getVersion().getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            for (String p : paths) {
                md.update(p.getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
                String text = new String(java.nio.file.Files.readAllBytes(new File(blueprint, p).toPath()),
                        StandardCharsets.UTF_8).replace("\r\n", "\n");
                md.update(text.getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : md.digest()) hex.append(String.format("%02x", b & 0xff));
            return hex.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static void collectYaml(File dir, String relative, java.util.List<String> out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            String path = relative + "/" + f.getName();
            if (f.isDirectory()) collectYaml(f, path, out);
            else if (f.getName().endsWith(".yml") || f.getName().endsWith(".yaml")) out.add(path);
        }
    }

    /** context-map.md: the bounded contexts and what crosses between them, drawn in Mermaid. */
    private static void writeContextMap(ContextMap map, String blueprintRoot) {
        File file = new File(blueprintRoot, "context-map.md");
        try {
            String text = map.markdown();
            if (file.isFile()) {
                String existing = new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
                if (equalsIgnoringLineEndings(existing, text)) return;
            }
            if (file.getParentFile() != null) file.getParentFile().mkdirs();
            java.nio.file.Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
            System.out.println("[elcore3] context map: " + file.getPath());
        } catch (IOException e) {
            // A side-car: a stale map is a worse document, not a broken build.
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] context-map.md not written: " + e.getMessage());
        }
    }

    /** Where the project-level side-cars go: the same answer for both of them. */
    private static String schemaRootOf(String basePath, String modulePaths) {
        return (modulePaths != null && !modulePaths.trim().isEmpty())
                ? modulePaths.split(",")[0].trim() + "/src/main/resources/blueprint"
                : basePath + "/src/main/resources/blueprint";
    }

    /**
     * schema.yml, from whichever shape the project has.
     *
     * A failure here degrades the schema, not the build: the sources are
     * already on disk and correct, and a stale schema.yml with a warning
     * beats losing the generation over its side-car.
     */
    private static void writeSchema(BlueprintLoader loader, String basePath, String modulePaths) {
        io.elasticore.base.model.pub.schema.SchemaCodePublisher schema =
                new io.elasticore.base.model.pub.schema.SchemaCodePublisher();

        for (io.elasticore.base.ECoreModelContext ctx : loader.contexts().values()) {
            String[] domainNames = ctx.getInternalDomainNames();
            if (domainNames == null) continue;
            for (String domainName : domainNames) {
                io.elasticore.base.ModelDomain domain = ctx.getDomain(domainName);
                if (domain == null) continue;
                try {
                    schema.publish(ctx, domain);
                } catch (Exception e) {
                    io.elasticore.base.util.ConsoleLog.printWarn(
                            "Failed to collect schema: " + domainName + " - " + e.getMessage());
                }
            }
        }

        try {
            if (modulePaths != null && !modulePaths.trim().isEmpty()) {
                schema.generateSchemaFile(modulePaths.split(",")[0].trim());
            } else {
                schema.generateSchemaFileInBlueprintDir(basePath + "/src/main/resources/blueprint");
            }
        } catch (Exception e) {
            io.elasticore.base.util.ConsoleLog.printWarn(
                    "Failed to generate schema.yml: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------

    /** Each model's application: the root its controllers are written to. */
    private final Map<ECoreModel, String> applicationOf = new java.util.IdentityHashMap<ECoreModel, String>();

    /** Application root -> the entities of it that say @signin. */
    private final Map<String, List<String>> signInsByApplication = new java.util.LinkedHashMap<String, List<String>>();

    /** Application root -> its entities with @login and @password that do not say @signin. */
    private final Map<String, List<String>> otherLoginsByApplication = new java.util.LinkedHashMap<String, List<String>>();

    /** Application root -> its models, and the role enum of its @signin entity (name, then constants) or null. */
    private final Map<String, List<ECoreModel>> modelsByApplication =
            new java.util.LinkedHashMap<String, List<ECoreModel>>();

    private final Map<String, List<String>> rolesByApplication = new java.util.LinkedHashMap<String, List<String>>();

    /**
     * Counts @signin per application, once per run. The session belongs to
     * the running application, so one entity of it may sign in through it.
     * A single-module run is one application - every domain together. A
     * multi-module run (elasticore.modules) can generate several, and an
     * application is the module the controllers are written to: the one a
     * redirected control namespace names, else the one holding the
     * blueprint. Two modules that run as one application look like two here;
     * the guides say to give only one of them @signin.
     */
    private void countSignIns(BlueprintLoader loader) {
        for (Map.Entry<String, ECoreModelContext> en : loader.contexts().entrySet()) {
            String moduleRoot = loader.moduleRootOf(en.getKey());
            for (ECoreModel model : loader.modelsOf(en.getKey())) {
                if (applicationOf.containsKey(model)) continue;
                String application = applicationRoot(model, moduleRoot);
                applicationOf.put(model, application);
                listOf(signInsByApplication, application).addAll(SpecFactory.signInEntities(model));
                listOf(otherLoginsByApplication, application).addAll(SpecFactory.otherLoginEntities(model));
                List<ECoreModel> models = modelsByApplication.get(application);
                if (models == null) {
                    models = new ArrayList<ECoreModel>();
                    modelsByApplication.put(application, models);
                }
                models.add(model);
            }
        }
        // The role names @access may use are the application's: its @signin entity may be in another domain.
        for (Map.Entry<String, List<ECoreModel>> en : modelsByApplication.entrySet()) {
            rolesByApplication.put(en.getKey(), SpecFactory.roleEnumOf(en.getValue()));
        }
        // Each module's sign-in is counted on its own, so two modules that are
        // in fact deployed as one application both sign in - one session with
        // a bare key, Staff 7 read as Customer 7. The generator cannot see the
        // deployment, so it says what it assumed.
        List<String> signingIn = new ArrayList<String>();
        for (List<String> names : signInsByApplication.values()) {
            if (!names.isEmpty()) signingIn.add(String.join(", ", names));
        }
        if (signingIn.size() > 1) {
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce("[elcore3] @signin is counted per module: "
                    + String.join(" and ", signingIn) + " each sign in through their own module - if these modules"
                    + " run as one application, only one of them may say @signin.");
        }
    }

    private String applicationRoot(ECoreModel model, String moduleRoot) {
        String control = model.getNamespace("control");
        Map<String, String> redirect = model.getNamespaceModuleRedirectMap();
        if (control != null && redirect != null) {
            for (Map.Entry<String, String> en : redirect.entrySet()) {
                if (!control.startsWith(en.getKey())) continue;
                String root = moduleRoots.get(en.getValue());
                if (root != null) return root;
            }
        }
        return moduleRoot != null ? moduleRoot : projectRoot;
    }

    private static List<String> listOf(Map<String, List<String>> map, String key) {
        List<String> list = map.get(key);
        if (list == null) {
            list = new ArrayList<String>();
            map.put(key, list);
        }
        return list;
    }

    /**
     * Tells the specs of this model what its application holds: how many
     * entities say @signin, and which others have a @login and a @password -
     * the generated session's bare key would be read as theirs too.
     */
    private void sayApplication(ECoreModel model) {
        String application = applicationOf.get(model);
        if (application == null) {
            SpecFactory.applicationSignIns(-1, null);
            return;
        }
        List<String> signIns = signInsByApplication.get(application);
        List<String> others = otherLoginsByApplication.get(application);
        SpecFactory.applicationSignIns(signIns == null ? 0 : signIns.size(),
                others == null ? java.util.Collections.<String>emptyList() : others);
        SpecFactory.applicationRoles(rolesByApplication.get(application));
    }

    /**
     * Another aggregate by its identity, where the rule set that decides
     * references is selected - each model by its own domain's selection, and
     * every model of the run before any domain is generated. A domain reads
     * other domains' models too: an @extend child inherits its parent's
     * fields, and whether the parent checks its references decides whether
     * the child's check overrides it. Rewritten as each domain came up, that
     * answer depended on which domain was generated first, and a -Pdomain run
     * of the child never rewrote the parent: the Kotlin child did not compile
     * and the Java child dropped the parent's check.
     *
     * A TypeScript run takes these from the server's selection: the client
     * describes what the server sends (see serverRules). It is not gated on
     * v3: a TypeScript run never reads the domain's own publisher.rules for
     * that switch, and the server's rules say it. A second rewrite of a model
     * finds nothing left to do.
     */
    /**
     * referenceColumn names the column of a reference held by its id, which only the ddd and hexagonal
     * rules make: the layered code keeps the relation an object, on JPA's own join column
     * (customer_customer_id) - the column its DDL and the Ossie export name too. Said, not silently ignored.
     */
    private static void warnReferenceColumnUnused(ECoreModel model) {
        String setting = String.valueOf(model.getConfig("referenceColumn")).trim();
        if (!"short".equalsIgnoreCase(setting) && !"field".equalsIgnoreCase(setting)) return;
        // Only a JPA domain has join columns to name.
        if (!java.util.Arrays.asList(
                        String.valueOf(model.getConfig("mode", "jpa")).split("\\s*,\\s*"))
                .contains("jpa")) return;
        io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                "[%s] referenceColumn: %s is read by architecture = 'ddd' and 'hexagonal' only - the selected rules"
                        + " keep each @ManyToOne on JPA's default join column, the field and the key's column"
                        + " (customer_customer_id for customer: Customer), in the entity, the DDL and the Ossie export alike.",
                model.getInternalDomainName(), setting));
    }

    private void shapeReferences(List<ECoreModel> models) {
        if (!(v3 || kotlin || typescript)) {
            refusePasswordRefresh(models);
            return;
        }
        ECoreModel saved = currentModel;
        try {
            for (ECoreModel model : models) {
                if (model == null || model.getEntityModels() == null) continue;
                currentModel = model;
                if (shapes(io.elasticore.base.model.pub.rules.ReferencesById.class)) IdReferences.apply(model);
                else if (!typescript) warnReferenceColumnUnused(model);
                SpecFactory.prepareCounts(model);
                SpecFactory.prepareHtml(model);
                SpecFactory.prepareEncrypt(model);
            }
        } finally {
            currentModel = saved;
        }
    }

    /**
     * The 2.x-compatible output has no generated sign-in, so no session refresh: @signin(refresh=password)
     * there would leave sessions open after a password change while the model says they end. It stops the
     * build rather than being ignored.
     */
    private static void refusePasswordRefresh(List<ECoreModel> models) {
        for (ECoreModel model : models) {
            if (model == null || model.getEntityModels() == null) continue;
            io.elasticore.base.model.ModelComponentItems<io.elasticore.base.model.entity.Entity> all =
                    model.getEntityModels().getItems();
            for (int i = 0; i < all.size(); i++) {
                io.elasticore.base.model.entity.Entity entity = all.get(i);
                io.elasticore.base.model.core.Annotation signin =
                        entity.getMetaInfo().getMetaAnnotation("signin");
                java.util.Properties p = signin == null ? null : signin.getProperties();
                String refresh = p == null ? null : p.getProperty("refresh");
                if (refresh == null || !"password".equals(refresh.trim())) continue;
                io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                        "[%s] %s: @signin(refresh=password) is generated by the 3.0 code; the 2.x-compatible output"
                                + " has no generated sign-in, so sessions would stay open after a password change -"
                                + " generate the 3.0 code (output v3), or leave refresh=password out",
                        model.getInternalDomainName(), entity.getIdentity().getName()));
            }
        }
    }

    /**
     * A value object travels in the DTO only where a rule set makes it immutable
     * - and over MyBatis, whose layered DTO would otherwise leave an embedded
     * value out, so an address could not be sent or read at all.
     */
    private boolean dtoCarriesValueObjects(ECoreModel model) {
        ECoreModel saved = currentModel;
        try {
            currentModel = model;
            return (v3 || kotlin || typescript)
                    && (shapes(io.elasticore.base.model.pub.rules.ImmutableValueObjects.class)
                            || ((v3 || kotlin) && !typescript && persistence() == RulesConfig.Persistence.MYBATIS)
                            || ((v3 || kotlin) && !typescript && persistence() == RulesConfig.Persistence.MONGO));
        } finally {
            currentModel = saved;
        }
    }

    /** How the domain's DTOs hold an embedded value when they hold no value objects (SpecFactory.embeddedAsDto). */
    private SpecFactory.EmbeddedDtos embeddedDtos() {
        if (persistence() != RulesConfig.Persistence.JPA) return SpecFactory.EmbeddedDtos.LEFT_OUT;
        return v3 || kotlin || (typescript && serverIsClean())
                ? SpecFactory.EmbeddedDtos.BOTH_WAYS
                : SpecFactory.EmbeddedDtos.TOWARD_DTO;
    }

    /** The value types some entity of the run embeds without requiring them; worked out once, on first use. */
    private java.util.Set<String> optionalEmbeddables;

    /** Models already emitted, by identity: the shared context re-offers them. */
    private final java.util.Set<ECoreModel> generatedModels =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<ECoreModel, Boolean>());

    /** The model being generated, for the configuration a rule selection reads. */
    private ECoreModel currentModel;

    /** Whether an entity of any of the models lists export in @expose(methods="...") (issue 271). */
    static boolean anyListsExport(List<ECoreModel> models) {
        if (models == null) return false;
        for (ECoreModel m : models) {
            if (m == null || m.getEntityModels() == null) continue;
            ModelComponentItems<Entity> items = m.getEntityModels().getItems();
            for (int i = 0; i < items.size(); i++) {
                Entity entity = items.get(i);
                if (entity.getMetaInfo() == null || entity.getMetaInfo().getMetaAnnotationMap() == null) continue;
                for (java.util.Map.Entry<String, io.elasticore.base.model.core.Annotation> meta :
                        entity.getMetaInfo().getMetaAnnotationMap().entrySet()) {
                    io.elasticore.base.model.core.Annotation expose = meta.getValue();
                    if (!"expose".equalsIgnoreCase(meta.getKey()) || expose == null || expose.getProperties() == null)
                        continue;
                    for (String key : expose.getProperties().stringPropertyNames()) {
                        if ("methods".equalsIgnoreCase(key)
                                && io.elasticore.base.model.pub.rules.base.ControllerBaseRules.listsExport(
                                        expose.getProperties().getProperty(key))) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private void generate(String domainDirName, List<ECoreModel> models, List<ECoreModel> allModels) {
        if (allModels != null) runModels = allModels;
        System.out.println();
        System.out.println("[" + domainDirName + "]");
        // The refusal codes this domain's rules record as they generate - one
        // catalog for the domain, however many models its blueprint holds.
        io.elasticore.base.model.pub.rules.ErrorCatalog.begin();

        for (ECoreModel model : models) {
            if (!generatedModels.add(model)) continue;
            packageModuleMap = model.getNamespaceModuleRedirectMap();
            currentModel = model;
            // One session per application: @signin is counted over every
            // domain whose controllers land in the same one.
            sayApplication(model);
            if (Boolean.getBoolean("elasticore.rules.list")) {
                listRules(domainDirName);
                continue;
            }
            // Every model's references by identity were rewritten before the
            // first domain was generated (shapeReferences).
            boolean shaped = v3 || kotlin || typescript;
            // Per domain, because the selection is.
            SpecFactory.valueObjectsInDto(dtoCarriesValueObjects(currentModel));
            // Where it does not (layered JPA), an embedded value goes as its embeddable's DTO: both ways in the 3.0
            // code, which says where there is none; toward the DTO in the 2.x-compatible output, as 2.x. A client
            // describes its server's DTO (issue 484).
            SpecFactory.embeddedDtos(embeddedDtos(), (v3 || kotlin) && !typescript);
            // A reserved word is said for the databases this domain writes its DDL for (issue 168).
            io.elasticore.base.model.pub.rules.schema.ReservedWords.declared(declaredDatabases(currentModel));
            SpecFactory.valueListsInDto(v3 || kotlin || typescript);
            // A search sorts only by what its response shows (the 3.0 Java and Kotlin search DTOs).
            SpecFactory.sortsShownOnly(v3 || kotlin);
            // And a root starts with a class for its behaviour where the
            // rule set that makes one - the one that names entity classes -
            // is selected.
            boolean splitByDefault = shaped && shapes(io.elasticore.base.model.pub.rules.EntityClassNamer.class);
            SpecFactory.rootsSplitByDefault(splitByDefault);
            // A layered run writes a lifecycle in the CoreService (issue 320); a DDD one in the behaviour class.
            // Only a plain layered bundle: a selection that adds a domain-model rule set (ddd-*, hex-*) to
            // it generates what it did before (the owner's decision on issue 320).
            SpecFactory.lifecyclesInService(shaped
                    && !splitByDefault
                    && shapes(io.elasticore.base.model.pub.rules.base.ServiceStateRules.class)
                    && !composesDomainModel());
            SpecFactory.commandOnlyRoots(shaped
                    && shapes(io.elasticore.base.model.pub.rules.CommandOnlyRoots.class));
            // A client of a 2.x (compatible) server: its controller drops what
            // @restExclude names and nothing more, so the client offers the rest.
            SpecFactory.compatibleServer(typescript && !serverIsClean());
            // A required reference is required through its key in the DTO;
            // 2.x requires the nested object, which only the response fills.
            SpecFactory.referenceRequiredByKey(shaped);
            // Over MyBatis, a member of an aggregate the domain rules bound is
            // written by its root, whatever @service it declares - the rules
            // give it no service, so nothing else would write it.
            // A member is what the model makes one: @aggregate(X), a cascade
            // or a root's @OneToMany - as the domain rules read it.
            // Over MongoDB the same member is a nested document of its root (issue 412): no
            // collection of its own (MongoDocs.ownCollection), whatever @service it declares.
            java.util.Set<String> boundMembers = boundMembers(model);
            io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.aggregateBoundaries(boundMembers);

            List<EntitySpec> specs = new ArrayList<EntitySpec>();
            ModelComponentItems<Entity> entities = model.getEntityModels().getItems();
            while (entities.hasNext()) {
                Entity entity = entities.next();
                EntitySpec spec = SpecFactory.fromEntity(entity, model, domainDirName);
                for (ECoreModel m : allModels) {
                    SpecFactory.registerEnums(spec, m);
                }
                SpecFactory.registerAllEmbeddables(spec, allModels);
                // A value type of another domain embedded here optionally, or one
                // of this domain embedded optionally there: the columns are on
                // the value type's class, whichever domain writes it.
                if (optionalEmbeddables == null) optionalEmbeddables = SpecFactory.optionalEmbeddables(allModels);
                SpecFactory.knownOptionalEmbeddables(spec, optionalEmbeddables);
                SpecFactory.registerParentReferencing(spec, model, allModels);
                SpecFactory.collectEntityImports(spec, entity, model);
                specs.add(spec);
                generateEntityArtifacts(entity, spec, model);
            }
            warnWithoutControl(model);

            generateDtos(domainDirName, model);
            if (!typescript) warnUnenforced(model);
            // env.yml config: maxPageSize bounds the 3.0 code's search DTOs, a domain of no entity's too: a value that
            // is no number is said once - here, as a domain of no entity never gets past generateSupportTypes' early
            // return (a Java run does not call it).
            if ((v3 || kotlin) && !typescript) {
                String problem = SpecFactory.domainMaxPageSizeProblem(domainDirName, model);
                if (problem != null) io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(problem);
            }
            // Said by the server's run; a client's run says it too, unless the build runs it right
            // after the server's (tsWithBuild), which has said it already.
            if (!typescript || !Boolean.getBoolean("elasticore.rules.tsWithBuild")) {
                RemovedDsl.record(RemovedDsl.of(model.getInternalDomainName(), model, specs), deprecationsSaid);
            }
            if (preview != null && !typescript) {
                try {
                    noteInverseOneToOnes(model, specs);
                } catch (RuntimeException | StackOverflowError e) {
                    // The report is a help: what it cannot say never fails the check (issue 406).
                }
            }
            // The rule sets a selection names are the run's own: publisher.rules.ts is the client's.
            if (captured == null) {
                RemovedDsl.record(
                        RemovedDsl.ofRuleSets(model.getInternalDomainName(), contributingRules()), deprecationsSaid);
            }
            // env.yml config: enumInputByName - a value it does not take is said here, where every domain's run
            // passes, a domain of no enumeration too.
            if ((v3 || kotlin) && !typescript) warnEnumInputByName(model);
            if (!typescript) {
                warnStubsOverMoves(specs);
                recordDdl(domainDirName, model, specs);
            }

            if (typescript) {
                generateEnums(model);
                io.elasticore.base.model.pub.rules.DomainSpec tsDomain =
                        SpecFactory.fromDomain(domainDirName, model, specs);
                // apiSupport.ts is one file of the whole run: it carries the export's types
                // when an entity of any domain lists export (issue 271), not only this one's.
                io.elasticore.base.model.pub.rules.lang.typescript.TypeScriptApiRules.exportsInRun(
                        anyListsExport(allModels));
                try {
                    emitDomain(tsDomain, "apiSupport", target("", "apiSupport"), "ts-api");
                } finally {
                    io.elasticore.base.model.pub.rules.lang.typescript.TypeScriptApiRules.exportsInRun(null);
                }
                // A domain-level file a rule set listed for TypeScript declares
                // (DomainArtifactContributor), as its per-entity files are asked
                // for above (issue 266: the TypeScript run never asked).
                emitContributedDomain(tsDomain, model);
                continue;
            }

            // The rest still write Java from their own rules - EnumBaseRules
            // builds converter bodies, RepositoryBaseRules builds signatures -
            // so a Kotlin run emits only what the kt bundle covers rather than
            // putting Java into a Kotlin source tree. Each joins as its rules
            // learn the language.
            if (kotlin) {
                generateEnums(model);
                generatePorts(model);
                // A .proto is not Java or Kotlin, so it is emitted unchanged.
                generateProtoPorts(model);
                generateKotlinDomainArtifacts(domainDirName, model, specs);
                generateSupportTypes(domainDirName, model, specs);
                // After the repositories: a MongoDB search is what they resolve (schemaInfo: model).
                writeSchemaInfo(model);
                continue;
            }

            generateEnums(model);
            generatePorts(model);
            generateProtoPorts(model);
            generateDomainArtifacts(domainDirName, model, specs);
            // After the mappers and repositories: a MyBatis or MongoDB search is what they resolve.
            writeSchemaInfo(model);
        }
    }

    /**
     * One file per declared DTO. A search DTO is a different artifact with its
     * own template, so which one to write is decided by what the DTO declares
     * itself to be.
     */
    /**
     * Mapper sections of the domain being generated. 2.x walks the entity
     * models first, emitting every forward mapping, then the DTO models,
     * emitting every reverse one, then the searchable pairs - so the halves
     * are kept apart and ordered at assembly.
     */
    private final List<String[]> mapperForwardSections = new ArrayList<String[]>();
    private final List<String> mapperReverseSections = new ArrayList<String>();
    private final List<String> mapperSpecSections = new ArrayList<String>();

    /** A MyBatis domain's search conditions, by search DTO name (MyBatisSearchRules). */
    private final Map<String, String> mybatisSearch = new java.util.HashMap<String, String>();

    /** A MongoDB domain's search conditions, by search DTO name (MyBatisSearchRules). */
    private final Map<String, String> mongoSearch = new java.util.HashMap<String, String>();

    /** The entities of a MongoDB domain whose repository is written with the domain's artifacts. */
    private final List<EntitySpec> mongoStored = new ArrayList<EntitySpec>();

    /** The entities of a MyBatis domain whose mapper is written with the domain's artifacts. */
    private final List<EntitySpec> mybatisMapped = new ArrayList<EntitySpec>();

    /** Every model of the run, for an entity a relation reaches in another domain. */
    private List<ECoreModel> runModels = new ArrayList<ECoreModel>();

    /** The shadow namespaces of the types the mapper's sections referenced. */
    private final java.util.Set<String> mapperNamespaces = new java.util.HashSet<String>();

    /** How many DTOs of each entity the domain has produced sections for. */
    private final Map<String, Integer> mapperOrdinals = new java.util.HashMap<String, Integer>();

    private void generateDtos(String domainDirName, ECoreModel model) {
        if (model.getDataTransferModels() == null) return;

        ModelComponentItems<io.elasticore.base.model.dto.DataTransfer> dtos =
                model.getDataTransferModels().getItems();
        for (int i = 0; i < dtos.size(); i++) {
            io.elasticore.base.model.dto.DataTransfer dto = dtos.get(i);
            String name = dto.getIdentity().getName();
            EntitySpec spec = SpecFactory.fromDto(dto, model, domainDirName);

            boolean searchable = dto.getMetaInfo().hasMetaAnnotation("searchable");
            ArtifactTarget out = target(model.getNamespace("dto"), name);

            // toSpec takes the search DTO as its parameter, so the mapper's
            // section for it cannot stand where a rule declined to write it.
            boolean searchDtoWritten = false;
            if (searchable) {
                searchDtoWritten = emit(spec, "srchdto", out, "jpa-searchdto",
                        typescript ? "jpa-dto-file-ts"
                                : kotlin ? "jpa-searchdto-file-kt"
                                : v3 ? "jpa-searchdto-file-v3" : "jpa-searchdto-file");
            } else {
                emit(spec, "dto", out, "jpa-dto",
                        typescript ? "jpa-dto-file-ts"
                                : kotlin ? "jpa-dto-file-kt"
                                : v3 ? "jpa-dto-file-v3" : "jpa-dto-file");
            }

            collectMapperSection(spec, dto, model, searchable, searchDtoWritten);

            // A @searchResult(entity) DTO with no @template is still what the
            // entity's search answers with, so the mapper converts the entity
            // to it - one way, as 2.x does for a SEARCH_RESULT relationship.
            String resultOf = searchable ? null : SpecFactory.searchResultEntityOf(dto, model);
            if (resultOf != null) {
                collectSearchResultSection(SpecFactory.fromDto(dto, model, domainDirName, resultOf));
            }

            if (!searchable) generateKeyDto(dto, model, domainDirName);
        }
    }

    /**
     * The key DTO of a templated DTO: the same file with only the key fields.
     * A DTO built from several templates has no single entity to key on, so
     * 2.x skips it - and so does this.
     */
    private void generateKeyDto(io.elasticore.base.model.dto.DataTransfer dto,
                                ECoreModel model, String domainDirName) {
        String template = io.elasticore.base.model.dto.TemplateList.namesOf(dto.getMetaInfo());
        if (template == null || template.isEmpty() || template.indexOf(',') >= 0) return;
        // An entity of another domain has its key DTO there, beside its service; the 3.0 code writes no
        // copy of it here (issue 331). The 2.x-compatible output keeps the one 2.x writes.
        if ((v3 || kotlin || typescript)
                && SpecFactory.ofAnotherDomain(template, dto.getIdentity().getDomainId())) return;
        // Named simply: an entity of another domain may be written with its domain (common:Office).
        String simple = template.substring(template.lastIndexOf(':') + 1).trim();

        String keyName = String.format("%sKeyDTO", simple);
        EntitySpec keySpec = SpecFactory.fromDto(dto, model, domainDirName);
        keySpec.keyDtoClassName(keyName);

        emit(keySpec, "dto",
                target(model.getNamespace("dto"), keyName),
                "jpa-dto", typescript ? "jpa-dto-file-ts"
                        : kotlin ? "jpa-dto-file-kt"
                        : v3 ? "jpa-dto-file-v3" : "jpa-dto-file");
    }

    private void addMapperNamespace(io.elasticore.base.model.pub.rules.FieldSpec f) {
        if (f.isBaseType()) return;
        String pkg = SpecFactory.packageOfType(f.coreItemType());
        if (pkg != null) mapperNamespaces.add(pkg + ".*");
        // The 3.0 code reads a value through the DTO its @dtype names, and so through that DTO's mapper - another
        // domain's (common's AddressDTO, CommonMapper) is in that domain's dto package (issue 484).
        String declared = v3 || kotlin ? f.dtoTypeName() : null;
        if (declared == null || declared.isEmpty() || currentModel == null) return;
        String dtoPkg =
                SpecFactory.packageOfType(io.elasticore.base.model.entity.TypeInfo.getParameterTypeName(declared));
        if (dtoPkg != null && !dtoPkg.equals(currentModel.getNamespace("dto"))) mapperNamespaces.add(dtoPkg + ".*");
    }

    /**
     * One mapper section per DTO-entity pair, built the way 2.x builds the
     * domain's mapper: the mapping methods for a templated DTO, the toSpec
     * methods for a searchable one. The sections are collected here and the
     * file is assembled with the domain artifacts.
     */
    /**
     * An engine for one mapper section, carrying the language being written.
     * A section is rendered on its own and then pasted into the domain file,
     * so it needs telling which language it is in - the file it lands in
     * cannot tell it afterwards.
     */
    private RuleEngine sectionEngine(String... ruleSets) {
        RuleEngine engine = new RuleEngine().templateSet(
                kotlin ? SourceCode.TemplateSet.KOTLIN
                        : v3 ? SourceCode.TemplateSet.V3 : SourceCode.TemplateSet.COMPATIBLE);

        // What the domain configured, so a mapper is written by the same
        // selection as everything else it is generated alongside. Without
        // this the mapper was the one artifact no configuration could reach,
        // and a ruleset could state a thing about the model in every file
        // except the one that reads and writes it - the aggregate boundary
        // was declared on the entity and then crossed by the mapper.
        for (io.elasticore.base.model.pub.rules.CodeRules r : configuredSectionRules()) {
            engine.register(r);
        }
        for (String rs : ruleSets) {
            for (io.elasticore.base.model.pub.rules.CodeRules r
                    : RuleCatalog.standard().rulesOf(rs)) {
                engine.register(r);
            }
        }
        // Suppressed here as everywhere else, so -PlistRules and the mapper agree.
        for (String id : RulesConfig.resolveSuppress(domainConfig("publisher.suppress"))) {
            engine.suppress(id);
        }
        return engine;
    }

    /**
     * The configured rule sets a mapper section may take, which is all of
     * them except the ones that decide what a section IS.
     *
     * A section's shell is the caller's to choose - a searchable DTO's
     * section is not the same file text as a templated one's, and the two
     * shells cannot both be registered without writing each other's output.
     * So the shells are filtered out here and named explicitly at the call,
     * exactly as before; everything else the configuration says is honoured.
     *
     * A domain that configures nothing adds nothing, which is what keeps the
     * default output byte-identical.
     */
    private java.util.List<io.elasticore.base.model.pub.rules.CodeRules> configuredSectionRules() {
        java.util.List<io.elasticore.base.model.pub.rules.CodeRules> out =
                new java.util.ArrayList<io.elasticore.base.model.pub.rules.CodeRules>();

        java.util.List<String> names = configuredRules();
        // A domain that names nothing still runs a bundle - the one its build
        // declared, or the v3 / Kotlin default. Reading only env.yml here
        // left the mapper sections without their boundary and write-guard
        // rules whenever the bundle came from the build rather than the
        // domain: members were dropped and refs wrote into other aggregates.
        // The compatible 2.x run stays exactly as it was.
        if (names == null && !typescript
                && (v3 || kotlin || RulesConfig.declaredArchitecture() != null)) {
            names = java.util.Collections.singletonList(defaultBundle());
        }
        // The project's own rule sets reach the mapper too. Only those on a
        // compatible run with nothing configured: adding the whole default
        // bundle there would change what 2.x wrote.
        if (names == null) {
            names = typescript ? null : RulesConfig.addedRules();
            if (names == null || names.isEmpty()) return out;
        } else {
            names = withAddedRules(names);
        }

        for (String name : names) {
            for (io.elasticore.base.model.pub.rules.CodeRules r
                    : RuleCatalog.standard().rulesOf(name)) {
                if (!decidesSectionShape(r)) out.add(r);
            }
        }
        return out;
    }

    /** Whether a rule set is one of the mapper shells the caller picks. */
    private boolean decidesSectionShape(io.elasticore.base.model.pub.rules.CodeRules r) {
        return r instanceof io.elasticore.base.model.pub.rules.base.MapperBaseRules
                || r instanceof io.elasticore.base.model.pub.rules.base.MapperAssembleRules
                || r instanceof io.elasticore.base.model.pub.rules.base.MapperSpecRules
                || r instanceof io.elasticore.base.model.pub.rules.base.MapperSpecShellRules
                || r instanceof io.elasticore.base.model.pub.rules.lang.java.MapperFileRules
                || r instanceof io.elasticore.base.model.pub.rules.lang.kotlin.KotlinMapperAssembleRules
                || r instanceof io.elasticore.base.model.pub.rules.lang.kotlin.KotlinMapperSpecShellRules;
    }

    private void collectMapperSection(EntitySpec spec,
                                      io.elasticore.base.model.dto.DataTransfer dto,
                                      ECoreModel model, boolean searchable,
                                      boolean searchDtoWritten) {
        String entityName = spec.getName();
        if (model.getEntityModels().findByName(entityName) == null) {
            if (searchable) warnSearchedElsewhere(dto, entityName);
            return;
        }

        // Only a DTO that gets reverse list methods takes a name: a search
        // DTO maps through toSpec, so one declared first must not push the
        // entity's own DTO to toBlogPost2List the way it did.
        if (!searchable) {
            Integer seenBefore = mapperOrdinals.get(entityName);
            int ordinal = (seenBefore == null ? 0 : seenBefore) + 1;
            mapperOrdinals.put(entityName, ordinal);
            spec.mapperOrdinal(ordinal);
        }

        // The shadow model of 2.x resolves every referenced type's package.
        for (io.elasticore.base.model.pub.rules.FieldSpec f : spec.dtoFields()) {
            addMapperNamespace(f);
        }
        for (io.elasticore.base.model.pub.rules.FieldSpec f : spec.allFields()) {
            addMapperNamespace(f);
        }

        try {
            if (searchable && persistence() == RulesConfig.Persistence.MYBATIS) {
                // Over MyBatis a search is the mapper XML's WHERE clause: its
                // conditions are kept for the entity's XML, and the mapper
                // class gets no toSpec.
                if (!searchDtoWritten) return;
                SourceCode conditions = sectionEngine("mybatis-search")
                        .run(spec, io.elasticore.base.model.pub.rules.mybatis.MyBatisSearchRules.TARGET);
                mybatisSearch.put(dto.getIdentity().getName(), String.join("\n",
                        conditions.blockLines(io.elasticore.base.model.pub.rules.mybatis.MyBatisSearchRules.BLOCK)));
                return;
            }
            if (searchable && persistence() == RulesConfig.Persistence.MONGO) {
                // Over MongoDB a search is the repository's Criteria, read off
                // the same conditions MyBatis reads; the mapper gets no toSpec.
                if (!searchDtoWritten) return;
                // Read as MyBatis reads them; what the rules say names this mode.
                spec.config(io.elasticore.base.model.pub.rules.mybatis.MyBatisSearchRules.MODE, "mongo");
                SourceCode conditions = sectionEngine("mybatis-search")
                        .run(spec, io.elasticore.base.model.pub.rules.mybatis.MyBatisSearchRules.TARGET);
                mongoSearch.put(
                        dto.getIdentity().getName(),
                        String.join(
                                "\n",
                                conditions.blockLines(
                                        io.elasticore.base.model.pub.rules.mybatis.MyBatisSearchRules.BLOCK)));
                return;
            }
            if (searchable) {
                // A search DTO a rule declined has no type to take, so the
                // section that would take it is not written either - and the
                // DTO is still not mapped, since a search DTO never was.
                if (!searchDtoWritten) return;
                SourceCode specCode = sectionEngine("jpa-mapper-spec",
                        kotlin ? "jpa-mapper-spec-shell-kt" : "jpa-mapper-spec-shell")
                        .run(spec, "mapper");
                // A rule may have declined the section - the aggregate reading
                // does, for a DTO of an entity nothing queries on its own.
                String text = specCode.isMake() ? specCode.renderBlock("spec") : "";
                if (!text.isEmpty()) mapperSpecSections.add(text);
            } else {
                SourceCode code = sectionEngine("jpa-mapper",
                        kotlin ? "jpa-mapper-assemble-kt" : "jpa-mapper-assemble")
                        .run(spec, "mapper");
                String fwd = code.renderBlock("forward");
                String rev = code.renderBlock("reverse");
                if (!fwd.isEmpty()) mapperForwardSections.add(new String[]{entityName, fwd});
                if (!rev.isEmpty()) mapperReverseSections.add(rev);
                // A migration check's, on a first 3.0 build: never this section's failure.
                if (preview != null && upgradeBases != null && Boolean.getBoolean(PROP_MIGRATION_CHECK)) {
                    try {
                        noteServerSet(dto.getIdentity().getName(), spec, code);
                    } catch (RuntimeException e) {
                        notes.add("[elcore3] " + dto.getIdentity().getName() + ": its @readonly / @noinput fields"
                                + " could not be read for the migration check (" + e + ")");
                    }
                }
            }
        } catch (RuntimeException e) {
            // A section that threw is mapping code the mapper will not carry,
            // and nothing downstream is missing a file to notice it by.
            failed++;
            notes.add(entityName + " mapper section: " + e);
        }
    }

    /**
     * A @searchable DTO is searched in its entity's domain only: the mapper's toSpec is written
     * where the entity is. Declared in another domain, it gets no toSpec and searches by nothing.
     */
    private static void warnSearchedElsewhere(io.elasticore.base.model.dto.DataTransfer dto, String entityName) {
        String named = dto.getMetaInfo()
                .getMetaAnnotationValue(io.elasticore.base.model.dto.DataTransferAnnotation.META_SEARCHABLE_NAME);
        if (named == null || named.isEmpty()) return;
        String domain = dto.getIdentity().getDomainId();
        String home = SpecFactory.domainOfEntity(entityName);
        // Another model of the same domain: not this warning's case.
        if (home != null && home.equals(domain)) return;
        String dtoName = dto.getIdentity().getName();
        // Quoted as written: @searchable(entity=X), or @searchable(X) as entity @dto declares its search DTO.
        String written = dto.getMetaInfo().getMetaAnnotationValue("searchable.entity") == null
                ? entityName
                : "entity=" + entityName;
        io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(
                home == null
                        ? String.format(
                                "[%s] %s @searchable(%s): no domain declares an entity %s, so nothing is"
                                        + " searched by %s (no toSpec is written).",
                                domain, dtoName, written, entityName, dtoName)
                        : String.format(
                                "[%s] %s @searchable(%s): %s is declared in domain '%s', and a search DTO is"
                                        + " searched only in its entity's domain - no toSpec is written for it here."
                                        + " Declare %s in domain '%s'.",
                                domain, dtoName, written, entityName, home, dtoName, home));
    }

    /** The entity-to-DTO half of a mapper section, for a @searchResult DTO without a @template. */
    private void collectSearchResultSection(EntitySpec spec) {
        for (io.elasticore.base.model.pub.rules.FieldSpec f : spec.dtoFields()) {
            addMapperNamespace(f);
        }
        try {
            SourceCode code = sectionEngine("jpa-mapper", kotlin ? "jpa-mapper-assemble-kt" : "jpa-mapper-assemble")
                    .run(spec, "mapper");
            String fwd = code.renderBlock("forward");
            if (!fwd.isEmpty()) mapperForwardSections.add(new String[] {spec.getName(), fwd});
        } catch (RuntimeException e) {
            failed++;
            notes.add(spec.getName() + " search result mapper section: " + e);
        }
    }

    /**
     * One interface per declared transaction port. A proto port is a
     * different artifact and its rule set declines to write this one.
     */
    private void generatePorts(ECoreModel model) {
        if (model.getPortModels() == null) return;
        if (model.getNamespace("port") == null) return;

        ModelComponentItems<io.elasticore.base.model.port.Port> ports =
                model.getPortModels().getItems();
        List<io.elasticore.base.model.pub.rules.PortSpec> springPorts =
                new ArrayList<io.elasticore.base.model.pub.rules.PortSpec>();
        for (int i = 0; i < ports.size(); i++) {
            io.elasticore.base.model.port.Port port = ports.get(i);
            String name = port.getIdentity().getName();
            io.elasticore.base.model.pub.rules.PortSpec spec = SpecFactory.fromPort(port, model);
            emitPort(spec, target(model.getNamespace("port"), name));
            if (spec.springHttp() && !spec.operations().isEmpty() && !typescript) springPorts.add(spec);
            // A database port of a MyBatis domain runs on MyBatis: a mapper, its XML and the adapter.
            if ((v3 || kotlin)
                    && !typescript
                    && io.elasticore.base.model.pub.rules.mybatis.MyBatisPortRules.applies(spec)) {
                emitMyBatisPort(spec);
            }
        }
        if (!springPorts.isEmpty()) emitSpringHttpServices(model, springPorts);

        // Where a properties file of Spring ports would be, looked at by
        // removeStale whether or not this run wrote one: turning httpPort:
        // spring off again must take the file away with the ports.
        if (ports.size() > 0 && !typescript) {
            String domainName = ports.get(0).getIdentity().getDomainId();
            ArtifactTarget props = ArtifactTarget.of("resource", "src/main/resources", "properties",
                    model.getNamespace("port"),
                    io.elasticore.base.model.pub.rules.base.SpringHttpPorts.propertiesName(domainName), true);
            File dir = new File(rootFor(props) + "/" + props.relativePath()).getParentFile();
            if (dir != null) generatedDirs.add(dir);
        }
    }

    /**
     * What registers a domain's Spring HTTP ports (httpPort: spring): the
     * configuration class beside them and the properties file with each
     * group's base URL and timeouts.
     */
    private void emitSpringHttpServices(ECoreModel model, List<io.elasticore.base.model.pub.rules.PortSpec> ports) {
        io.elasticore.base.model.pub.rules.PortSpec first = ports.get(0);
        String className = io.elasticore.base.model.pub.rules.base.SpringHttpPorts.configClassName(first.domainClassName());
        String domainName = first.id().substring(0, first.id().indexOf('.'));
        String propertiesName = io.elasticore.base.model.pub.rules.base.SpringHttpPorts.propertiesName(domainName);

        for (io.elasticore.base.model.pub.rules.PortSpec p : ports) {
            for (String what : io.elasticore.base.model.pub.rules.base.SpringHttpPorts.unsupported(p)) {
                io.elasticore.base.util.ConsoleLog.printWarn(String.format(
                        "[elcore3] %s: %s has no Spring HTTP client setting and is not applied (httpPort: spring)",
                        p.id(), what));
            }
        }

        ArtifactTarget config = target(model.getNamespace("port"), className);
        try {
            write(String.format("    %-12s %s", "httpServices", config.relativePath()), config,
                    io.elasticore.base.model.pub.rules.base.SpringHttpPorts.configuration(
                            kotlin ? io.elasticore.base.model.pub.rules.Syntax.KOTLIN
                                    : io.elasticore.base.model.pub.rules.Syntax.JAVA,
                            model.getNamespace("port"), className, propertiesName, ports));
        } catch (RuntimeException e) {
            failed(String.format("    %-12s %s", "httpServices", config.relativePath()), config, e);
        }

        // Beside the configuration class's package, which is where its @PropertySource looks.
        ArtifactTarget props = ArtifactTarget.of("resource", "src/main/resources", "properties",
                model.getNamespace("port"), propertiesName, true);
        try {
            write(String.format("    %-12s %s", "httpServices", props.relativePath()), props,
                    io.elasticore.base.model.pub.rules.base.SpringHttpPorts.properties(domainName, ports));
        } catch (RuntimeException e) {
            failed(String.format("    %-12s %s", "httpServices", props.relativePath()), props, e);
        }
    }

    /** A database port of a MyBatis domain: its mapper, the mapper's XML, and the adapter that implements the port. */
    private void emitMyBatisPort(io.elasticore.base.model.pub.rules.PortSpec spec) {
        String pkg = io.elasticore.base.model.pub.rules.mybatis.MyBatisPortRules.packageOf(spec);
        String name = spec.getName();
        emitPortArtifact(
                spec, io.elasticore.base.model.pub.rules.mybatis.MyBatisPortRules.MAPPER, target(pkg, name + "Mapper"));
        emitPortArtifact(spec, io.elasticore.base.model.pub.rules.mybatis.MyBatisPortRules.XML,
                ArtifactTarget.resource("src/main/resources", "xml", pkg, name + "Mapper"));
        emitPortArtifact(
                spec,
                io.elasticore.base.model.pub.rules.mybatis.MyBatisPortRules.ADAPTER,
                target(pkg, name + "Adapter"));
    }

    private void emitPortArtifact(io.elasticore.base.model.pub.rules.PortSpec spec, String targetName, ArtifactTarget out) {
        String label = String.format("    %-12s %s", targetName, out.relativePath());
        try {
            SourceCode code = engine("mybatis-port").run(spec, targetName);
            if (!code.isMake()) {
                skipped++;
                System.out.println(label + "  SKIP(dontMake)");
                return;
            }
            write(label, out, code.render());
        } catch (RuntimeException e) {
            failed(label, out, e);
        }
    }

    private void emitPort(io.elasticore.base.model.pub.rules.PortSpec spec, ArtifactTarget out) {
        String label = String.format("    %-12s %s", "port", out.relativePath());
        try {
            SourceCode code = engine("port").run(spec, "port");
            if (!code.isMake()) {
                skipped++;
                System.out.println(label + "  SKIP(dontMake)");
                return;
            }
            write(label, out, code.render());
        } catch (RuntimeException e) {
            failed(label, out, e);
        }
    }

    /**
     * One .proto file per declared gRPC port (meta type=proto). Every other
     * port kind is Java; this one is not, so it bypasses the "port" rule set
     * entirely rather than filling one of its slots.
     */
    private void generateProtoPorts(ECoreModel model) {
        if (model.getPortModels() == null) return;
        if (model.getNamespace("proto") == null) return;

        ModelComponentItems<io.elasticore.base.model.port.Port> ports =
                model.getPortModels().getItems();
        for (int i = 0; i < ports.size(); i++) {
            io.elasticore.base.model.port.Port port = ports.get(i);
            String type = port.getMetaInfo().getMetaAnnotationValue("type");
            if (!"proto".equals(type)) continue;

            io.elasticore.base.model.pub.rules.ProtoServiceSpec spec =
                    SpecFactory.fromProtoService(port, model);
            emitProto(spec, spec.target());
            // The stubs the .proto's service needs on this side of the wire.
            emitProtoStub(spec, "grpc_svc_provider", "Provider");
            emitProtoStub(spec, "grpc_svc_client", "Client");
        }
    }

    /**
     * One gRPC stub of a proto service. The .proto is language-neutral; these
     * are source in the language being generated, so they go to its tree.
     */
    private void emitProtoStub(io.elasticore.base.model.pub.rules.ProtoServiceSpec spec,
                               String artifact, String suffix) {
        ArtifactTarget out = target(spec.javaPackage(), spec.getName() + suffix);
        String label = String.format("    %-12s %s", "grpc", out.relativePath());
        try {
            SourceCode code = engine("grpc-stub").run(spec, artifact);
            if (!code.isMake()) {
                System.out.println(label + "  SKIP(dontMake)");
                return;
            }
            write(label, out, code.render());
        } catch (RuntimeException e) {
            failed(label, out, e);
        }
    }

    private void emitProto(io.elasticore.base.model.pub.rules.ProtoServiceSpec spec, ArtifactTarget out) {
        String label = String.format("    %-12s %s", "proto", out.relativePath());
        try {
            SourceCode code = engine("proto").run(spec, "proto");
            if (!code.isMake()) {
                skipped++;
                System.out.println(label + "  SKIP(dontMake)");
                return;
            }
            write(label, out, code.render());
        } catch (RuntimeException e) {
            failed(label, out, e);
        }
    }

    /** One file per declared enumeration. */
    private void generateEnums(ECoreModel model) {
        if (model.getEnumModels() == null) return;

        ModelComponentItems<io.elasticore.base.model.enums.EnumModel> enums =
                model.getEnumModels().getItems();
        boolean readsNames = (v3 || kotlin || typescript) && enumInputByName(model);
        for (int i = 0; i < enums.size(); i++) {
            io.elasticore.base.model.enums.EnumModel em = enums.get(i);
            String name = em.getIdentity().getName();

            io.elasticore.base.model.pub.rules.EnumSpec spec = SpecFactory.fromEnum(em, model);
            if (readsNames && spec.readsInputByName()) refuseNameCodeCollisions(model, spec);
            emitEnum(spec, name, target(model.getNamespace("enumeration"), name));
        }
    }

    /** env.yml {@code config: enumInputByName}, for the 3.0 code: whether it is true (anything else reads as false). */
    private static boolean enumInputByName(ECoreModel model) {
        return SpecFactory.enumInputByName(model);
    }

    /** env.yml {@code config: enumInputByName} that is neither true nor false: said once, and read as false. */
    private static void warnEnumInputByName(ECoreModel model) {
        String value = model.getConfig("enumInputByName");
        if (value == null) return;
        String setting = value.trim();
        if (!"true".equals(setting) && !"false".equals(setting)) {
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "[%s] enumInputByName: '%s' is not a value it takes - true (a JSON value names an"
                            + " enumeration by its code, then by its constant's name) or false;"
                            + " it is read as false.",
                    model.getInternalDomainName(), setting));
        }
    }

    /**
     * Under enumInputByName a value is read by the code first, then by the constant's name: a constant
     * named as another constant's code would make that value mean two constants. The build stops on it.
     */
    private static void refuseNameCodeCollisions(ECoreModel model, io.elasticore.base.model.pub.rules.EnumSpec spec) {
        for (String[] names : spec.nameCodeCollisions()) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                    "[%s] %s: with enumInputByName the constant %s is also read by its name, which is the %s"
                            + " of %s - \"%s\" would mean both. Rename one constant or change the code, or leave"
                            + " enumInputByName off.",
                    model.getInternalDomainName(), spec.getName(), names[0], spec.jsonFieldName(), names[1], names[0]));
        }
    }

    /** The artifacts a domain has one of, rather than one per entity. */
    private void generateDomainArtifacts(String domainDirName, ECoreModel model,
                                         List<EntitySpec> specs) {
        if (specs.isEmpty()) return;

        io.elasticore.base.model.pub.rules.DomainSpec domain =
                SpecFactory.fromDomain(domainDirName, model, specs);

        System.out.println("  [" + domainDirName + " domain artifacts]");

        boolean mybatis = persistence() == RulesConfig.Persistence.MYBATIS;
        markMyBatisResourceDirs(model);
        // Q is the JPA Criteria's metadata; a MyBatis domain has none.
        if (persistence() == RulesConfig.Persistence.MONGO) emitMongoRepositories(specs);
        else if (!mybatis) emitDomain(domain, "Q", ArtifactTarget.java(queryPackage(model), "Q"), "jpa-q");
        else emitMyBatisMappers(domain, model, specs);

        // The domain's mapper, in 2.x emission order: the forward mappings
        // follow the entity models' order, the reverse ones the DTO models',
        // and the toSpec sections close the file.
        // Sections are separated by an indented blank line on either side:
        // one before the first, two between neighbors, none after the last.
        assembleMapper(domain, model);
        emitDomain(domain, "repositoryHelper",
                ArtifactTarget.java(model.getNamespace("repository"),
                        String.format("%sRepositoryHelper", domain.className())),
                "jpa-repository-helper");
        emitContributedDomain(domain, model);
        generateSupportTypes(domainDirName, model, specs);
        emitArchitectureTest(domain, model);
        emitContractTests(domain, model, specs);
    }

    /**
     * Where a MyBatis run writes its XML and schema, looked at whichever
     * persistence this run writes: a domain moved back to JPA must not
     * leave a mapper behind that MyBatis would still bind. Only stamped,
     * never edited files go (removeStale).
     */
    private void markMyBatisResourceDirs(ECoreModel model) {
        for (ArtifactTarget where : new ArtifactTarget[] {
            ArtifactTarget.resource("src/main/resources", "xml", model.getNamespace("repository"), "x"),
            ArtifactTarget.resource("src/main/resources", "sql", "db", "x")
        }) {
            File dir = new File(rootFor(where) + "/" + where.relativePath()).getParentFile();
            if (dir != null && dir.isDirectory()) generatedDirs.add(dir);
        }
    }

    /**
     * A MongoDB domain's repositories, written after the DTOs, whose search
     * DTO says which conditions the Criteria holds. Q, the JPA Criteria's
     * metadata, is not written.
     */
    private void emitMongoRepositories(List<EntitySpec> specs) {
        for (EntitySpec spec : specs) {
            relateMyBatis(spec, specs);
        }
        for (EntitySpec spec : mongoStored) {
            spec.config(
                    io.elasticore.base.model.pub.rules.mongo.MongoRepositoryRules.SEARCH_CONFIG,
                    mongoSearch.get(spec.searchDtoClassName()));
            emit(
                    spec,
                    io.elasticore.base.model.pub.rules.mongo.MongoRepositoryRules.TARGET,
                    target(currentModel.getNamespace("repository"), spec.getName() + "Repository"),
                    "mongo-repository");
        }
        mongoStored.clear();
        mongoSearch.clear();
    }

    /**
     * A MyBatis domain's mappers - the interface beside the service's other
     * dependencies, the XML under the same package in the resources - and the
     * domain's schema. Written after the DTOs, whose search DTO says which
     * conditions the XML's WHERE clause holds.
     */
    private void emitMyBatisMappers(io.elasticore.base.model.pub.rules.DomainSpec domain, ECoreModel model,
                                    List<EntitySpec> specs) {
        for (EntitySpec spec : specs) {
            relateMyBatis(spec, specs);
        }
        // The collections: the entity a collection holds gets the statements
        // that read them for a list of keys and delete them with their root,
        // and a mapper of its own when it has no service - an order's lines.
        Map<EntitySpec, List<String>> inbound = new java.util.LinkedHashMap<EntitySpec, List<String>>();
        for (EntitySpec spec : specs) {
            for (io.elasticore.base.model.pub.rules.FieldSpec f
                    : io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.collections(spec)) {
                io.elasticore.base.model.pub.rules.FieldSpec back =
                        io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.backField(spec, f);
                EntitySpec target = null;
                for (EntitySpec s : specs) {
                    if (s.getName().equals(f.coreItemType())) target = s;
                }
                // A collection of another domain's rows is that domain's mapper to read.
                if (target == null) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                            "[elcore3] %s.%s: mode: mybatis reads a collection of the domain's own entities;"
                                    + " %s is not one", spec.domainClassName(), spec.getName() + "." + f.name(),
                            f.coreItemType()));
                    continue;
                }
                List<String> backs = inbound.get(target);
                if (backs == null) inbound.put(target, backs = new ArrayList<String>());
                if (!backs.contains(back.name())) backs.add(back.name());
                if (!mybatisMapped.contains(target)) {
                    target.config(io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.SERVICED_CONFIG, "false");
                    mybatisMapped.add(target);
                }
            }
        }
        // A member a root holds by a to-one relation: its mapper too, for the
        // root's adapter to write it with the root (MyBatisSql.isMemberReference).
        for (EntitySpec spec : specs) {
            for (io.elasticore.base.model.pub.rules.FieldSpec f
                    : io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.fields(spec)) {
                if (!io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.isMemberReference(spec, f)) continue;
                for (EntitySpec s : specs) {
                    if (!s.getName().equals(f.coreItemType()) || mybatisMapped.contains(s)) continue;
                    s.config(io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.SERVICED_CONFIG, "false");
                    mybatisMapped.add(s);
                }
            }
        }
        for (Map.Entry<EntitySpec, List<String>> in : inbound.entrySet()) {
            in.getKey().config(io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.INBOUND_CONFIG,
                    String.join("\n", in.getValue()));
        }
        for (EntitySpec spec : mybatisMapped) {
            spec.config(io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.SEARCH_CONFIG,
                    mybatisSearch.get(spec.searchDtoClassName()));
            String name = spec.getName() + "Repository";
            emit(
                    spec,
                    io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.REPOSITORY,
                    target(model.getNamespace("repository"), name),
                    "mybatis-mapper");
            emit(spec, io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.XML,
                    ArtifactTarget.resource("src/main/resources", "xml",
                            model.getNamespace("repository"), name), "mybatis-mapper");
        }
        mybatisMapped.clear();
        mybatisSearch.clear();
        // The tables to start on, for H2 - unless the project's DDL writes
        // this domain's tables, for every database it names (writeDdl).
        if (!ddlOf(model).enabled()) {
            emitDomain(domain, io.elasticore.base.model.pub.rules.mybatis.MyBatisSchemaRules.TARGET,
                    ArtifactTarget.resource("src/main/resources", "sql", "db", domain.getName() + "-schema"),
                    "mybatis-schema");
        }
    }

    /**
     * Hands an entity the entities its relations point at, and theirs in
     * turn: the mapper reads the joined row's columns and the keys of the
     * rows that one points at, an embedded value's columns and the rows of a
     * collection. One of another domain is built from its model.
     */
    private void relateMyBatis(EntitySpec spec, List<EntitySpec> specs) {
        relateMyBatis(spec, specs, new java.util.HashSet<EntitySpec>());
    }

    private void relateMyBatis(EntitySpec spec, List<EntitySpec> specs, java.util.Set<EntitySpec> seen) {
        // Each spec once: relations may run in a cycle (a department's parent).
        if (!seen.add(spec)) return;
        // The class it extends first: an @abstract one's columns are the
        // row's, and its relations are read with the row like the entity's own.
        String parent = spec.parentName() == null ? null : spec.parentName().trim();
        if (parent != null && !parent.isEmpty() && !parent.equals(spec.getName())) {
            EntitySpec own = null;
            for (EntitySpec s : specs) {
                if (s.getName().equals(parent)) own = s;
            }
            EntitySpec known = spec.related(parent);
            if (known == null || (own != null && known != own)) {
                EntitySpec target = own != null ? own : ownModelSpec(parent);
                if (target == null) target = foreignSpec(parent);
                if (target != null) {
                    spec.knownRelated(parent, target);
                    relateMyBatis(target, specs, seen);
                }
            } else {
                relateMyBatis(known, specs, seen);
            }
        }
        for (io.elasticore.base.model.pub.rules.FieldSpec f
                : io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.fields(spec)) {
            if (!f.isEntityRef() && !io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.isEmbedded(spec, f)) continue;
            String type = f.coreItemType();
            EntitySpec own = null;
            for (EntitySpec s : specs) {
                if (s.getName().equals(type)) own = s;
            }
            // One related while the entity was written (relateMyBatisEarly)
            // was built from the model alone; the domain's own spec, which
            // knows the run's enums, takes its place.
            EntitySpec known = spec.related(type);
            if (known != null && (own == null || known == own)) {
                // Its own relations still have to be known - one related early
                // (relateMyBatisEarly) was not walked further.
                if (known != spec) relateMyBatis(known, specs, seen);
                continue;
            }
            EntitySpec target = own != null ? own : foreignSpec(type);
            if (target == null) continue;
            spec.knownRelated(type, target);
            if (target != spec) relateMyBatis(target, specs, seen);
        }
    }

    /**
     * Hands an entity being written the types of its embedded values and
     * collections, so what MyBatis cannot write of them is refused before
     * its files are: the domain's later entities have no spec yet, so these
     * are built from the model, and relateMyBatis replaces them.
     */
    private void relateMyBatisEarly(EntitySpec spec) {
        // The class it extends, and the one that extends in turn: whether it
        // is @abstract decides whether its columns are this row's.
        String parent = spec.parentName() == null ? null : spec.parentName().trim();
        if (parent != null && !parent.isEmpty() && !parent.equals(spec.getName()) && spec.related(parent) == null) {
            EntitySpec target = ownModelSpec(parent);
            if (target == null) target = foreignSpec(parent);
            if (target != null) {
                spec.knownRelated(parent, target);
                relateMyBatisEarly(target);
            }
        }
        for (io.elasticore.base.model.pub.rules.FieldSpec f
                : io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.fields(spec)) {
            boolean embedded = io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.isEmbedded(spec, f);
            // An embedded type's parts, a collection's rows, and a to-one's
            // target (whether it holds this row's key, mappedBy).
            if (!embedded && !f.isEntityRef()) continue;
            if (spec.related(f.coreItemType()) != null) continue;
            EntitySpec target = ownModelSpec(f.coreItemType());
            if (target == null) target = foreignSpec(f.coreItemType());
            if (target != null) {
                spec.knownRelated(f.coreItemType(), target);
                // A member written with this row has the columns of what it extends too.
                relateParentEarly(target);
                if (persistence() == RulesConfig.Persistence.MONGO) {
                    relateMembersEarly(target, new java.util.HashSet<String>());
                }
            }
        }
    }

    /**
     * MongoDB keeps a member's own members inside the same document, and the
     * service that writes the document cleans their html (HtmlRules): a
     * member - an entity without a collection of its own - is handed its
     * relations too, to any depth, each entity once.
     */
    private void relateMembersEarly(EntitySpec member, java.util.Set<String> seen) {
        if (io.elasticore.base.model.pub.rules.mongo.MongoDocs.ownCollection(member.getName())) return;
        if (!seen.add(member.getName())) return;
        for (io.elasticore.base.model.pub.rules.FieldSpec f :
                io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.fields(member)) {
            if (!f.isEntityRef()) continue;
            EntitySpec target = member.related(f.coreItemType());
            if (target == null) {
                target = ownModelSpec(f.coreItemType());
                if (target == null) target = foreignSpec(f.coreItemType());
                if (target == null) continue;
                member.knownRelated(f.coreItemType(), target);
                relateParentEarly(target);
            }
            relateMembersEarly(target, seen);
        }
    }

    /** The classes a related entity extends, for the columns of its row. */
    private void relateParentEarly(EntitySpec spec) {
        String parent = spec.parentName() == null ? null : spec.parentName().trim();
        if (parent != null && !parent.isEmpty() && !parent.equals(spec.getName()) && spec.related(parent) == null) {
            EntitySpec target = ownModelSpec(parent);
            if (target == null) target = foreignSpec(parent);
            if (target != null) {
                spec.knownRelated(parent, target);
                relateParentEarly(target);
            }
        }
    }

    // ---- the project's DDL ------------------------------------------------------------

    /** The project's DDL setting (the build's elasticore { ddl }), read once. */
    private io.elasticore.base.model.pub.rules.schema.DdlConfig projectDdl;
    private final List<DdlRun.Part> ddlParts = new ArrayList<DdlRun.Part>();

    private io.elasticore.base.model.pub.rules.schema.DdlConfig projectDdl() {
        if (projectDdl == null) {
            try {
                // The diagrams of a project that names no database are PostgreSQL's.
                projectDdl = Boolean.getBoolean(io.elasticore.base.model.pub.rules.schema.DdlConfig.ERD)
                        ? io.elasticore.base.model.pub.rules.schema.DdlConfig.forErd()
                        : io.elasticore.base.model.pub.rules.schema.DdlConfig.global();
            } catch (IllegalArgumentException e) {
                io.elasticore.base.model.pub.rules.ModelCheck.fail("[elcore3] " + e.getMessage());
                projectDdl = io.elasticore.base.model.pub.rules.schema.DdlConfig.OFF;
            }
        }
        return projectDdl;
    }

    /** A domain's DDL: the project's, with what its env.yml says instead. */
    /** The databases a domain writes its DDL for; none when it writes none or says one wrongly (said elsewhere). */
    private java.util.List<io.elasticore.base.model.pub.rules.schema.Database> declaredDatabases(ECoreModel model) {
        try {
            return io.elasticore.base.model.pub.rules.schema.DdlConfig.forDomain(projectDdl(), model::getConfig)
                    .databases;
        } catch (IllegalArgumentException e) {
            return java.util.Collections.emptyList();
        }
    }

    private io.elasticore.base.model.pub.rules.schema.DdlConfig ddlOf(final ECoreModel model) {
        try {
            return io.elasticore.base.model.pub.rules.schema.DdlConfig.forDomain(projectDdl(), model::getConfig);
        } catch (IllegalArgumentException e) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail("[elcore3] " + model.getInternalDomainName() + ": " + e.getMessage());
            return io.elasticore.base.model.pub.rules.schema.DdlConfig.OFF;
        }
    }

    /** The members of the domain's aggregates the domain rules bind, which their roots write; null where none are. */
    private java.util.Set<String> boundMembers(ECoreModel model) {
        if (!(((v3 || kotlin) && persistence() == RulesConfig.Persistence.MYBATIS)
                        || ((v3 || kotlin) && persistence() == RulesConfig.Persistence.MONGO))
                || typescript
                || !selectsNamed("DddAggregateRules")) return null;
        java.util.Set<String> members = new java.util.HashSet<String>();
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            String name = all.get(i).getIdentity().getName();
            String root = SpecFactory.aggregateOfModel(name, model);
            if (root != null && !root.equals(name)) members.add(name);
        }
        return members;
    }

    /**
     * A MyBatis domain's entities as elcore3 builds them for its tables (MyBatisTables), with nothing
     * generated: what elcoreErd draws them from.
     */
    private List<EntitySpec> tableSpecs(String domainDirName, ECoreModel model, List<ECoreModel> allModels) {
        currentModel = model;
        io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.aggregateBoundaries(boundMembers(model));
        List<EntitySpec> specs = new ArrayList<EntitySpec>();
        ModelComponentItems<Entity> entities = model.getEntityModels().getItems();
        for (int i = 0; i < entities.size(); i++) {
            EntitySpec spec = SpecFactory.fromEntity(entities.get(i), model, domainDirName);
            for (ECoreModel m : allModels) SpecFactory.registerEnums(spec, m);
            SpecFactory.registerAllEmbeddables(spec, allModels);
            if (optionalEmbeddables == null) optionalEmbeddables = SpecFactory.optionalEmbeddables(allModels);
            SpecFactory.knownOptionalEmbeddables(spec, optionalEmbeddables);
            SpecFactory.registerParentReferencing(spec, model, allModels);
            specs.add(spec);
        }
        // The entities its relations point at, as the mappers are written with.
        for (EntitySpec spec : specs) relateMyBatis(spec, specs);
        return specs;
    }

    /** Remembers the domain for the DDL written once every domain is generated. */
    private void recordDdl(String domainDirName, ECoreModel model, List<EntitySpec> specs) {
        // Every domain, the ones the DDL leaves out too: their entities are theirs, not "outside every domain".
        io.elasticore.base.model.pub.rules.schema.DdlConfig ddl = ddlOf(model);
        if (RulesConfig.mongo(model.getConfig("mode"))) {
            // A collection has no DDL; its indexes are the entity's annotations.
            if (ddl.enabled()) {
                io.elasticore.base.util.ConsoleLog.storeLog(
                        "DSL_WARN",
                        "[" + domainDirName
                                + "] is mode: mongo - no DDL is written for it; its indexes are declared on the entities");
            }
            ddl = io.elasticore.base.model.pub.rules.schema.DdlConfig.OFF;
        }
        boolean mybatis = RulesConfig.mybatis(model.getConfig("mode"));
        String root = domainRoot != null ? domainRoot : projectRoot;
        List<String> entities = new ArrayList<String>();
        ModelComponentItems<Entity> items = model.getEntityModels().getItems();
        for (int i = 0; i < items.size(); i++)
            entities.add(items.get(i).getIdentity().getName());
        // A collection's index is on its fields, not on a table's columns: checked by the MongoDB rules.
        boolean indexed = false;
        if (!RulesConfig.mongo(model.getConfig("mode"))) {
            for (EntitySpec s : specs) indexed |= !s.indexes().isEmpty();
        }
        ddlParts.add(new DdlRun.Part(
                domainDirName, ddl, root, mybatis ? specs : null, model.getNamespace("entity"), entities, indexed));
    }

    /** The project's DDL, and the check of the indexes' columns: run when every domain has been generated. */
    private void writeDdl() {
        boolean any = false;
        boolean indexed = false;
        for (DdlRun.Part p : ddlParts) {
            any |= p.config.enabled();
            indexed |= p.indexed;
        }
        // The tables as diagrams instead (elcoreErd): drawn from the schema the DDL is written from.
        boolean erd = Boolean.getBoolean(io.elasticore.base.model.pub.rules.schema.DdlConfig.ERD);
        if (!any && !indexed) return;
        java.util.Set<String> sources = new java.util.LinkedHashSet<String>();
        sources.add(projectRoot);
        if (moduleRoots != null) sources.addAll(moduleRoots.values());
        for (DdlRun.Part p : ddlParts) sources.add(p.root);
        final Map<String, String> savedModules = packageModuleMap;
        final String savedRoot = domainRoot;
        // elcoreValidate wrote no source: the tables are read off the sources as the run would leave them.
        List<String> read = new ArrayList<String>(sources);
        java.nio.file.Path overlay = null;
        if (preview != null) {
            try {
                overlay = java.nio.file.Files.createTempDirectory("elcore-validate");
                read = overlaySources(read, overlay.toFile());
            } catch (IOException e) {
                io.elasticore.base.model.pub.rules.ModelCheck.fail(
                        "[elcore3] ddl: the sources to read the tables off cannot be laid out - " + e.getMessage());
                deleteTree(overlay);
                return;
            }
        }
        DdlRun run = new DdlRun(ddlParts, projectRoot, read, (root, dir, name, ext, content) -> {
            // Under the root the domain is written to, whatever module the last one was.
            packageModuleMap = null;
            domainRoot = root;
            ArtifactTarget out = ArtifactTarget.resource("src/main/resources", ext, dir.replace('/', '.'), name);
            File d = new File(root + "/" + out.relativePath()).getParentFile();
            if (d != null) generatedDirs.add(d);
            write(String.format("    %-12s %s", "ddl", out.relativePath()), out, content);
        });
        // ddl { erd = 'chartdb' }: a diagram of each group with the DDL. elcoreErd writes its own instead.
        String withDdl = System.getProperty(io.elasticore.base.model.pub.rules.schema.DdlConfig.ERD_WITH_DDL);
        boolean erdWithDdl = !erd && withDdl != null && !withDdl.trim().isEmpty();
        if (erdWithDdl && !io.elasticore.base.model.pub.rules.schema.DdlConfig.CHARTDB.equals(withDdl.trim())) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail("[elcore3] ddl: erd = '" + withDdl.trim()
                    + "' is no diagram it writes - erd = 'chartdb' writes a ChartDB diagram of each group");
            erdWithDdl = false;
        }
        // In the build directory; elcoreValidate and the migration check write none.
        if ((erd || erdWithDdl) && preview == null) {
            String dir = System.getProperty(io.elasticore.base.model.pub.rules.schema.DdlConfig.ERD_DIR);
            String layout = System.getProperty(io.elasticore.base.model.pub.rules.schema.DdlConfig.ERD_LAYOUT);
            File to = dir != null ? new File(dir) : new File(projectRoot, "build/elasticore/erd");
            String name = System.getProperty(
                    io.elasticore.base.model.pub.rules.schema.DdlConfig.ERD_NAME,
                    new File(projectRoot).getAbsoluteFile().getName());
            File from = layout != null ? new File(layout) : null;
            if (erd) run.erd(to, name, from);
            else run.erdWithDdl(to, name, from);
        }
        if (preview != null) {
            // A migration is written once, and only by a build: one this run would write is the DSL changed
            // without one. The state is a file like any other.
            run.dry((file, text) -> {
                preview.wrote(canonical(file), text.replace("\r\n", "\n"));
                if (!file.getName().equals("schema-state.json")) wouldMigrate.add(relative(file));
            });
        }
        try {
            // The DDL first: it reads the sources for the databases it is written for, and the check reuses them.
            if (any) run.run(projectDdl());
            if (indexed && !erd) run.checkIndexes();
        } catch (IOException e) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail("[elcore3] ddl: " + e.getMessage());
        } finally {
            packageModuleMap = savedModules;
            domainRoot = savedRoot;
            deleteTree(overlay);
        }
        for (String m : run.messages()) io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", m);
        for (String p : run.problems()) io.elasticore.base.model.pub.rules.ModelCheck.fail(p);
    }

    /** The migrations elcoreValidate found the build would write. */
    private final List<String> wouldMigrate = new ArrayList<String>();

    /**
     * The files the DDL step and orm.xml write, by canonical file: the full schema of each database, each
     * module's orm.xml (or elasticore-orm.xml beside one of the developer's). elcoreMigrationCheck runs neither
     * step, so these are not among the files it produced - and not stale for that (issue 448).
     */
    private java.util.Set<File> ddlAndOrmFiles() {
        final java.util.Set<File> out = new java.util.HashSet<File>();
        new DdlRun(
                        ddlParts,
                        projectRoot,
                        java.util.Collections.<String>emptyList(),
                        (root, dir, name, ext, content) -> {
                            ArtifactTarget at =
                                    ArtifactTarget.resource("src/main/resources", ext, dir.replace('/', '.'), name);
                            out.add(canonical(new File(root + "/" + at.relativePath())));
                        })
                .schemaFiles(projectDdl());
        for (Map.Entry<String, OrmMapping> en : ormByRoot.entrySet()) {
            if (en.getValue().isEmpty()) continue;
            out.add(canonical(new File(en.getKey() + "/src/main/resources/META-INF/orm.xml")));
            out.add(canonical(new File(en.getKey() + "/src/main/resources/META-INF/elasticore-orm.xml")));
        }
        return out;
    }

    /**
     * Each source root's src/main as the run would leave it, under a directory
     * of its own in {@code into}: the files on disk, with what the run would
     * write in place and what it would remove taken out. The roots returned
     * are in the order given.
     */
    private List<String> overlaySources(List<String> roots, File into) throws IOException {
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < roots.size(); i++) {
            File from = canonical(new File(roots.get(i), "src/main"));
            File to = new File(into, "r" + i + "/src/main");
            copyTree(from, to);
            String prefix = from.getPath() + File.separator;
            for (Map.Entry<File, String> w : preview.written().entrySet()) {
                String path = w.getKey().getPath();
                if (!path.startsWith(prefix)) continue;
                File target = new File(to, path.substring(prefix.length()));
                File dir = target.getParentFile();
                if (dir != null && !dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
                java.nio.file.Files.write(target.toPath(), w.getValue().getBytes(StandardCharsets.UTF_8));
            }
            for (File gone : preview.removedFiles()) {
                String path = canonical(gone).getPath();
                if (!path.startsWith(prefix)) continue;
                java.nio.file.Files.deleteIfExists(new File(to, path.substring(prefix.length())).toPath());
            }
            out.add(new File(into, "r" + i).getPath());
        }
        return out;
    }

    private static void copyTree(File from, final File to) throws IOException {
        if (!from.isDirectory()) return;
        final java.nio.file.Path source = from.toPath();
        java.nio.file.Files.walkFileTree(source, new java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
            @Override
            public java.nio.file.FileVisitResult preVisitDirectory(
                    java.nio.file.Path dir, java.nio.file.attribute.BasicFileAttributes attrs) throws IOException {
                java.nio.file.Files.createDirectories(
                        to.toPath().resolve(source.relativize(dir).toString()));
                return java.nio.file.FileVisitResult.CONTINUE;
            }

            @Override
            public java.nio.file.FileVisitResult visitFile(
                    java.nio.file.Path file, java.nio.file.attribute.BasicFileAttributes attrs) throws IOException {
                java.nio.file.Files.copy(
                        file, to.toPath().resolve(source.relativize(file).toString()));
                return java.nio.file.FileVisitResult.CONTINUE;
            }
        });
    }

    /** A directory made by createTempDirectory, and all in it; null is nothing. */
    private static void deleteTree(java.nio.file.Path dir) {
        if (dir == null || !java.nio.file.Files.isDirectory(dir)) return;
        try {
            java.nio.file.Files.walkFileTree(dir, new java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
                @Override
                public java.nio.file.FileVisitResult visitFile(
                        java.nio.file.Path file, java.nio.file.attribute.BasicFileAttributes attrs) throws IOException {
                    java.nio.file.Files.delete(file);
                    return java.nio.file.FileVisitResult.CONTINUE;
                }

                @Override
                public java.nio.file.FileVisitResult postVisitDirectory(java.nio.file.Path d, IOException e)
                        throws IOException {
                    java.nio.file.Files.delete(d);
                    return java.nio.file.FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            // A temporary directory left behind is the system's to clear.
        }
    }

    /** Specs ownModelSpec built, per model and entity name. */
    private final Map<String, EntitySpec> ownModelSpecs = new java.util.HashMap<String, EntitySpec>();

    /**
     * An entity of the model being written, as a spec built from that model -
     * so a type of the same name in another domain of the run is not the one
     * read.
     */
    private EntitySpec ownModelSpec(String entityName) {
        if (currentModel == null || currentModel.getEntityModels() == null) return null;
        String key = currentModel.getInternalDomainName() + "/" + entityName;
        if (ownModelSpecs.containsKey(key)) return ownModelSpecs.get(key);
        Entity entity = currentModel.getEntityModels().findByName(entityName);
        EntitySpec spec = entity == null ? null
                : SpecFactory.fromEntity(entity, currentModel, currentModel.getInternalDomainName());
        ownModelSpecs.put(key, spec);
        return spec;
    }

    /**
     * "domain crm: Order.customer is Customer of MyBatis domain shop" for the
     * first relation of a JPA domain's entity to an entity of a MyBatis one,
     * or null when there is none.
     */
    static String jpaReachingMyBatis(List<ECoreModel> models) {
        if (models == null) return null;
        Map<String, String> mybatisEntities = new java.util.HashMap<String, String>();
        for (ECoreModel m : models) {
            if (m.getEntityModels() == null || !RulesConfig.mybatis(m.getConfig("mode"))) continue;
            ModelComponentItems<Entity> items = m.getEntityModels().getItems();
            for (int i = 0; i < items.size(); i++) {
                mybatisEntities.put(items.get(i).getIdentity().getName(), m.getInternalDomainName());
            }
        }
        if (mybatisEntities.isEmpty()) return null;
        for (ECoreModel m : models) {
            if (m.getEntityModels() == null || RulesConfig.mybatis(m.getConfig("mode"))) continue;
            ModelComponentItems<Entity> items = m.getEntityModels().getItems();
            for (int i = 0; i < items.size(); i++) {
                Entity entity = items.get(i);
                ModelComponentItems<io.elasticore.base.model.entity.Field> fields = entity.getItems();
                for (int j = 0; j < fields.size(); j++) {
                    io.elasticore.base.model.entity.Field f = fields.get(j);
                    if (f.getTypeInfo() == null || f.getTypeInfo().isBaseType()) continue;
                    String target = f.getTypeInfo().getCoreItemType();
                    String domain = mybatisEntities.get(target);
                    if (domain != null) {
                        return "domain " + m.getInternalDomainName() + ": " + entity.getIdentity().getName() + "."
                                + f.getName() + " is " + target + " of the MyBatis domain " + domain;
                    }
                }
            }
        }
        return null;
    }

    /**
     * "domain crm: Lead.customer is Customer of the MongoDB domain shop" for
     * the first relation that crosses between a MongoDB domain and one that
     * is not, either way; null when none does. A document is not an @Entity
     * or a row, and a row is not a document a reference can point at.
     */
    static String crossingMongo(List<ECoreModel> models) {
        if (models == null) return null;
        Map<String, ECoreModel> owner = new java.util.HashMap<String, ECoreModel>();
        boolean any = false;
        for (ECoreModel m : models) {
            if (m.getEntityModels() == null) continue;
            any |= RulesConfig.mongo(m.getConfig("mode"));
            ModelComponentItems<Entity> items = m.getEntityModels().getItems();
            for (int i = 0; i < items.size(); i++)
                owner.put(items.get(i).getIdentity().getName(), m);
        }
        if (!any) return null;
        for (ECoreModel m : models) {
            if (m.getEntityModels() == null) continue;
            boolean mongo = RulesConfig.mongo(m.getConfig("mode"));
            ModelComponentItems<Entity> items = m.getEntityModels().getItems();
            for (int i = 0; i < items.size(); i++) {
                Entity entity = items.get(i);
                ModelComponentItems<io.elasticore.base.model.entity.Field> fields = entity.getItems();
                for (int j = 0; j < fields.size(); j++) {
                    io.elasticore.base.model.entity.Field f = fields.get(j);
                    if (f.getTypeInfo() == null || f.getTypeInfo().isBaseType()) continue;
                    ECoreModel other = owner.get(f.getTypeInfo().getCoreItemType());
                    if (other == null || RulesConfig.mongo(other.getConfig("mode")) == mongo) continue;
                    return "domain " + m.getInternalDomainName() + ": "
                            + entity.getIdentity().getName() + "."
                            + f.getName() + " is " + f.getTypeInfo().getCoreItemType() + " of the "
                            + (mongo ? "" : "MongoDB ") + "domain " + other.getInternalDomainName();
                }
            }
        }
        return null;
    }

    /** The specs foreignSpec built, once per entity for the run: a cycle among them ends. */
    private final Map<String, EntitySpec> foreignSpecs = new java.util.HashMap<String, EntitySpec>();

    /** An entity of another domain of the run, as a spec; null when none is called that. */
    private EntitySpec foreignSpec(String entityName) {
        if (foreignSpecs.containsKey(entityName)) return foreignSpecs.get(entityName);
        EntitySpec found = null;
        for (ECoreModel m : runModels) {
            if (m.getEntityModels() == null) continue;
            Entity entity = m.getEntityModels().findByName(entityName);
            if (entity != null) {
                found = SpecFactory.fromEntity(entity, m, m.getInternalDomainName());
                break;
            }
        }
        foreignSpecs.put(entityName, found);
        return found;
    }

    /**
     * archTest: true - the hexagon's boundaries as an ArchUnit test, written
     * once; for a domain whose rules are the layered ones (no aggregate rules),
     * the layers' rules, which its code holds.
     */
    private void emitArchitectureTest(io.elasticore.base.model.pub.rules.DomainSpec domain, ECoreModel model) {
        if (typescript || !"true".equalsIgnoreCase(model.getConfig("archTest", "false"))) return;
        String pkg = ArchitectureTestSource.basePackage(model);
        if (pkg == null) return;
        String name = domain.className() + "ArchitectureTest";
        ArtifactTarget out = kotlin
                ? ArtifactTarget.of("kotlin", "src/test/kotlin", "kt", pkg, name, true)
                : ArtifactTarget.of("java", "src/test/java", "java", pkg, name, true);
        String label = String.format("    %-12s %s", "archTest", out.relativePath());
        // The project's own packages under the base go in by their first segment (issue 173); one that no
        // segment places is said, once, rather than guessed.
        ArchitectureTestSource.Layers layers = ArchitectureTestSource.layers(model, pkg, mainSourcePackages());
        for (String unplaced : layers.unplaced) {
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "[%s] %s: %s places a package of your own by its first segment after %s (domain, application,"
                            + " adapter, infrastructure), and this one has none of them - it is not checked. Move it"
                            + " under one of them, or add its rule to the test.",
                    model.getInternalDomainName(), unplaced, name, pkg));
        }
        boolean layered = !selects(io.elasticore.base.model.pub.rules.AggregateBoundaries.class);
        write(label, out, ArchitectureTestSource.render(model, name, pkg, kotlin, xmlMapping(), layers, layered));
    }

    /** The entities whose controller this run wrote: what the contract tests make rows through. */
    private final java.util.Set<String> contractServed = new java.util.HashSet<String>();

    /** The entities whose controller this run wrote with POST /export: what the contract tests of the export call. */
    private final java.util.Set<String> contractExported = new java.util.HashSet<String>();

    /** The contract tests of the run (testCode: contract), and the summary they leave; null until a domain asks. */
    private ContractTestSource contract;

    /**
     * testCode: contract - the tests of what the DSL declares, over the API:
     * a support class for the domain and a test class per entity, written
     * once and merged as the architecture test is (ContractTestSource).
     */
    private void emitContractTests(
            io.elasticore.base.model.pub.rules.DomainSpec domain, ECoreModel model, List<EntitySpec> specs) {
        if (typescript) return;
        String testCode = String.valueOf(model.getConfig("testCode", "false")).trim();
        // As "true" is read: exactly. A value it does not take is said, and writes nothing.
        if (!"true".equals(testCode) && !"false".equals(testCode) && !"contract".equals(testCode)) {
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "[%s] testCode: '%s' is not a value it takes - \"true\" (the service unit tests), \"contract\""
                            + " (the contract tests) or \"false\"; no test code is written for it.",
                    model.getInternalDomainName(), testCode));
            return;
        }
        if (!"contract".equals(testCode)) return;
        if (!v3 && !kotlin) {
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "[%s] testCode: contract is written for the 3.0 output and Kotlin - this domain generates the 2.x"
                            + " code (output = 'v2'), and gets no contract tests.",
                    model.getInternalDomainName()));
            return;
        }
        String pkg = ArchitectureTestSource.basePackage(model);
        if (pkg == null) return;
        if (contract == null) contract = new ContractTestSource(runModels, contractServed, contractExported);
        ContractTestSource.Settings s = new ContractTestSource.Settings();
        s.kotlin = kotlin;
        s.boot4 = RulesConfig.springBootMajor() >= 4;
        s.mongo = persistence() == RulesConfig.Persistence.MONGO;
        s.mybatis = persistence() == RulesConfig.Persistence.MYBATIS;
        s.readRuleSets(this::selects);
        s.application = applicationFor(pkg);
        // The project's support class, as it is on disk: where it makes the callers itself (newSignInRow),
        // they are signed in through the generated sign-in. The generated class never declares that member,
        // so the merge keeps it or the file as it is - what is read here is what the merge leaves.
        String supportName = ContractTestSource.supportClassName(domain.className(), specs);
        ArtifactTarget supportFile = kotlin
                ? ArtifactTarget.of("kotlin", "src/test/kotlin", "kt", pkg, supportName, true)
                : ArtifactTarget.of("java", "src/test/java", "java", pkg, supportName, true);
        // The same for the rows of an entity it makes its way, new<Entity>Row() (issue 358).
        s.supportText = readText(new File(rootFor(supportFile) + "/" + supportFile.relativePath()));
        s.signInRowWritten = ContractTestSource.writesSignInRow(s.supportText, kotlin);
        String support = null;
        ContractTestSource.Source supportSource = null;
        ArtifactTarget supportOut = null;
        boolean copied = false;
        for (ContractTestSource.Source src : contract.domain(model, domain.className(), specs, pkg, s)) {
            ArtifactTarget out = kotlin
                    ? ArtifactTarget.of("kotlin", "src/test/kotlin", "kt", pkg, src.className, true)
                    : ArtifactTarget.of("java", "src/test/java", "java", pkg, src.className, true);
            String label = String.format("    %-12s %s", "contract", out.relativePath());
            if (src.support) {
                write(label, out, src.text);
                // What the merge left: the developer's support class may be kept without what this run added.
                File file = new File(rootFor(out) + "/" + out.relativePath());
                support = readText(file);
                supportSource = src;
                supportOut = out;
                continue;
            }
            String text = src.text;
            String missing = support == null ? null : ContractTestSource.lacking(support, text, kotlin);
            if (missing != null) {
                // The build never breaks: tests that would call what the support class lacks are not written.
                File copy = new File(
                        rootFor(supportOut),
                        "build/elasticore/contract/" + supportOut.fileName() + "." + supportOut.extension());
                if (!copied) copied = writeCopy(copy, supportSource.text);
                // The class with fewer tests: the first whose members the kept class has.
                ContractTestSource.Fallback chosen = null;
                for (ContractTestSource.Fallback f : src.fallbacks) {
                    if (f.text.isEmpty()) break;
                    if (ContractTestSource.lacking(support, f.text, kotlin) == null) {
                        chosen = f;
                        break;
                    }
                }
                String why = String.format(
                        "%s: %s has no %s - add the members from %s, the version this run generated; ",
                        domain.className(),
                        supportSource.className,
                        missing,
                        "build/elasticore/contract/" + supportOut.fileName() + "." + supportOut.extension());
                if (chosen != null) {
                    contract.notWritten(src.tests - chosen.tests, why + chosen.omitted + " are not written");
                    text = chosen.text;
                } else {
                    contract.notWritten(src.tests, why + "its contract tests are not written");
                    System.out.println(label + "  SKIP(" + supportSource.className + " has no " + missing + ")");
                    continue;
                }
            }
            write(label, out, text);
        }
    }

    /** The generated version of a file kept as the developer's, beside the build: what they take members over from. */
    private static boolean writeCopy(File file, String text) {
        try {
            java.nio.file.Files.createDirectories(file.getParentFile().toPath());
            java.nio.file.Files.write(file.toPath(), text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return true;
        } catch (java.io.IOException unwritable) {
            return false;
        }
    }

    /**
     * The application class the contract tests start, when Spring's own search
     * - up the packages from the test's - would not find one: the project's
     * one @SpringBootApplication (src/main first). Null when the search finds
     * it, or when there is no single one to name - then the support class is
     * where the project names it.
     */
    private String applicationFor(String pkg) {
        java.util.List<String> main = new ArrayList<String>();
        java.util.List<String> test = new ArrayList<String>();
        java.util.regex.Pattern declared =
                java.util.regex.Pattern.compile("@SpringBootApplication\\b[\\s\\S]*?\\bclass\\s+(\\w+)");
        for (Map.Entry<File, String> src : projectSources().entrySet()) {
            if (!src.getValue().contains("@SpringBootApplication")) continue;
            String text = src.getValue().replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("(?m)//.*$", "");
            String owner = declaredPackage(text);
            java.util.regex.Matcher m = declared.matcher(text);
            while (m.find()) {
                // Spring finds one in the test's package or above it.
                if (owner.isEmpty() || pkg.equals(owner) || pkg.startsWith(owner + ".")) return null;
                String fqcn = owner + "." + m.group(1);
                if (src.getKey().getPath().replace('\\', '/').contains("/src/main/")) main.add(fqcn);
                else test.add(fqcn);
            }
        }
        if (main.size() == 1) return main.get(0);
        if (main.isEmpty() && test.size() == 1) return test.get(0);
        return null;
    }

    /** The packages the project's main sources (src/main) declare - what its own code adds among them. */
    private java.util.Set<String> mainSourcePackages() {
        java.util.Set<String> packages = new java.util.TreeSet<String>();
        for (Map.Entry<File, String> src : projectSources().entrySet()) {
            String path = src.getKey().getPath().replace('\\', '/');
            if (!path.contains("/src/main/")) continue;
            String pkg = declaredPackage(src.getValue());
            if (!pkg.isEmpty()) packages.add(pkg);
        }
        return packages;
    }

    /** A source's package as the JVM names it: a Kotlin keyword written `in` is in. */
    static String declaredPackage(String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^\\s*package\\s+([\\w.`]+)")
                .matcher(text);
        return m.find() ? m.group(1).replace("`", "") : "";
    }


    /**
     * The domain's mapper, in 2.x emission order: the forward mappings follow
     * the entity models' order, the reverse ones the DTO models', and the
     * toSpec sections close the file. Sections are separated by an indented
     * blank line on either side: one before the first, two between neighbors,
     * none after the last.
     *
     * Both languages call this: the per-field lines were written through the
     * seam, so the collected sections are the same either way.
     */
    private void assembleMapper(io.elasticore.base.model.pub.rules.DomainSpec domain,
                                ECoreModel model) {
        List<String> ordered = new ArrayList<String>();
        ModelComponentItems<Entity> order = model.getEntityModels().getItems();
        for (int i = 0; i < order.size(); i++) {
            String entityName = order.get(i).getIdentity().getName();
            for (String[] section : mapperForwardSections) {
                if (section[0].equals(entityName)) ordered.add(section[1]);
            }
        }
        ordered.addAll(mapperReverseSections);
        ordered.addAll(mapperSpecSections);
        for (int i = 0; i < ordered.size(); i++) {
            String lead = i == 0 ? "    \n" : "    \n    \n";
            String tail = i == ordered.size() - 1 ? "    " : "";
            domain.mapperSection(lead + ordered.get(i) + tail);
        }
        for (String ns : mapperNamespaces) {
            domain.mapperImport(ns);
        }
        mapperNamespaces.clear();
        mapperOrdinals.clear();
        mapperForwardSections.clear();
        mapperReverseSections.clear();
        mapperSpecSections.clear();
        emitDomain(domain, "mapper",
                target(model.getNamespace("dto"),
                        String.format("%sMapper", domain.className())),
                "jpa-mapper-file");
    }

    /** The domain-level artifacts the kt bundle covers so far. */
    private void generateKotlinDomainArtifacts(String domainDirName, ECoreModel model,
                                               List<EntitySpec> specs) {
        if (specs.isEmpty()) return;
        io.elasticore.base.model.pub.rules.DomainSpec domain =
                SpecFactory.fromDomain(domainDirName, model, specs);
        // Q is the JPA Criteria's metadata; a MongoDB domain has its repositories instead, a MyBatis one its
        // mappers (issue 411) - where it writes its XML and schema looked at as the Java run does.
        if (persistence() == RulesConfig.Persistence.MONGO) {
            emitMongoRepositories(specs);
        } else if (persistence() == RulesConfig.Persistence.MYBATIS) {
            markMyBatisResourceDirs(model);
            emitMyBatisMappers(domain, model, specs);
        } else {
            emitDomain(domain, "Q", target(queryPackage(model), "Q"), "jpa-q-kt");
        }
        assembleMapper(domain, model);
        emitDomain(domain, "repositoryHelper",
                target(model.getNamespace("repository"),
                        String.format("%sRepositoryHelper", domain.className())),
                "jpa-repository-helper");
        emitContributedDomain(domain, model);
        emitArchitectureTest(domain, model);
        emitContractTests(domain, model, specs);
    }

    /**
     * The types a DTO names but no entity declares: the JsonView markers and
     * the sort/page interfaces a search DTO implements. Language-neutral -
     * the rules only gate and set the package, and the bodies come from the
     * template set - so both languages emit them the same way.
     */
    private void generateSupportTypes(String domainDirName, ECoreModel model,
                                      List<EntitySpec> specs) {
        if (specs.isEmpty()) return;
        io.elasticore.base.model.pub.rules.DomainSpec domain =
                SpecFactory.fromDomain(domainDirName, model, specs);
        emitDomain(domain, "views",
                target(model.getNamespace("dto"), "Views"), "jpa-views");
        emitDomain(domain, "pageableObject",
                target(model.getNamespace("dto"), "PageableObject"),
                "jpa-support-types");
        emitDomain(domain, "sortableObject",
                target(model.getNamespace("dto"), "SortableObject"),
                "jpa-support-types");
    }

    private void emitEnum(io.elasticore.base.model.pub.rules.EnumSpec spec,
                          String name, ArtifactTarget out) {
        String label = String.format("    %-12s %s", "enum", out.relativePath());
        try {
            SourceCode code = engine(typescript ? "jpa-enum-ts"
                    : kotlin ? "jpa-enum-kt" : "jpa-enum").run(spec, "enum");
            if (!code.isMake()) {
                skipped++;
                System.out.println(label + "  SKIP(dontMake)");
                return;
            }
            String rendered = code.render();
            if (xmlMapping()) {
                // The enum's database converter is persistence, so it moves out.
                String[] split = OrmMapping.splitEnumConverter(rendered, name,
                        out.packageName() + "." + name, persistencePackage(), kotlin);
                if (split != null) {
                    rendered = split[0];
                    ArtifactTarget conv = target(persistencePackage(), name + "Converter");
                    write(String.format("    %-12s %s", "converter", conv.relativePath()), conv, split[1]);
                    orm(out).converterMoved(out.packageName() + "." + name,
                            persistencePackage() + "." + name + "Converter");
                }
            }
            write(label, out, rendered);
        } catch (RuntimeException e) {
            failed(label, out, e);
        }
    }

    private void emitDomain(io.elasticore.base.model.pub.rules.DomainSpec spec, String target,
                            ArtifactTarget out, String... ruleSets) {
        String label = String.format("    %-12s %s", target, out.relativePath());
        try {
            SourceCode code = engine(ruleSets)
                    .artifactName(out.fileName())
                    .packageName(out.packageName())
                    .run(spec, target);
            if (!code.isMake()) {
                skipped++;
                System.out.println(label + "  SKIP(dontMake)");
                return;
            }
            write(label, out, code.render());
        } catch (RuntimeException e) {
            failed(label, out, e);
        }
    }

    /**
     * An engine carrying the configured selection plus the rule sets this
     * artifact requires, so a project-level choice cannot silently disable
     * the artifact being generated.
     */
    private RuleEngine engine(String... ruleSets) {
        RuleEngine engine = RulesConfig.engineFor(RuleCatalog.standard(),
                        withAddedRules(configuredRules()), domainConfig("publisher.suppress"),
                        defaultBundle())
                .templateSet(typescript ? SourceCode.TemplateSet.TYPESCRIPT
                        : kotlin ? SourceCode.TemplateSet.KOTLIN
                        : v3 ? SourceCode.TemplateSet.V3 : SourceCode.TemplateSet.COMPATIBLE);
        for (String rs : ruleSets) {
            for (io.elasticore.base.model.pub.rules.CodeRules r
                    : RuleCatalog.standard().rulesOf(rs)) {
                engine.register(r);
            }
        }
        return engine;
    }

    /**
     * The rule selection this run should use, which is not always the one
     * env.yml states.
     *
     * publisher.rules names the rules the server is built from, and Java and
     * Kotlin are both the server - so a Kotlin run honours it, which is how
     * [jpa-springboot-kt, ddd-aggregate] works. TypeScript is a different
     * program with a different set of artifacts, and a server-side selection
     * says nothing about it: naming the Kotlin bundle there would generate
     * Kotlin rules into .ts files, which is what this stops.
     *
     * A project that wants to choose for TypeScript says so under its own
     * key, publisher.rules.ts.
     */
    /**
     * The bundle a run falls back to when a domain names no rules of its own.
     *
     * An architecture declared by the build wins over the language switches,
     * because it says more: the switches only distinguish Java from Kotlin,
     * while the declaration also says whether this project is a domain model.
     * Nothing declared leaves the old answer exactly where it was.
     */
    private String defaultBundle() {
        return defaultBundle(typescript);
    }

    private String defaultBundle(boolean typescript) {
        // Layered Java follows the mode the run settled on: the 2.x bundle
        // when the project keeps 2.x's code, the v3 one otherwise. A bundle
        // and a mode that disagree - the 2.x bundle on the v3 skeletons, or
        // the reverse - is the exact bug class bundleFor exists to eliminate.
        if (!v3 && !kotlin && !typescript) return RulesConfig.DEFAULT_BUNDLE;
        RulesConfig.Architecture architecture = RulesConfig.declaredArchitecture();
        if (architecture == null) architecture = RulesConfig.Architecture.LAYERED;
        RulesConfig.Language language = typescript ? RulesConfig.Language.TYPESCRIPT
                : kotlin ? RulesConfig.Language.KOTLIN
                : RulesConfig.Language.JAVA;
        try {
            return RulesConfig.bundleFor(architecture, language, persistence());
        } catch (IllegalArgumentException noSuchServer) {
            // Asked by a TypeScript run for a server the server's own run
            // refuses (a hexagon over MyBatis): that run says so; the client
            // is shaped as the JPA server would be.
            return RulesConfig.bundleFor(architecture, language);
        }
    }

    /**
     * Where the domain being generated keeps its data, from its mode. Every
     * domain reaching generation writes JPA (generateAll refuses the rest),
     * so this names the axis the bundle is chosen on rather than changing
     * the choice.
     */
    private RulesConfig.Persistence persistence() {
        return currentModel == null ? RulesConfig.Persistence.JPA
                : RulesConfig.persistenceOfMode(currentModel.getConfig("mode", "jpa"));
    }

    /**
     * What the server of this project selects: the choice a Java or Kotlin
     * run of the same build makes.
     *
     * A TypeScript run asks this rather than its own selection when it
     * decides the model's shape. The client describes the JSON the server
     * sends, and the server sends what its own rules made of the model - a
     * reference by its id, a value object inline. Asked of ts-model instead,
     * the answer was always no, and the client described a 2.x server: an
     * order with no customerId, no delivery address and no card.
     */
    private java.util.List<String> serverRules() {
        java.util.List<String> declared = kotlin ? domainConfig("publisher.rules.kt") : null;
        if (declared == null) declared = domainConfig("publisher.rules");
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (declared != null) {
            out.addAll(declared);
        } else {
            String prop = System.getProperty(RulesConfig.PROP_RULES);
            if (prop != null && !prop.trim().isEmpty()) {
                out.addAll(RulesConfig.configuredList(prop));
            } else {
                out.add(defaultBundle(false));
            }
        }
        for (String name : RulesConfig.addedRules()) {
            if (!out.contains(name)) out.add(name);
        }
        return out;
    }

    /**
     * Whether the server of this project renders the clean (v3 or Kotlin)
     * skeletons rather than the 2.x-compatible ones: the mode its own run
     * would take - a v3 switch or architecture, Kotlin, or a rule it names
     * that exists only there.
     */
    private boolean serverIsClean() {
        if (v3 || kotlin) return true;
        // What the server's own last run took: a -Pv3 given to elcore3 alone.
        if ("clean".equals(readText(serverMode(domainRoot != null ? domainRoot : projectRoot)))) return true;
        for (String name : serverRules()) {
            if (needsV3(name) || name.trim().endsWith("-kt")) return true;
        }
        return false;
    }

    /**
     * Whether the rules that shape the model - the server's, for a client - name a domain-model rule set
     * (ddd-*, hex-*), by itself or through a bundle: such a selection is not a plain layered one.
     */
    boolean composesDomainModel() {
        RuleCatalog catalog = RuleCatalog.standard();
        for (String name : typescript ? serverRules() : contributingRules()) {
            for (String set : catalog.setNamesOf(name.trim())) {
                if (set.startsWith("ddd-") || set.startsWith("hex-")) return true;
            }
        }
        return false;
    }

    /** Whether the rules that shape the model - the server's, for a client - include one of this kind. */
    private boolean shapes(Class<?> kind) {
        if (!typescript) return selects(kind);
        for (String name : serverRules()) {
            try {
                for (io.elasticore.base.model.pub.rules.CodeRules rs : RuleCatalog.standard().rulesOf(name)) {
                    if (kind.isInstance(rs)) return true;
                }
            } catch (IllegalArgumentException notOnThisClasspath) {
                // A project's own rule set is the server's business; it does not shape the client.
            }
        }
        return false;
    }

    /**
     * The rule selection contributed artifacts are asked for.
     *
     * The same one the engine resolves, which configuredRules() alone is not:
     * that answers null when a domain declares nothing, and a null meant
     * emitContributed returned without asking anybody. A project relying on
     * the default bundle therefore got no contributed artifact at all, and
     * silently - the run said nothing because nothing had been asked to
     * decline. It stayed invisible only because the bundles that had
     * contributors were also the ones every sample names explicitly.
     */
    private java.util.List<String> contributingRules() {
        java.util.List<String> declared = configuredRules();
        java.util.List<String> selected = declared != null ? declared
                : java.util.Collections.singletonList(defaultBundle());
        return withAddedRules(selected);
    }

    /**
     * The selection plus the rule sets the project adds (the plugin's rules
     * list). Null stays null when nothing is added, so the engine still falls
     * through to the project property and the default bundle as before.
     * TypeScript is another program and takes none of them: a server rule
     * set would write JVM code into .ts files.
     */
    private java.util.List<String> withAddedRules(java.util.List<String> selected) {
        java.util.List<String> added = RulesConfig.addedRules();
        if (added.isEmpty() || typescript) return selected;
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (selected != null) {
            out.addAll(selected);
        } else {
            String prop = System.getProperty(RulesConfig.PROP_RULES);
            if (prop != null && !prop.trim().isEmpty()) {
                out.addAll(RulesConfig.configuredList(prop));
            } else {
                out.add(defaultBundle());
            }
        }
        for (String name : added) {
            if (!out.contains(name)) out.add(name);
        }
        return out;
    }

    private java.util.List<String> configuredRules() {
        String key = typescript ? "publisher.rules.ts"
                : kotlin ? "publisher.rules.kt" : null;

        if (key != null) {
            java.util.List<String> declared = domainConfig(key);
            if (declared != null) return declared;
        }
        return typescript ? null : domainConfig("publisher.rules");
    }

    /**
     * -PlistRules: the rules this domain's selection runs, by artifact and in
     * the order they run, instead of generating. The ids are what
     * publisher.suppress takes, and the orders are where a project's own rule
     * has to sit to come before or after one.
     */
    private void listRules(String domainDirName) {
        java.util.List<String> names = contributingRules();
        java.util.List<String> off = RulesConfig.resolveSuppress(domainConfig("publisher.suppress"));
        System.out.println("[rules] " + domainDirName + ": " + String.join(" + ", names)
                + (off.isEmpty() ? "" : "   (suppressed: " + String.join(", ", off) + ")"));
        // The listing ends before the warnings are shown: an unread key is said with it.
        String unread = RulesConfig.unreadRulesKeys(currentModel);
        if (unread != null) System.out.println("  " + unread);
        // With blueprint/env.yml, the settings the domain runs with, the inherited ones marked.
        for (String line : io.elasticore.base.model.loader.RootEnv.listing(domainDir)) System.out.println(line);
        java.util.Map<String, java.util.List<String[]>> byTarget = new java.util.TreeMap<String, java.util.List<String[]>>();
        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (String name : names) {
            for (io.elasticore.base.model.pub.rules.CodeRules rs : RuleCatalog.standard().rulesOf(name)) {
                for (java.lang.reflect.Method m : rs.getClass().getDeclaredMethods()) {
                    io.elasticore.base.model.pub.rules.Rule r = m.getAnnotation(io.elasticore.base.model.pub.rules.Rule.class);
                    if (r == null || !seen.add(r.target() + "/" + r.value() + "/" + rs.getClass().getName())) continue;
                    Class<?>[] params = m.getParameterTypes();
                    // A rule taking a domain, an enum or a port runs once, by order alone.
                    String when = params.length == 0 ? "?"
                            : params.length == 2 ? "field"
                            : params[0] != EntitySpec.class ? "once"
                            : r.phase() == io.elasticore.base.model.pub.rules.Rule.Phase.TAIL ? "tail" : "head";
                    java.util.List<String[]> rows = byTarget.get(r.target());
                    if (rows == null) byTarget.put(r.target(), rows = new java.util.ArrayList<String[]>());
                    rows.add(new String[]{String.format("%5d", r.order()), when, r.value(),
                            rs.getClass().getSimpleName(), off.contains(r.value()) ? "  (suppressed)" : "",
                            String.valueOf(seen.size()),
                            rs.getClass().getName().startsWith("io.elasticore.") ? "0" : "1"});
                }
            }
        }
        for (java.util.Map.Entry<String, java.util.List<String[]>> t : byTarget.entrySet()) {
            java.util.List<String[]> rows = t.getValue();
            // The order they run in: head rules, then field rules, then tail
            // rules, each by order.
            java.util.Collections.sort(rows, new java.util.Comparator<String[]>() {
                public int compare(String[] a, String[] b) {
                    // head, field, tail as the engine runs them; whole-model
                    // rules are their own run and listed after them. Within a
                    // stage by order, then as registered - the engine's ties.
                    int pa = rank(a[1]), pb = rank(b[1]);
                    if (pa != pb) return pa - pb;
                    // The project's rules after ElastiCORE's in the same stage, as the engine runs them.
                    if (!a[6].equals(b[6])) return a[6].compareTo(b[6]);
                    int oa = Integer.parseInt(a[0].trim()), ob = Integer.parseInt(b[0].trim());
                    if (oa != ob) return oa < ob ? -1 : 1;
                    return Integer.parseInt(a[5]) - Integer.parseInt(b[5]);
                }

                private int rank(String when) {
                    return "head".equals(when) ? 0 : "field".equals(when) ? 1 : "tail".equals(when) ? 2 : 3;
                }
            });
            System.out.println("  " + t.getKey());
            for (String[] row : rows) {
                System.out.println(String.format("    %s %-5s %-36s %s%s", row[0], row[1], row[2], row[3], row[4]));
            }
        }
    }

    /** A rule selection this domain declares in its own env.yml, or null. */
    private java.util.List<String> domainConfig(String key) {
        java.util.List<String> named = RulesConfig.domainList(currentModel, key);
        // A MyBatis domain naming its architecture's bundle gets the MyBatis
        // one of it: mode says the persistence, the bundle the architecture.
        if (named != null
                && ("publisher.rules".equals(key) || (kotlin && "publisher.rules.kt".equals(key)))
                && persistence() == RulesConfig.Persistence.MYBATIS) {
            java.util.List<String> out = new ArrayList<String>();
            for (String rule : named) {
                String mybatis = RulesConfig.mybatisBundleOf(
                        rule, kotlin ? RulesConfig.Language.KOTLIN : RulesConfig.Language.JAVA);
                out.add(mybatis != null ? mybatis : rule);
            }
            return out;
        }
        if (named != null
                && ("publisher.rules".equals(key) || (kotlin && "publisher.rules.kt".equals(key)))
                && persistence() == RulesConfig.Persistence.MONGO) {
            java.util.List<String> out = new ArrayList<String>();
            for (String rule : named) {
                String mongo = RulesConfig.mongoBundleOf(
                        rule, kotlin ? RulesConfig.Language.KOTLIN : RulesConfig.Language.JAVA);
                out.add(mongo != null ? mongo : rule);
            }
            return out;
        }
        return named;
    }

    /**
     * Why a Kotlin build cannot generate a domain with the rules it names, or
     * null when it can: a set or bundle written in Java, under the key the
     * Kotlin run reads (publisher.rules.kt, else publisher.rules). Said with
     * the Kotlin name to write instead, where there is one.
     */
    static String javaRulesInKotlin(ECoreModel model) {
        String key = "publisher.rules.kt";
        java.util.List<String> named = RulesConfig.domainList(model, key);
        if (named == null) {
            key = "publisher.rules";
            named = RulesConfig.domainList(model, key);
        }
        String where = String.format("domain '%s' names", model.getInternalDomainName());
        if (named == null) {
            // The project's own list, which a domain that names none runs.
            key = RulesConfig.PROP_RULES;
            named = RulesConfig.configuredList(System.getProperty(key));
            where = "the build names";
        }
        RuleCatalog catalog = RuleCatalog.standard();
        String refusal = named == null ? null : javaRuleIn(catalog, named, where, key);
        // And the rule sets the build adds to every domain (the plugin's rules list).
        return refusal != null
                ? refusal
                : javaRuleIn(catalog, RulesConfig.addedRules(), "the build adds", RulesConfig.PROP_RULES_ADD);
    }

    /** The refusal for the first of the names that writes Java, or null. */
    private static String javaRuleIn(RuleCatalog catalog, java.util.List<String> names, String where, String key) {
        for (String rule : names) {
            String set = RulesConfig.javaOnlySetOf(catalog, rule);
            if (set == null) continue;
            String kotlin = RulesConfig.kotlinCounterpartOf(rule);
            return String.format(
                    "%s %s in %s, which writes Java%s, but the build's language is"
                            + " kotlin - %s, or leave %s out for the bundle the build's architecture names.",
                    where,
                    rule.trim(),
                    key,
                    set.equals(rule.trim()) ? "" : " (its set " + set + ")",
                    kotlin != null ? "name " + kotlin + " instead" : "take it out",
                    key);
        }
        return null;
    }

    /** What the root of a hierarchy cannot be generated as, said before its code is written. */
    private static void checkAbstractEntity(EntitySpec spec, String name) {
        String at = String.format("[elcore3] %s.%s: @abstract(entity) ", spec.domainClassName(), name);
        io.elasticore.base.model.pub.rules.FieldSpec key = spec.pkField();
        if (key == null) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail(at + "is the root of a hierarchy, and a root has the key"
                    + " - give it one, or use plain @abstract for a frame with no table");
            return;
        }
        // Every subclass is written with a table of its own. SINGLE_TABLE, which is also what
        // no strategy means, has none of them: the schema and the Ossie export would name tables that are not there.
        String inheritance = String.join(" ", spec.nativeEntityAnnotationLines());
        boolean perClass = inheritance.contains("TABLE_PER_CLASS");
        if (!perClass && !inheritance.contains("JOINED")) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail(at
                    + "needs @jpa:Inheritance(strategy = InheritanceType.TABLE_PER_CLASS) or JOINED: each subclass"
                    + " is written with a table of its own, which SINGLE_TABLE, the default, does not give it");
            return;
        }
        String generation = key.dslValue("sequence");
        if (perClass
                && key.hasDsl("sequence")
                && (generation == null || generation.isEmpty() || "IDENTITY".equalsIgnoreCase(generation.trim()))) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail(at
                    + "under TABLE_PER_CLASS cannot have an identity key, and @sequence means IDENTITY: Hibernate"
                    + " refuses it at startup. Write @sequence(SEQUENCE), or a key the application sets");
        }
    }

    /**
     * An entity of a MongoDB domain, in Java or Kotlin: the document, the
     * service and the controller. The repository waits for the search DTO's
     * conditions and is written with the domain (emitMongoRepositories).
     */
    private void generateMongoArtifacts(
            EntitySpec spec,
            ECoreModel model,
            String name,
            boolean exposed,
            boolean serviced,
            boolean repositoryOnly,
            boolean hasPk) {
        // What the MongoDB code does not write yet is refused, not written
        // so that it loses data quietly.
        java.util.List<String> unsupported = io.elasticore.base.model.pub.rules.mongo.MongoDocs.unsupported(spec);
        if (!unsupported.isEmpty() && !spec.hasMeta("embeddable") && !spec.isMappedSuperclass()) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                    "[elcore3] %s.%s: mode: mongo does not write %s yet - model it otherwise,"
                            + " or keep this domain on JPA",
                    spec.domainClassName(), name, String.join("; ", unsupported)));
            return;
        }
        // A member of an aggregate the domain rules bound is its root's to write, inside the
        // root's document (MyBatisSql.hasOwnService): no repository, service or API of its own.
        if (io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.aggregatesBound()
                && !io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.hasOwnService(name)) {
            serviced = false;
            exposed = false;
        }
        if (kotlin) {
            emit(
                    spec,
                    "entity",
                    target(model.getNamespace("entity"), entityClassName(spec)),
                    "jpa-entity",
                    "mongo-entity-file",
                    "jpa-entity-file-kt");
        } else {
            emit(
                    spec,
                    "entity",
                    target(model.getNamespace("entity"), entityClassName(spec)),
                    "jpa-entity",
                    "mongo-entity-file");
        }
        if ((serviced || repositoryOnly) && hasPk) {
            // The repository waits for the search DTO's conditions, which
            // the DTO pass reads: it is written with the domain.
            spec.config(
                    io.elasticore.base.model.pub.rules.mongo.MongoRepositoryRules.SERVICED_CONFIG,
                    String.valueOf(serviced));
            mongoStored.add(spec);
        }
        boolean coreOk = true;
        if (kotlin && serviced && hasPk && spec.testCode()) {
            // Said, not skipped quietly: Kotlin writes the test for JPA, whose skeleton it is.
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "[%s] testCode is not written for mode: mongo - no service test is generated for its entities;"
                            + " test the MongoDB service against a database (Testcontainers) instead.",
                    model.getInternalDomainName()));
        }
        if (serviced && hasPk) {
            coreOk = emitSucceeded(
                    spec,
                    "service",
                    target(model.getNamespace("service"), String.format("%sCoreService", name)),
                    "mongo-service-file");
            if (coreOk) {
                emit(
                        spec,
                        "service_extend",
                        target(model.getNamespace("service"), String.format("%sService", name)),
                        "spring-service-extend");
            }
        }
        if (exposed && hasPk && coreOk && controlPackage(model, spec) != null) {
            emit(
                    spec,
                    "control",
                    target(model.getNamespace("control"), String.format("%sController", name)),
                    "spring-controller");
            contractServed.add(ContractTestSource.key(model, name));
        }
    }

    /** The @expose entities of the domain being generated that got no controller: it names no namespace.control. */
    private final java.util.List<String> withoutControl = new ArrayList<String>();

    /**
     * The package an @expose entity's controller is written to, or null when
     * the domain names none - no namespace.control, and no namespace.base to
     * lay one out from (FileBasedModelLoader.withBaseLayout). 2.x writes no
     * controller then (ControlSrcPublisher), and a namespace key left out
     * generates nothing; written anyway, the class went to the default package,
     * where component scanning never finds it (issue 477). The entity is noted
     * for the warning the domain gets once (warnWithoutControl) - unless its
     * controller is declined anyway, as an aggregate member's is (ddd-controller).
     */
    private String controlPackage(ECoreModel model, EntitySpec spec) {
        String pkg = model.getNamespace("control");
        if (pkg == null && (spec.aggregateRoot() || !selectsNamed("DddAggregateRules"))) {
            withoutControl.add(spec.getName());
        }
        return pkg;
    }

    /** One warning per domain for the @expose entities that got no controller (controlPackage). */
    private void warnWithoutControl(ECoreModel model) {
        if (withoutControl.isEmpty()) return;
        String names = String.join(", ", withoutControl);
        boolean one = withoutControl.size() == 1;
        withoutControl.clear();
        io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                "[%s] %s %s @expose but namespace.control is not set - no controller is generated",
                model.getInternalDomainName(), names, one ? "is" : "are"));
    }

    private void generateEntityArtifacts(Entity entity, EntitySpec spec, ECoreModel model) {
        String name = entity.getIdentity().getName();
        boolean exposed = entity.getMetaInfo().hasMetaAnnotation("expose");
        boolean serviced = exposed || entity.getMetaInfo().hasMetaAnnotation("service");
        boolean hasPk = spec.pkField() != null;
        // @repository: the repository and the helper's getter, no service and no API -
        // an entity code of the developer's reads and writes, as every keyed entity was in 2.x.
        boolean repositoryOnly = !serviced && entity.getMetaInfo().hasMetaAnnotation("repository");

        System.out.println("  " + name);

        if ((v3 || kotlin) && !typescript) readBehaviorOverrides(spec, model);
        if ((v3 || kotlin) && !typescript && spec.isAbstractEntity()) checkAbstractEntity(spec, name);
        // An @table that starts with the prefix gets it twice, as 2.x named it - right for a 2.x
        // database, a slip for one made to the name written. Only the database knows which, so the
        // build says nothing; the migration check lists the table it maps to, once.
        if ((v3 || kotlin) && !typescript && preview != null) {
            String twice = io.elasticore.base.model.pub.rules.base.EntityChecks.prefixTwice(spec);
            if (twice != null) preview.note(twice);
        }
        if ((v3 || kotlin) && !typescript && persistence() == RulesConfig.Persistence.JPA) {
            if (exposed) {
                String problem = io.elasticore.base.model.pub.rules.base.EntityChecks.relationInExposedKey(spec);
                if (problem != null) io.elasticore.base.model.pub.rules.ModelCheck.fail(problem);
            }
            String reserved = io.elasticore.base.model.pub.rules.base.EntityChecks.reservedNames(spec);
            if (reserved != null) io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(reserved);
        }
        if ((v3 || kotlin) && !typescript && serviced && !hasPk) {
            String root = spec.abstractEntityAbove();
            if (root != null) {
                io.elasticore.base.util.ConsoleLog.storeLog(
                        "DSL_WARN",
                        String.format(
                                "[%s] @%s gives a subclass of the @abstract(entity) %s no repository, service or controller:"
                                        + " its key is %s's, and its rows are served through %s.",
                                name, exposed ? "expose" : "service", root, root, root));
            }
        }

        // @expose(methods="...") and the @restExclude it replaces, said once per
        // entity by the server's run - the client's run reads the same DSL.
        if ((v3 || kotlin) && !typescript && exposed) {
            for (String problem : io.elasticore.base.model.pub.rules.base.ControllerBaseRules.exposeProblems(spec)) {
                io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", problem);
            }
        }

        // Over MyBatis the artifacts a rule set contributes - the repository
        // adapter writing the aggregate's members - read the related entities.
        // A MyBatis and a MongoDB domain in Kotlin too.
        if (!typescript
                && (v3 || kotlin)
                && (persistence() == RulesConfig.Persistence.MYBATIS
                        || persistence() == RulesConfig.Persistence.MONGO)) {
            relateMyBatisEarly(spec);
        }

        // What the configured rule sets bring of their own, before the
        // built-in list. The built-ins are what every project gets; these
        // exist only where a selection declared them, so a project that
        // configures nothing reaches this loop zero times and its output
        // is untouched.
        emitContributed(spec, model);

        // Kotlin covers the entity and, through generateDtos, the DTOs. The
        // service, repository, controller and mapper are not in the kt bundle
        // yet - their rules still write Java signatures - so they are left
        // unwritten rather than emitted in the wrong language.
        if (typescript) {
            // The client for what the controller exposes. Only an entity the
            // DSL exposed has endpoints to call - and only where the server
            // writes its controller: a domain with no namespace.control has none.
            if (exposed && hasPk && model.getNamespace("control") != null) {
                emit(spec, "api", target("", String.format("%sApi", name)), "ts-api");
            }
            // The shape of a value object the server's DTOs carry inline.
            if (entity.getMetaInfo().hasMetaAnnotation("embeddable") && SpecFactory.valueObjectsInDto()) {
                emit(spec, "valueObject", target("", name), "jpa-dto-file-ts");
            }
            return;
        }

        // The files written once are written from what the core service is.
        // Written while it failed, they keep a constructor for a service that
        // was never generated, and are the developer's from then on - so they
        // wait for a run in which it succeeds.
        boolean coreOk = true;

        if ((v3 || kotlin) && persistence() == RulesConfig.Persistence.MONGO) {
            generateMongoArtifacts(spec, model, name, exposed, serviced, repositoryOnly, hasPk);
            return;
        }

        if ((v3 || kotlin) && persistence() == RulesConfig.Persistence.MYBATIS) {
            generateMyBatisArtifacts(spec, model, name, exposed, serviced, repositoryOnly, hasPk);
            return;
        }

        if (kotlin) {
            emit(spec, "entity",
                    target(model.getNamespace("entity"), entityClassName(spec)),
                    "jpa-entity", "jpa-entity-annotations", "jpa-entity-file-kt");
            if (repositoryOnly && hasPk) {
                emit(
                        spec,
                        "repository",
                        target(model.getNamespace("repository"), String.format("%sRepository", name)),
                        "jpa-repository",
                        "jpa-repository-file-v3");
            }
            if (serviced && hasPk) {
                emit(spec, "repository",
                        target(model.getNamespace("repository"),
                                String.format("%sRepository", name)),
                        "jpa-repository", "jpa-repository-file-v3");
                coreOk = emitSucceeded(spec, "service",
                        target(model.getNamespace("service"),
                                String.format("%sCoreService", name)),
                        "jpa-service-file");
                if (coreOk) emit(spec, "service_extend",
                        target(model.getNamespace("service"),
                                String.format("%sService", name)),
                        "spring-service-extend");
            }
            if (exposed && hasPk && coreOk && controlPackage(model, spec) != null) {
                emit(spec, "control",
                        target(model.getNamespace("control"),
                                String.format("%sController", name)),
                        "spring-controller");
                contractServed.add(ContractTestSource.key(model, name));
            }
            // The generated test sits in the test tree, in the language it
            // exercises. Only a domain that asks for it in env.yml gets one.
            if (serviced && hasPk && coreOk && spec.testCode()) {
                emit(spec, "service_test",
                        ArtifactTarget.of("kotlin", "src/test/kotlin", "kt",
                                model.getNamespace("service"),
                                String.format("%sServiceTest", name), true),
                        "spring-service-test");
            }
            if (spec.pkCount() > 1) {
                // The class the entity's @IdClass names; Java gets it from
                // emitIdentity, in the Kotlin form here.
                emit(spec, "identity",
                        target(model.getNamespace("entity"),
                                String.format("%sIdentity", name)),
                        "jpa-entity", "jpa-identity-kt");
            }
            return;
        }

        if (v3) {
            emit(
                    spec,
                    "entity",
                    ArtifactTarget.java(model.getNamespace("entity"), entityClassName(spec)),
                    "jpa-entity",
                    "jpa-entity-file");
            emitIdentity(spec, model);

            if (repositoryOnly && hasPk) {
                emit(
                        spec,
                        "repository",
                        ArtifactTarget.java(model.getNamespace("repository"), String.format("%sRepository", name)),
                        "jpa-repository",
                        "jpa-repository-file-v3");
            }
            if (serviced && hasPk) {
                coreOk = emitSucceeded(
                        spec,
                        "service",
                        ArtifactTarget.java(model.getNamespace("service"), String.format("%sCoreService", name)),
                        "jpa-service-file");
                emit(
                        spec,
                        "repository",
                        ArtifactTarget.java(model.getNamespace("repository"), String.format("%sRepository", name)),
                        "jpa-repository",
                        "jpa-repository-file-v3");
                if (coreOk)
                    emit(
                            spec,
                            "service_extend",
                            ArtifactTarget.java(model.getNamespace("service"), String.format("%sService", name)),
                            "spring-service-extend");
            }
            if (exposed && hasPk && coreOk && controlPackage(model, spec) != null) {
                emit(
                        spec,
                        "control",
                        ArtifactTarget.java(model.getNamespace("control"), String.format("%sController", name)),
                        "spring-controller");
                contractServed.add(ContractTestSource.key(model, name));
            }
            return;
        }
        // 2.x finds the key of a child without one of its own in its parent
        // (Entity.getPkField) - an @extend child, or a @rollup child of its target -
        // and writes such a child a repository and serves it by that key (issue 475).
        // The 3.0 code writes none above; serving the child by its inherited key
        // comes in a change of its own.
        generateCompatibleArtifacts(
                spec, entity, model, name, !spec.pkFieldsOrInherited().isEmpty());
    }

    /**
     * A MyBatis domain's entity, service and controller, in Java or Kotlin
     * (issue 411); the mappers and their XML wait for the search DTO's
     * conditions and are written with the domain (emitMyBatisMappers).
     */
    private void generateMyBatisArtifacts(
            EntitySpec spec,
            ECoreModel model,
            String name,
            boolean exposed,
            boolean serviced,
            boolean repositoryOnly,
            boolean hasPk) {
        boolean coreOk = true;
            // What the MyBatis code does not write yet is refused, not written
            // so that it loses data quietly.
            relateMyBatisEarly(spec);
            java.util.List<String> unsupported =
                    io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.unsupported(spec);
            if (!unsupported.isEmpty() && !spec.hasMeta("embeddable") && !spec.isMappedSuperclass()) {
                io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                        "[elcore3] %s.%s: mode: mybatis does not write %s yet - model it otherwise,"
                                + " or keep this domain on JPA", spec.domainClassName(), name,
                        String.join("; ", unsupported)));
                return;
            }
        // A root the domain rules split (OrderBase + Order) is written as its base.
        if (kotlin) {
            emit(
                    spec,
                    "entity",
                    target(model.getNamespace("entity"), entityClassName(spec)),
                    "jpa-entity",
                    "mybatis-entity-file",
                    "jpa-entity-file-kt");
        } else {
            emit(
                    spec,
                    "entity",
                    ArtifactTarget.java(model.getNamespace("entity"), entityClassName(spec)),
                    "jpa-entity",
                    "mybatis-entity-file");
        }
        if (kotlin && serviced && hasPk && spec.testCode()) {
            // Said, not skipped quietly: Kotlin writes the test for JPA, whose skeleton it is.
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "[%s] testCode is not written for mode: mybatis - no service test is generated for its"
                            + " entities; test the MyBatis service against a database instead.",
                    model.getInternalDomainName()));
        }
            if (repositoryOnly) {
                io.elasticore.base.util.ConsoleLog.storeLog(
                        "DSL_WARN",
                        String.format(
                                "[%s] @repository is not written under mode: mybatis yet - no mapper is generated for it;"
                                        + " give it @service, or write a mapper of your own",
                                name));
            }
            // A member of a bound aggregate is its root's to write (hasOwnService).
            serviced = serviced && io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.hasOwnService(name);
            exposed = exposed && serviced;
            if (serviced && hasPk) {
            coreOk = emitSucceeded(
                    spec,
                    "service",
                    target(model.getNamespace("service"), String.format("%sCoreService", name)),
                    "mybatis-service-file");
                // The mapper and its XML wait for the search DTO's conditions,
                // which the DTO pass reads: they are written with the domain.
                mybatisMapped.add(spec);
            if (coreOk)
                emit(
                        spec,
                        "service_extend",
                        target(model.getNamespace("service"), String.format("%sService", name)),
                        "spring-service-extend");
            }
        if (exposed && hasPk && coreOk && controlPackage(model, spec) != null) {
            emit(
                    spec,
                    "control",
                    target(model.getNamespace("control"), String.format("%sController", name)),
                    "spring-controller");
            contractServed.add(ContractTestSource.key(model, name));
        }
    }

    /** The code 2.x generates for an entity: the compatibility mode's artifacts. */
    private void generateCompatibleArtifacts(
            EntitySpec spec, Entity entity, ECoreModel model, String name, boolean hasPk) {
        // Compatibility mode: the artifacts whose whole file the rules render.
        // The entity renders through the compat file rules of the configured
        // selection (jpa-entity / jpa-entity-class / jpa-entity-file-compat).
        emit(spec, "entity", ArtifactTarget.java(model.getNamespace("entity"), name));
        emitIdentity(spec, model);

        // Whether 2.x writes the service pair, and with which DTOs: the ones
        // declared @template / @searchable of the entity, whatever they are
        // called (ServiceSrcPublisher.publish).
        String[] dtoPair = compatDtoPair(entity, model);
        if (dtoPair != null) {
            spec.config(COMPAT_SERVICE_DTO, dtoPair[0]);
            spec.config(COMPAT_SERVICE_SRCH_DTO, dtoPair[1]);
        }
        boolean servicePair = dtoPair != null && compatWritesService(entity, model);

        // Every entity with a key has a repository in 2.x: the loader gives
        // each one a repository model whether repository.yml names it or not.
        if (hasPk) {
            emit(spec, "repository",
                    ArtifactTarget.java(model.getNamespace("repository"),
                            String.format("%sRepository", name)),
                    "jpa-repository");
        }
        // The CoreService in its 2.x form ("jpa-service-compat"), not the v3
        // one "jpa-service-file" writes - a different artifact.
        if (servicePair) {
            emit(spec, "service",
                    ArtifactTarget.java(model.getNamespace("service"),
                            String.format("%sCoreService", name)),
                    "jpa-service-compat");
            emit(spec, "service_extend",
                    ArtifactTarget.java(model.getNamespace("service"),
                            String.format("%sService", name)),
                    "spring-service-extend");

            // The service's test: a skeleton the developer takes over.
            // Maven convention puts it under src/test/java, and like the
            // service it is written once and never regenerated. Only a
            // domain that asks for it in env.yml gets one.
            if (spec.testCode()) emit(spec, "service_test",
                    ArtifactTarget.of("java", "src/test/java", "java",
                            model.getNamespace("service"),
                            String.format("%sServiceTest", name), true),
                    "spring-service-test");
        }
        // Not without namespace.control, as 2.x (ControlSrcPublisher): said nowhere, as there.
        if (dtoPair != null && compatWritesController(entity, model) && model.getNamespace("control") != null) {
            emit(spec, "control",
                    ArtifactTarget.java(model.getNamespace("control"),
                            String.format("%sController", name)),
                    "spring-controller");
        }
    }

    /** Where the compatible service rules find the DTOs 2.x chose for the entity. */
    public static final String COMPAT_SERVICE_DTO = "compat.service.dto";
    public static final String COMPAT_SERVICE_SRCH_DTO = "compat.service.srchdto";

    /**
     * The DTO and search DTO 2.x writes an entity's service and controller
     * with, or null when it writes neither (ServiceSrcPublisher.publish,
     * ControlSrcPublisher.publish): not for a @runtime entity or one without
     * a key; only with a DTO declared @template of the entity and one
     * declared @searchable of it, whatever they are called.
     */
    static String[] compatDtoPair(Entity entity, ECoreModel model) {
        io.elasticore.base.model.MetaInfo meta = entity.getMetaInfo();
        if (meta != null && meta.hasMetaAnnotation("runtime")) return null;
        if (entity.getPkField() == null) return null;

        io.elasticore.base.model.core.RelationshipManager relations =
                io.elasticore.base.model.core.RelationshipManager.getInstance(entity.getIdentity().getDomainId());
        String name = entity.getIdentity().getName();
        String dto = firstDto(relations.findByToNameAndType(name,
                io.elasticore.base.model.relation.RelationType.TEMPLATE), model);
        String srch = firstDto(relations.findByToNameAndType(name,
                io.elasticore.base.model.relation.RelationType.SEARCHABLE), model);
        return dto == null || srch == null ? null : new String[]{dto, srch};
    }

    /**
     * Not when @service(false) / @expose(false) says so, or when
     * defaultGeneration.service is false and the entity asked for neither.
     */
    static boolean compatWritesService(Entity entity, ECoreModel model) {
        io.elasticore.base.model.MetaInfo meta = entity.getMetaInfo();
        boolean asked = meta.hasMetaAnnotation("service") || meta.hasMetaAnnotation("expose");
        String isGen = meta.getInfoAnnotationValue("service");
        if (isGen == null) isGen = meta.getInfoAnnotationValue("expose");
        boolean defaultGen = !"false".equals(model.getConfig("defaultGeneration.service", "true"));
        return !("false".equals(isGen) || (!asked && !defaultGen));
    }

    /**
     * Not for a @service entity, which is used from other code rather than
     * over HTTP; not when @api(false) says so, or when defaultGeneration.api
     * is false and the entity did not ask with @api.
     */
    static boolean compatWritesController(Entity entity, ECoreModel model) {
        io.elasticore.base.model.MetaInfo meta = entity.getMetaInfo();
        if (meta.hasMetaAnnotation("service")) return false;
        boolean asked = meta.hasMetaAnnotation("api");
        String isGen = meta.getInfoAnnotationValue("api");
        boolean defaultGen = !"false".equals(model.getConfig("defaultGeneration.api", "true"));
        return !("false".equals(isGen) || (!asked && !defaultGen));
    }

    private static String firstDto(java.util.List<io.elasticore.base.model.relation.ModelRelationship> relations,
                                   ECoreModel model) {
        for (io.elasticore.base.model.relation.ModelRelationship r : relations) {
            String dtoName = r.getFromName();
            io.elasticore.base.model.dto.DataTransfer dto = model.getDataTransferModels() == null
                    ? null
                    : model.getDataTransferModels().findByName(dtoName);
            if (dto != null && !io.elasticore.base.model.dto.TemplateList.leavesOutTheKey(dto)) return dtoName;
        }
        return null;
    }

    /**
     * The class a composite key's @IdClass names. Without it a Java project
     * whose entity declares two @id fields did not compile: the entity named
     * a class nothing wrote.
     */
    private void emitIdentity(EntitySpec spec, ECoreModel model) {
        if (spec.pkCount() <= 1) return;
        emit(spec, "identity",
                ArtifactTarget.java(model.getNamespace("entity"),
                        String.format("%sIdentity", spec.getName())),
                "jpa-identity");
    }

    /**
     * The commands the developer's behavior class overrides, read from the
     * file on disk: a lifecycle command overridden there keeps its parameters
     * in the override, so the rules do not say they are dropped (issue 229).
     */
    private void readBehaviorOverrides(EntitySpec spec, ECoreModel model) {
        if (spec.getName().equals(entityClassName(spec))) return;
        ArtifactTarget out = target(model.getNamespace("entity"), spec.getName());
        File file = new File(rootFor(out) + "/" + out.relativePath());
        if (!file.isFile()) return;
        String source = readLf(file);
        if (source == null) return;
        java.util.Set<String> names = io.elasticore.base.model.pub.rules.BehaviorOverrides.in(source, kotlin);
        spec.config(io.elasticore.base.model.pub.rules.BehaviorOverrides.CONFIG, String.join(",", names));
    }

    /**
     * The class an entity's regenerated file is written as: its own name, or
     * its base when ddd-behavior splits it and the concrete class - the one
     * with the entity's name - is the developer's (DddBehaviorRules).
     */
    private String entityClassName(EntitySpec spec) {
        for (String name : contributingRules()) {
            for (io.elasticore.base.model.pub.rules.CodeRules rs : RuleCatalog.standard().rulesOf(name)) {
                if (!(rs instanceof io.elasticore.base.model.pub.rules.EntityClassNamer)) continue;
                String named = ((io.elasticore.base.model.pub.rules.EntityClassNamer) rs).entityClassName(spec);
                if (named != null) return named;
            }
        }
        return spec.getName();
    }

    /** Whether a rule set of this kind is in the current domain's selection. */
    private boolean selects(Class<?> kind) {
        for (String name : contributingRules()) {
            for (io.elasticore.base.model.pub.rules.CodeRules rs : RuleCatalog.standard().rulesOf(name)) {
                if (kind.isInstance(rs)) return true;
            }
        }
        return false;
    }

    /** Whether the model declares a DTO of the given name. */
    private static boolean hasDataTransfer(ECoreModel model, String name) {
        if (model.getDataTransferModels() == null) return false;
        return model.getDataTransferModels().getItems().findByName(name) != null;
    }

    /**
     * Renders one artifact and writes it when the file may be touched.
     * The template is resolved from the target name, so no template path
     * appears at the call site.
     */
    /** @return whether the artifact was written. */
    /**
     * The artifacts the configured rule sets declare beyond the built-in
     * list.
     *
     * The runner never learns their names: it asks each configured set what
     * it adds for this entity and emits the answers. Conditions live in the
     * set's own code - an empty answer is the artifact not applying - and
     * the rules that write the content are the set's own, found through the
     * same engine as everything else, so a contributed artifact is declined,
     * styled and ownership-checked exactly like a built-in one.
     */
    /**
     * The artifacts the configured rule sets declare for the domain itself.
     *
     * The same walk as the entity form, over the other interface. Neither
     * mentions a rule set: the runner asks what is configured and emits the
     * answers, so a new kind of domain-level file lives entirely inside the
     * set that wants it.
     */
    private void emitContributedDomain(io.elasticore.base.model.pub.rules.DomainSpec domain,
                                       ECoreModel model) {
        // A rule set selected twice - in a bundle and by name - declares its files once.
        java.util.Set<Class<?>> asked = new java.util.HashSet<Class<?>>();
        for (String name : contributingRules()) {
            for (io.elasticore.base.model.pub.rules.CodeRules rs
                    : RuleCatalog.standard().rulesOf(name)) {
                if (!(rs instanceof io.elasticore.base.model.pub.rules.DomainArtifactContributor)) {
                    continue;
                }
                if (!asked.add(rs.getClass())) continue;

                for (io.elasticore.base.model.pub.rules.ContributedArtifact a
                        : ((io.elasticore.base.model.pub.rules.DomainArtifactContributor) rs)
                                .artifactsFor(domain)) {
                    emitDomain(domain, a.target(),
                            target(namespaceFor(a, model), a.className()),
                            name);
                    // The handler says its messages through the domain's bundle.
                    if ("apiErrors".equals(a.target())) {
                        writeMessages(domain.getName(), target(namespaceFor(a, model), a.className()));
                        writeLabels(domain.getName(), target(namespaceFor(a, model), a.className()), model);
                    }
                }
            }
        }
    }

    /** Where a contributed artifact goes: its own namespace, or its fallback. */
    private String namespaceFor(io.elasticore.base.model.pub.rules.ContributedArtifact a,
                                ECoreModel model) {
        String pkg = model.getNamespace(a.namespaceKey());
        if (pkg == null && a.fallbackNamespaceKey() != null) {
            pkg = model.getNamespace(a.fallbackNamespaceKey());
        }
        return pkg;
    }

    private void emitContributed(EntitySpec spec, ECoreModel model) {
        java.util.List<String> names = contributingRules();
        java.util.Set<Class<?>> asked = new java.util.HashSet<Class<?>>();

        for (String name : names) {
            for (io.elasticore.base.model.pub.rules.CodeRules rs
                    : RuleCatalog.standard().rulesOf(name)) {
                if (!(rs instanceof io.elasticore.base.model.pub.rules.ArtifactContributor)) continue;
                if (!asked.add(rs.getClass())) continue;

                for (io.elasticore.base.model.pub.rules.ContributedArtifact a
                        : ((io.elasticore.base.model.pub.rules.ArtifactContributor) rs).artifactsFor(spec)) {
                    contributedPackage = true;
                    try {
                        emit(spec, a.target(), target(namespaceFor(a, model), a.className()));
                    } finally {
                        contributedPackage = false;
                    }
                }
            }
        }
    }

    /** The test-tree twin of {@link #target}, for a contributed test artifact. */
    private ArtifactTarget testTarget(String packageName, String className) {
        return kotlin
                ? ArtifactTarget.of("kotlin", "src/test/kotlin", "kt", packageName, className, true)
                : ArtifactTarget.of("java", "src/test/java", "java", packageName, className, true);
    }

    /** Whether an artifact did not fail - written, unchanged, owned or declined by a rule. */
    private boolean emitSucceeded(EntitySpec spec, String target,
                                  ArtifactTarget out, String... ruleSets) {
        int before = failed;
        emit(spec, target, out, ruleSets);
        return failed == before;
    }

    /** Whether the artifact being emitted is a contributed one, whose rules are handed its package. */
    private boolean contributedPackage;

    private boolean emit(EntitySpec spec, String target,
                      ArtifactTarget out, String... ruleSets) {
        String label = String.format("    %-12s %s", target, out.relativePath());
        try {
            // Rule sets required by this artifact are added on top of the
            // configured selection so a project-level choice cannot silently
            // disable the artifact being generated.
            SourceCode code = engine(ruleSets)
                    .artifactName(out.fileName())
                    .packageName(contributedPackage ? out.packageName() : null)
                    .run(spec, target);
            if (!code.isMake()) {
                skipped++;
                System.out.println(label + "  SKIP(dontMake)");
                return false;
            }
            String text = code.render();
            write(label, out, text);
            recordSchemaInfo(spec, target, out, code, text);
            // POST /export where the controller has it: a rule set may leave it out (isMethodExcluded), and a
            // controller the merge keeps as the developer's is read as it is on disk.
            if ("control".equals(target) && currentModel != null) {
                String kept = readText(new File(rootFor(out) + "/" + out.relativePath()));
                if ((kept != null ? kept : text)
                        .contains("@PostMapping(\"/"
                                + io.elasticore.base.model.pub.rules.base.ControllerBaseRules.EXPORT + "\")")) {
                    contractExported.add(ContractTestSource.key(currentModel, spec.getName()));
                }
            }
            return true;
        } catch (RuntimeException e) {
            failed(label, out, e);
            return false;
        }
    }

    /**
     * Records an artifact that could not be generated, and keeps going.
     *
     * Not thrown: one broken rule set should not hide what the others would
     * have said, and a run that stops at the first failure has to be run
     * again to learn the second. The run ends non-zero instead, so a build
     * that asked for these files does not proceed as though it got them.
     */
    private void failed(String label, ArtifactTarget out, Exception e) {
        failed++;
        notes.add(out.relativePath() + ": " + e);
        System.out.println(label + "  ERROR " + e.getMessage());
    }

    /**
     * A user-owned file the generator no longer writes can still have to
     * agree with one it does.
     *
     * The extension service is generate-once and calls its core service's
     * constructor; when a rule changes what the core service is given - the
     * hexagonal bundle handing it ports instead of the repository helper - the
     * owned file keeps the old call and the build fails far from the cause.
     * So the call the generator would write now is compared with the one the
     * file has, and a difference is said here, with the line to write.
     */
    /**
     * An entity class the developer owns - the concrete half of a split
     * entity - carries the table annotations, so a DSL change to the table
     * name, schema or indexes is not applied to it. It is said instead, with
     * the lines the generator would write now.
     */
    /**
     * A file the developer owns that the generator would now write as the
     * subclass of a regenerated base - a behaviour class written before the
     * entity was split - does not extend that base. Kept, it stops following
     * the DSL: a change reaches only the base nobody extends, and nothing
     * fails. So it is said, with what to do.
     */
    private void warnIfBaseNotExtended(ArtifactTarget out, File file, String wouldWrite) {
        String base = out.fileName() + "Base";
        if (!wouldWrite.contains("extends " + base) && !wouldWrite.contains(": " + base + "()")) return;
        String existing;
        try {
            existing = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return;
        }
        if (existing.contains("extends " + base) || existing.contains(": " + base + "()")) return;
        String message = String.format(
                "[elcore3] %s does not extend %s, which is regenerated from the DSL - so a change"
                        + " to the DSL does not reach it. Make it extend %s (Kotlin: ': %s()'), or delete the file to"
                        + " have it generated anew.",
                out.relativePath(), base, base, base);
        io.elasticore.base.util.ConsoleLog.printWarn(message);
        notes.add(message);
    }

    private void warnIfClassAnnotationsDrifted(ArtifactTarget out, File file, String wouldWrite) {
        String cls = out.fileName();
        // With mapping: xml the class says nothing of its table, so an owned
        // class that still does is brought in line - to no annotations.
        if (!wouldWrite.contains("@Entity") && !(xmlMapping() && inDomainModel(out))) return;
        String existing;
        try {
            existing = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return;
        }
        // @behavior taken away: the generator now writes the whole entity
        // here, but the file is the developer's split half and is kept - so
        // the entity's fields stop following the DSL until they decide.
        String base = cls + "Base";
        boolean ownedSplit = existing.contains("extends " + base) || existing.contains(": " + base + "()");
        boolean splitNow = wouldWrite.contains("extends " + base) || wouldWrite.contains(": " + base + "()");
        if (ownedSplit && !splitNow) {
            String message = String.format("[elcore3] %s extends %s, but the DSL no longer splits the entity"
                    + " (@editable added, @behavior removed, or the rule set changed)."
                    + " The entity is not regenerated while this file is yours: move its methods elsewhere and delete it"
                    + " to generate the whole entity here again, or undo the DSL change.", out.relativePath(), base);
            io.elasticore.base.util.ConsoleLog.printWarn(message);
            notes.add(message);
            return;
        }
        java.util.List<String> would = classAnnotationsOf(wouldWrite, cls);
        java.util.List<String> have = classAnnotationsOf(existing, cls);
        // Only the table's annotations are kept in line. One a rule set adds
        // besides - a project's own, like a DDD role marker - is said once
        // missing and never written into the developer's file: comparing it
        // too made the file differ on every run, and writing it put a second
        // copy beside one the developer had already added.
        boolean deletes = writesDelete(would);
        java.util.List<String> expected = managedOnly(would, deletes);
        // Compared as written: a name in full (@org.jmolecules.ddd.annotation.Entity)
        // is not the same annotation as another of its simple name (@Entity).
        java.util.Set<String> haveNames = new java.util.HashSet<String>();
        for (String h : have) haveNames.add(annotationToken(h));
        java.util.List<String> notCarried = new java.util.ArrayList<String>();
        for (String w : would) {
            if (!managed(w, deletes) && !haveNames.contains(annotationToken(w))) {
                notCarried.add(w);
            }
        }
        if (!notCarried.isEmpty()) {
            String message = String.format("[elcore3] %s: the rules also put these on the class, which this file"
                            + " does not have - it is yours, so add them by hand if they apply:%n    %s",
                    out.relativePath(), String.join(System.lineSeparator() + "    ", notCarried));
            System.out.println(message);
            notes.add(message);
        }
        // Compared as sets: the developer may order them differently, and a
        // reordering is not a difference worth rewriting their file for.
        // Compared as sorted lists rather than sets: a repeated line is a
        // difference - an annotation written twice does not compile.
        java.util.List<String> want = new java.util.ArrayList<String>(expected);
        java.util.List<String> got = new java.util.ArrayList<String>(managedOnly(have, deletes));
        java.util.Collections.sort(want);
        java.util.Collections.sort(got);
        if (want.equals(got)) return;

        String synced = withClassAnnotations(existing, wouldWrite, cls, expected);
        if (synced != null && xmlMapping()) synced = OrmMapping.withoutUnusedPersistenceImports(synced, kotlin);
        // The file keeps the stamp it had. It holds the developer's code, and
        // a stamp taken of it would make the next run read it as the
        // generator's own, untouched output - and write the template over it.
        int eol = existing.indexOf('\n');
        String stamp = existing.startsWith("//ecd:") && eol > 0
                ? existing.substring(0, eol).replace("\r", "") + "\n" : null;
        if (synced != null && stamp != null && writeWithStamp(file, stamp, synced)) {
            String message = String.format("[elcore3] %s: table annotations brought in line with the DSL"
                    + " - the rest of the file, your own annotations included, is as it was", out.relativePath());
            System.out.println(message);
            return;
        }
        String message = String.format("[elcore3] %s: the class annotations differ from what the DSL now says"
                        + " - this file is yours, so update them by hand:%n    %s",
                out.relativePath(), String.join(System.lineSeparator() + "    ", expected));
        System.out.println(message);
        notes.add(message);
        failIfSoftDeleteMissing(out, existing, wouldWrite);
    }

    /**
     * Without the @deleted statement on the class Hibernate maps, a delete removes the row after all - for
     * a JOINED subclass, its own table's row, leaving the root's kept and unreadable. A file of the
     * developer's that lacks it is not a note to be missed: the build stops.
     */
    private void failIfSoftDeleteMissing(ArtifactTarget out, String existing, String wouldWrite) {
        if (existing == null || !wouldWrite.contains("SQLDelete(")) return;
        String cls = out.fileName();
        for (String h : classAnnotationsOf(existing, cls)) {
            if (h.contains("SQLDelete(")) return;
        }
        for (String w : classAnnotationsOf(wouldWrite, cls)) {
            if (!w.contains("SQLDelete(")) continue;
            io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                    "[elcore3] %s: the class has no %s, which @deleted needs - a delete would remove the row."
                            + " The file is yours: add the line.",
                    out.relativePath(), w));
            return;
        }
    }

    /**
     * The persistence annotations the generator states for an entity class.
     * Anything else above the class is the developer's and is kept.
     */
    private static final java.util.Set<String> MANAGED_CLASS_ANNOTATIONS = new java.util.HashSet<String>(
            java.util.Arrays.asList("Entity", "Table", "DynamicUpdate", "DynamicInsert", "Immutable",
                    "Audited", "Inheritance", "DiscriminatorColumn", "DiscriminatorValue", "IdClass",
                    "PersistentModel"));

    /**
     * Whether the generator keeps this class annotation in line. @SQLDelete only
     * where it writes one (@deleted): one the developer wrote by hand is theirs.
     */
    private static boolean managed(String line, boolean writesDelete) {
        String name = annotationName(line);
        return MANAGED_CLASS_ANNOTATIONS.contains(name) || (writesDelete && "SQLDelete".equals(name));
    }

    private static boolean writesDelete(java.util.List<String> would) {
        for (String w : would) {
            if ("SQLDelete".equals(annotationName(w))) return true;
        }
        return false;
    }

    /** The annotation's name as written, qualified or not: "AggregateRoot", "org.jmolecules.ddd.annotation.Entity". */
    private static String annotationToken(String line) {
        String t = line.trim();
        if (!t.startsWith("@")) return null;
        int end = 1;
        while (end < t.length() && (Character.isJavaIdentifierPart(t.charAt(end)) || t.charAt(end) == '.')) end++;
        return t.substring(1, end);
    }

    private static String annotationName(String line) {
        String t = line.trim();
        if (!t.startsWith("@")) return null;
        int end = 1;
        while (end < t.length() && (Character.isJavaIdentifierPart(t.charAt(end)) || t.charAt(end) == '.')) end++;
        String name = t.substring(1, end);
        return name.substring(name.lastIndexOf('.') + 1);
    }

    private static java.util.List<String> managedOnly(java.util.List<String> lines, boolean writesDelete) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        for (String l : lines) {
            if (managed(l, writesDelete)) out.add(l);
        }
        return out;
    }

    /**
     * The owned file with the managed class annotations replaced by the ones
     * the DSL now states, the developer's own kept after them, and any import
     * the new ones need added. Null when the block cannot be read safely - an
     * annotation spread over several lines - and a warning is given instead.
     */
    static String withClassAnnotations(String existing, String wouldWrite, String cls, java.util.List<String> expected) {
        String[] lines = existing.split("\\r?\\n", -1);
        int classLine = -1;
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.contains("class " + cls + " ") || t.contains("class " + cls + ":")) { classLine = i; break; }
        }
        if (classLine < 0) return null;
        // The block above the class: everything up to a blank line, a
        // statement, or the end of a comment. Each line of it has to be one
        // whole annotation; a continuation line means an annotation spread
        // over several, which is left for the developer.
        int first = classLine;
        while (first > 0) {
            String t = lines[first - 1].trim();
            if (t.isEmpty() || t.endsWith(";") || t.endsWith("*/") || t.startsWith("//") || t.startsWith("*")) break;
            first--;
        }
        java.util.List<String> kept = new java.util.ArrayList<String>();
        for (int i = first; i < classLine; i++) {
            String t = lines[i].trim();
            int open = t.length() - t.replace("(", "").length();
            int close = t.length() - t.replace(")", "").length();
            if (!t.startsWith("@") || open != close) return null;
            if (!managed(t, wouldWrite.contains("@SQLDelete("))) kept.add(lines[i]);
        }
        StringBuilder sb = new StringBuilder();
        java.util.Set<String> haveImports = new java.util.HashSet<String>();
        for (String l : lines) if (l.trim().startsWith("import ")) haveImports.add(l.trim());
        java.util.List<String> missing = new java.util.ArrayList<String>();
        for (String l : wouldWrite.split("\\r?\\n")) {
            if (!l.trim().startsWith("import ") || haveImports.contains(l.trim())) continue;
            // Only what the annotations written here name: the file would
            // otherwise gain imports for things it does not use.
            String imported = l.trim().replaceAll(";$", "");
            String simple = imported.substring(imported.lastIndexOf('.') + 1);
            boolean used = false;
            for (String e : expected) {
                if (e.contains("@" + simple) || e.contains(simple + "(") || e.contains(simple + ".")) used = true;
            }
            if (used) missing.add(l.trim());
        }
        // New imports join the existing ones - before the first - or, where
        // there are none, follow the package line.
        int firstImport = -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].trim().startsWith("import ")) { firstImport = i; break; }
        }
        boolean importsAdded = missing.isEmpty();
        for (int i = 0; i < lines.length; i++) {
            // The ecd line is the writer's to put back, not the content's.
            if (i == 0 && lines[i].startsWith("//ecd:")) continue;
            if (!importsAdded && i == firstImport) {
                for (String m : missing) sb.append(m).append('\n');
                importsAdded = true;
            }
            if (i == first) {
                for (String a : expected) sb.append(a).append('\n');
                for (String k : kept) sb.append(k).append('\n');
            }
            if (i >= first && i < classLine) continue;
            sb.append(lines[i]);
            if (i < lines.length - 1) sb.append('\n');
            if (!importsAdded && firstImport < 0 && lines[i].trim().startsWith("package ")) {
                sb.append('\n');
                for (String m : missing) sb.append(m).append('\n');
                importsAdded = true;
            }
        }
        return sb.toString();
    }

    /** The annotation lines directly above a class declaration, trimmed. */
    static java.util.List<String> classAnnotationsOf(String source, String className) {
        java.util.List<String> found = new java.util.ArrayList<String>();
        for (String line : source.split("\\r?\\n")) {
            String t = line.trim();
            if (t.startsWith("@")) {
                found.add(t);
            } else if (t.contains("class " + className + " ") || t.contains("class " + className + ":")) {
                return found;
            } else if (!t.isEmpty() && !found.isEmpty() && !t.startsWith("//")) {
                found.clear();
            } else if (t.startsWith("/*") || t.startsWith("*")) {
                found.clear();
            }
        }
        return java.util.Collections.emptyList();
    }

    /**
     * A controller of the developer's that the DSL has since given more to
     * serve - a lifecycle command, the sign-in of @signin. The file is left
     * alone, so the endpoint would not exist while the TypeScript client
     * (always regenerated) calls it. Said as a DSL warning, naming each one.
     *
     * Not in the 2.x-compatible mode: it regenerates no generate-once file and
     * has no TypeScript client, so nothing there is new or called.
     */
    private void warnIfEndpointsMissing(ArtifactTarget out, File file, String wouldWrite) {
        if (!(v3 || kotlin)) return;
        if (out.fileName() == null || !out.fileName().endsWith("Controller")) return;
        String existing;
        try {
            existing = new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return;
        }
        java.util.List<String> missing = missingEndpoints(existing, wouldWrite, out.fileName());
        if (missing.isEmpty()) return;
        io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", out.relativePath() + " is yours and does not serve "
                + String.join(", ", missing) + ", which the DSL gives it - add them as the generator would write"
                + " them (delete the file and build to see that), or the TypeScript client calls endpoints that do not exist");
    }

    /**
     * A controller of the developer's, kept because the DSL's changes to it
     * do not merge, that still serves endpoints the DSL has since taken away -
     * {@code @expose(methods)}, {@code @readonly}, {@code @restExclude}. The TypeScript client, which
     * is regenerated, no longer calls them, and nothing says the API is wider
     * than the model. Only what the generator wrote last and writes no more is
     * named: an endpoint the developer added was never in what it wrote.
     */
    private void warnIfEndpointsDropped(ArtifactTarget out, String disk, String base, String generated) {
        if (!(v3 || kotlin)) return;
        if (out.fileName() == null || !out.fileName().endsWith("Controller")) return;
        java.util.List<String> dropped = droppedEndpoints(disk, base, generated, out.fileName());
        if (dropped.isEmpty()) return;
        io.elasticore.base.util.ConsoleLog.storeLog(
                "DSL_WARN",
                out.relativePath() + " is yours and still serves "
                        + String.join(", ", dropped)
                        + ", which the DSL no longer generates (for example @expose(methods)"
                        + " or @readonly took them away) - remove them by hand, or give them back in the DSL");
    }

    /** What the generator wrote last and no longer writes, that the developer's file still maps, as written. */
    static java.util.List<String> droppedEndpoints(String disk, String base, String generated, String className) {
        Endpoints was = Endpoints.of(base, className);
        Endpoints now = Endpoints.of(generated, className);
        Endpoints have = Endpoints.of(disk, className);
        java.util.List<String> dropped = new java.util.ArrayList<String>();
        for (java.util.Map.Entry<String, String> en : was.mapped.entrySet()) {
            if (!now.serves(en.getKey()) && have.serves(en.getKey())) dropped.add(en.getValue());
        }
        return dropped;
    }

    /**
     * A controller of the developer's that still signs in where the DSL no
     * longer would: @signin moved to another entity or refused, or a role no
     * longer one only the administrator writes. The file is left alone, so
     * its sign-in keeps starting sessions every generated check trusts - and
     * the build's own @signin warning would read as if nothing signed in.
     */
    private void warnIfSignInLeft(ArtifactTarget out, File file, String wouldWrite) {
        if (out.fileName() == null || !out.fileName().endsWith("Controller")) return;
        String existing;
        try {
            existing = new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return;
        }
        if (!existing.contains("SessionCurrentUser")) return;
        Endpoints have = Endpoints.of(existing, out.fileName());
        Endpoints given = Endpoints.of(wouldWrite, out.fileName());
        java.util.List<String> left = new java.util.ArrayList<String>();
        for (String endpoint : new String[]{"POST /signin", "GET /me"}) {
            if (have.serves(endpoint) && !given.serves(endpoint)) left.add(endpoint);
        }
        if (!left.isEmpty()) {
            io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", out.relativePath() + " is yours and still serves "
                    + String.join(", ", left) + ", which the DSL does not generate now (the entity no longer says @signin,"
                    + " or a @signin warning says why): the sessions it starts are trusted by every generated access"
                    + " check. Remove them, or give the entity what @signin needs.");
        } else if (passesRole(existing) && !passesRole(wouldWrite)) {
            io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", out.relativePath() + " is yours and still puts a role in"
                    + " the session (SessionCurrentUser.signIn(request, id, role)), which the DSL does not do now: the role"
                    + " is not a field only the administrator writes (@access(admin)), so a member who sets their own"
                    + " role signs in as the administrator. Drop the role argument, or mark the field @access(admin).");
        }
    }

    /** Whether a SessionCurrentUser.signIn call of the source passes a role - a third argument. */
    static boolean passesRole(String source) {
        String call = "SessionCurrentUser.signIn(";
        for (int at = source.indexOf(call); at >= 0; at = source.indexOf(call, at + 1)) {
            int depth = 0;
            int args = 1;
            char quote = 0;
            for (int i = at + call.length(); i < source.length(); i++) {
                char ch = source.charAt(i);
                if (quote != 0) {
                    if (ch == '\\') i++;
                    else if (ch == quote) quote = 0;
                } else if (ch == '"' || ch == '\'') {
                    quote = ch;
                } else if (ch == '(' || ch == '[' || ch == '{') {
                    depth++;
                } else if (ch == ')' || ch == ']' || ch == '}') {
                    if (depth == 0) break;
                    depth--;
                } else if (ch == ',' && depth == 0) {
                    args++;
                }
            }
            if (args >= 3) return true;
        }
        return false;
    }

    /**
     * What the DSL would have the controller serve and the developer's file
     * does not, as "VERB /path" in the generator's own spelling. A mapping of
     * theirs the reader cannot follow (a constant, a concatenation) answers
     * for its method - better unsaid than said wrongly.
     */
    static java.util.List<String> missingEndpoints(String existing, String wouldWrite, String className) {
        Endpoints have = Endpoints.of(existing, className);
        java.util.List<String> missing = new java.util.ArrayList<String>();
        Endpoints given = Endpoints.of(wouldWrite, className);
        for (java.util.Map.Entry<String, String> en : given.mapped.entrySet()) {
            if (!have.mayServe(en.getKey())) missing.add(en.getValue());
        }
        return missing;
    }

    private static final java.util.regex.Pattern MAPPING = java.util.regex.Pattern.compile(
            "@(?:org\\.springframework\\.web\\.bind\\.annotation\\.)?(Get|Post|Put|Delete|Patch|Request)Mapping\\b");
    private static final java.util.regex.Pattern STRING_LITERAL = java.util.regex.Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final java.util.regex.Pattern REQUEST_METHOD = java.util.regex.Pattern.compile(
            "\\b(GET|POST|PUT|DELETE|PATCH|HEAD|OPTIONS|TRACE)\\b");

    /**
     * The endpoints a controller source maps, read from its method-level
     * mapping annotations: @GetMapping("/x"), path = "/x", value = ["/x"]
     * (Kotlin), {"/x", "/y"}, a bare @PostMapping, and @RequestMapping with
     * or without method = RequestMethod.X. A path is compared with each
     * {placeholder} as {} - /{id} serves what the generator calls
     * /{customerId} - and without a trailing slash. Comments are not read.
     */
    static final class Endpoints {
        /** "VERB /path" normalised -> as written; VERB "*" for a @RequestMapping that takes any method. */
        final java.util.Map<String, String> mapped = new java.util.LinkedHashMap<String, String>();
        /** Methods ("*" for any) of a mapping that could not be read. */
        final java.util.Set<String> unreadable = new java.util.HashSet<String>();

        static Endpoints of(String source, String className) {
            Endpoints found = new Endpoints();
            String code = withoutComments(source);
            int classAt = -1;
            if (className != null) {
                java.util.regex.Matcher cls = java.util.regex.Pattern.compile(
                        "\\bclass\\s+" + java.util.regex.Pattern.quote(className) + "\\b").matcher(code);
                if (cls.find()) classAt = cls.start();
            }
            java.util.regex.Matcher m = MAPPING.matcher(code);
            while (m.find()) {
                // The class's own @RequestMapping is the base path every endpoint shares.
                if (m.start() < classAt) continue;
                String args = argumentsAfter(code, m.end());
                found.read(m.group(1), args);
            }
            return found;
        }

        private void read(String kind, String args) {
            java.util.List<String> paths = new java.util.ArrayList<String>();
            java.util.List<String> verbs = new java.util.ArrayList<String>();
            boolean pathsRead = true;
            boolean verbsRead = true;
            boolean pathSaid = false;
            boolean methodSaid = false;
            if (args != null) {
                for (String element : topLevel(args, ',')) {
                    String e = element.trim();
                    if (e.isEmpty()) continue;
                    int eq = topLevelEquals(e);
                    String key = eq < 0 ? "value" : e.substring(0, eq).trim();
                    String val = eq < 0 ? e : e.substring(eq + 1).trim();
                    if ("value".equals(key) || "path".equals(key)) {
                        pathSaid = true;
                        java.util.List<String> literals = literalsOnly(val);
                        if (literals == null) pathsRead = false;
                        else paths.addAll(literals);
                    } else if ("method".equals(key) && "Request".equals(kind)) {
                        methodSaid = true;
                        java.util.regex.Matcher rm = REQUEST_METHOD.matcher(val);
                        while (rm.find()) verbs.add(rm.group(1));
                        String rest = val.replaceAll("(?:org\\.springframework\\.web\\.bind\\.annotation\\.)?RequestMethod\\.", "")
                                .replaceAll(REQUEST_METHOD.pattern(), "").replace("arrayOf(", "").replaceAll("[\\s\\[\\]{},()]", "");
                        if (verbs.isEmpty() || !rest.isEmpty()) verbsRead = false;
                    }
                }
            }
            // No path is the class's base path itself; @RequestMapping without a method takes any.
            if (!pathSaid) paths.add("");
            if (!"Request".equals(kind)) verbs.add(kind.toUpperCase(java.util.Locale.ROOT));
            else if (!methodSaid) verbs.add("*");
            if (!verbsRead) {
                unreadable.add("*");
            } else if (!pathsRead) {
                unreadable.addAll(verbs);
            } else {
                for (String verb : verbs) {
                    for (String path : paths) mapped.put(verb + " " + normal(path), verb + " " + (path.isEmpty() ? "(base path)" : path));
                }
            }
        }

        /** Whether the source maps this endpoint, read as written. */
        boolean serves(String endpoint) {
            int space = endpoint.indexOf(' ');
            String path = normal(endpoint.substring(space + 1));
            return mapped.containsKey(endpoint.substring(0, space) + " " + path) || mapped.containsKey("* " + path);
        }

        /** Whether it does, or has a mapping for that method the reader could not follow. */
        boolean mayServe(String normalisedEndpoint) {
            String verb = normalisedEndpoint.substring(0, normalisedEndpoint.indexOf(' '));
            return serves(normalisedEndpoint) || unreadable.contains(verb) || unreadable.contains("*");
        }

        /** {anything} as {}, no trailing slash, a leading one. */
        static String normal(String path) {
            StringBuilder sb = new StringBuilder();
            int depth = 0;
            for (int i = 0; i < path.length(); i++) {
                char ch = path.charAt(i);
                if (ch == '{') {
                    if (depth++ == 0) sb.append("{}");
                } else if (ch == '}') {
                    if (depth > 0) depth--;
                } else if (depth == 0) {
                    sb.append(ch);
                }
            }
            String p = sb.toString().trim();
            while (p.endsWith("/")) p = p.substring(0, p.length() - 1);
            return p.isEmpty() || p.startsWith("/") ? p : "/" + p;
        }

        /** The string literals of a value that is nothing else - "x", {"x", "y"}, ["x"], arrayOf("x"); null otherwise. */
        private static java.util.List<String> literalsOnly(String val) {
            java.util.List<String> literals = new java.util.ArrayList<String>();
            java.util.regex.Matcher lit = STRING_LITERAL.matcher(val);
            StringBuilder rest = new StringBuilder();
            int last = 0;
            while (lit.find()) {
                // A Kotlin template ("$base/x") is not a literal path.
                if (lit.group(1).contains("$")) return null;
                literals.add(lit.group(1));
                rest.append(val, last, lit.start());
                last = lit.end();
            }
            rest.append(val.substring(last));
            String left = rest.toString().replace("arrayOf(", "").replaceAll("[\\s\\[\\]{},()]", "");
            return left.isEmpty() ? literals : null;
        }

        /** The text between the parentheses that follow position at, or null for a bare annotation. */
        private static String argumentsAfter(String code, int at) {
            int i = at;
            while (i < code.length() && Character.isWhitespace(code.charAt(i)) && code.charAt(i) != '\n') i++;
            if (i >= code.length() || code.charAt(i) != '(') return null;
            int depth = 0;
            char quote = 0;
            for (int j = i; j < code.length(); j++) {
                char ch = code.charAt(j);
                if (quote != 0) {
                    if (ch == '\\') j++;
                    else if (ch == quote) quote = 0;
                } else if (ch == '"' || ch == '\'') {
                    quote = ch;
                } else if (ch == '(' || ch == '[' || ch == '{') {
                    depth++;
                } else if (ch == ')' || ch == ']' || ch == '}') {
                    if (--depth == 0) return code.substring(i + 1, j);
                }
            }
            return null;
        }

        /** The parts of s between top-level separators - outside quotes and brackets. */
        private static java.util.List<String> topLevel(String s, char separator) {
            java.util.List<String> parts = new java.util.ArrayList<String>();
            int depth = 0;
            char quote = 0;
            int start = 0;
            for (int i = 0; i < s.length(); i++) {
                char ch = s.charAt(i);
                if (quote != 0) {
                    if (ch == '\\') i++;
                    else if (ch == quote) quote = 0;
                } else if (ch == '"' || ch == '\'') {
                    quote = ch;
                } else if (ch == '(' || ch == '[' || ch == '{') {
                    depth++;
                } else if (ch == ')' || ch == ']' || ch == '}') {
                    depth--;
                } else if (ch == separator && depth == 0) {
                    parts.add(s.substring(start, i));
                    start = i + 1;
                }
            }
            parts.add(s.substring(start));
            return parts;
        }

        /** The index of a named argument's '=', or -1 when the element is positional. */
        private static int topLevelEquals(String element) {
            java.util.regex.Matcher named = java.util.regex.Pattern.compile("^(\\w+)\\s*=").matcher(element);
            return named.find() ? named.end() - 1 : -1;
        }

        /** The source without // and block comments, string literals kept. */
        static String withoutComments(String source) {
            StringBuilder sb = new StringBuilder(source.length());
            char quote = 0;
            for (int i = 0; i < source.length(); i++) {
                char ch = source.charAt(i);
                char next = i + 1 < source.length() ? source.charAt(i + 1) : 0;
                if (quote != 0) {
                    sb.append(ch);
                    if (ch == '\\' && next != 0) {
                        sb.append(next);
                        i++;
                    } else if (ch == quote) {
                        quote = 0;
                    }
                } else if (ch == '"' || ch == '\'') {
                    quote = ch;
                    sb.append(ch);
                } else if (ch == '/' && next == '/') {
                    while (i < source.length() && source.charAt(i) != '\n') i++;
                    sb.append('\n');
                } else if (ch == '/' && next == '*') {
                    int end = source.indexOf("*/", i + 2);
                    i = end < 0 ? source.length() : end + 1;
                    sb.append(' ');
                } else {
                    sb.append(ch);
                }
            }
            return sb.toString();
        }
    }

    private void warnIfConstructorDrifted(ArtifactTarget out, File file, String wouldWrite) {
        java.util.List<String> expected = new java.util.ArrayList<String>();
        for (String line : wouldWrite.split("\\r?\\n")) {
            String args = superArguments(line);
            if (args != null) expected.add(args);
        }
        if (expected.isEmpty()) return;

        String existing;
        try {
            existing = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return;
        }
        java.util.Set<String> have = new java.util.HashSet<String>();
        for (String line : existing.split("\\r?\\n")) {
            String args = superArguments(line);
            if (args != null) have.add(args);
        }
        // A file that calls no core-service constructor at all is not one this can judge.
        if (have.isEmpty()) return;

        boolean drifted = false;
        for (String args : expected) {
            if (!have.contains(args)) drifted = true;
        }
        if (drifted && untouchedApartFromWiring(existing, wouldWrite, out.fileName())) {
            // Nothing in it is the developer's yet - the first run that wrote
            // it failed or ran in another mode - so the file is simply written
            // again, still generate-once, rather than left for a hand fix.
            if (rewriteOwned(file, wouldWrite)) {
                String msg = out.relativePath() + ": constructor was out of date and the file was never edited"
                        + " - written again with (" + expected.get(0) + ")";
                System.out.println("[elcore3] " + msg);
            }
            return;
        }
        for (String args : expected) {
            if (have.contains(args)) continue;
            String msg = out.relativePath() + ": constructor out of date with its core service - "
                    + "the generator now calls it with (" + args + "); update this file by hand "
                    + "(it is yours, so it is not rewritten). See the rule guide, repository ports.";
            notes.add(msg);
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + msg);
        }
    }

    /**
     * Whether an owned file holds nothing of the developer's beyond what the
     * generator would write now, its constructor wiring and imports aside:
     * the code lines outside the constructor are the same.
     */
    static boolean untouchedApartFromWiring(String existing, String wouldWrite, String className) {
        java.util.List<String> mine = codeOutsideConstructor(existing, className);
        return mine != null && mine.equals(codeOutsideConstructor(wouldWrite, className));
    }

    /**
     * The parameters a generated extension's constructor ever takes: the
     * repository helper of the compatible mode, or the ports and the entity
     * manager of the hexagonal one. A constructor naming anything else was
     * given a dependency by the developer and is not the generator's.
     */
    private static final java.util.Set<String> WIRING_PARAMETERS = new java.util.HashSet<String>(
            java.util.Arrays.asList("helper", "repository", "query", "entityManager"));

    /**
     * The file's lines with only the constructor's wiring taken out - its
     * signature and its super(...) call, or Kotlin's constructor header -
     * and null when that wiring names anything but the generator's own
     * parameters. Everything else, comments and the constructor's own body
     * included, has to match for the file to count as untouched.
     */
    private static java.util.List<String> codeOutsideConstructor(String source, String className) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        String[] lines = source.split("\\r?\\n");
        boolean inKotlinHeader = false;
        StringBuilder header = new StringBuilder();
        for (String line : lines) {
            String t = line.trim();
            if (t.startsWith("//ecd:")) continue;
            if (inKotlinHeader) {
                header.append(t).append(' ');
                if (t.startsWith(")")) {
                    inKotlinHeader = false;
                    if (!onlyWiring(header.toString())) return null;
                }
                continue;
            }
            if (t.startsWith("public " + className + "(")) {
                if (!onlyWiring(t)) return null;
                continue;
            }
            if (t.startsWith("super(")) continue;
            if (t.contains("class " + className + "(")) {
                header.setLength(0);
                header.append(t).append(' ');
                inKotlinHeader = !t.contains(") :") && !t.endsWith(") {");
                if (!inKotlinHeader && !onlyWiring(t)) return null;
                continue;
            }
            if (t.isEmpty() || t.startsWith("import ")) continue;
            out.add(t.replaceAll("\\s+", " "));
        }
        return out;
    }

    /** Whether a constructor's parameter list names only the generator's wiring. */
    private static boolean onlyWiring(String signature) {
        int open = signature.indexOf('(');
        int close = signature.indexOf(')', open + 1);
        if (open < 0) return false;
        String params = close < 0 ? signature.substring(open + 1) : signature.substring(open + 1, close);
        for (String p : params.split(",")) {
            String t = p.trim();
            if (t.isEmpty()) continue;
            // Java "Type name", Kotlin "name: Type" (maybe "private val name: Type")
            String name;
            int colon = t.indexOf(':');
            if (colon >= 0) {
                String[] words = t.substring(0, colon).trim().split("\\s+");
                name = words[words.length - 1];
            } else {
                String[] words = t.split("\\s+");
                name = words[words.length - 1];
            }
            if (!WIRING_PARAMETERS.contains(name)) return false;
        }
        return true;
    }

    /**
     * Whether an owned file is still byte for byte what the generator wrote:
     * the hash on its first line was taken of the content when it was
     * written, and the content still has it. A file without that line, or
     * with custom blocks added, is taken as edited.
     */
    static boolean neverEdited(HashUtils.Response st) {
        if (st == null || st.getEcd() == null || st.getOldEcdLine() == null) return false;
        if (st.hasCustomizedScopeContent()) return false;
        try {
            return HashUtils.checkHashCode(st.getPreSourceContent(), st.getEcd(),
                    HashUtils.getVersion(st.getOldEcdLine()));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Writes content under a given first line (the ecd stamp it already had). */
    private boolean writeWithStamp(File file, String stamp, String content) {
        if (preview != null) {
            preview.wrote(canonical(file), content.replace("\r\n", "\n"));
            return true;
        }
        Writer w = null;
        try {
            w = FileBasedSourceFileAccessFactory.newPlatformLineWriter(file);
            w.write(stamp.endsWith("\n") ? stamp : stamp + "\n");
            w.write(content);
            return true;
        } catch (IOException e) {
            notes.add(file + ": " + e);
            return false;
        } finally {
            if (w != null) {
                try { w.close(); } catch (IOException ignore) { }
            }
        }
    }

    /** Writes an owned file again, keeping it owned (the template carries the marker). */
    private boolean rewriteOwned(File file, String content) {
        // A merged file has no stamp to keep: the cache holds what was written.
        String key = cache != null ? cacheKey(file) : null;
        if (key != null && cache.get(key) != null) {
            String text = content.replace("\r\n", "\n");
            if (!writeLf("  " + key, file, text)) return false;
            cache.put(key, text);
            return true;
        }
        if (preview != null) {
            preview.wrote(canonical(file), content.replace("\r\n", "\n"));
            return true;
        }
        Writer w = null;
        try {
            w = FileBasedSourceFileAccessFactory.newPlatformLineWriter(file);
            w.write(HashUtils.makeEcdCode(content));
            w.write(content);
            return true;
        } catch (IOException e) {
            notes.add(file + ": " + e);
            return false;
        } finally {
            if (w != null) {
                try { w.close(); } catch (IOException ignore) { }
            }
        }
    }

    /**
     * The arguments a line hands to the core service's constructor - Java's
     * super(...) or Kotlin's ") : XCoreService(...)" - with the spacing and
     * whatever follows (an implements list, a brace) taken away, so a
     * reformatted or extended line still compares by what it passes.
     */
    static String superArguments(String line) {
        String t = line.trim();
        int start;
        if (t.startsWith("super(")) {
            start = "super(".length();
        } else if (t.startsWith(") : ") && t.contains("CoreService(")) {
            start = t.indexOf("CoreService(") + "CoreService(".length();
        } else {
            return null;
        }
        int depth = 1;
        for (int i = start; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (ch == '(') depth++;
            else if (ch == ')' && --depth == 0) return t.substring(start, i).replaceAll("\\s+", "");
        }
        return null;
    }

    // ---- mapping: xml ------------------------------------------------------

    /** The JPA mapping moved out of the domain classes, per module root. */
    private final Map<String, OrmMapping> ormByRoot = new java.util.LinkedHashMap<String, OrmMapping>();

    /**
     * A run over some domains only (-Pdomain): the domain model packages of the
     * domains it leaves out, whose classes the module's orm.xml keeps. Null for
     * a whole run.
     */
    private java.util.Set<String> otherDomainPackages;

    /** Whether the domain being generated keeps its JPA mapping in orm.xml. */
    private boolean xmlMapping() {
        return currentModel != null && !typescript && (v3 || kotlin)
                && "xml".equalsIgnoreCase(currentModel.getConfig("mapping", ""));
    }

    private OrmMapping orm(ArtifactTarget out) {
        String root = rootFor(out);
        OrmMapping m = ormByRoot.get(root);
        if (m == null) {
            m = new OrmMapping();
            ormByRoot.put(root, m);
        }
        return m;
    }

    /** Where the persistence side of the domain goes: the persistence namespace, else the repository's. */
    private String persistencePackage() {
        String pkg = currentModel.getNamespace("persistence");
        if (pkg == null || pkg.isEmpty()) pkg = currentModel.getNamespace("repository");
        return pkg;
    }

    /**
     * Where the query metadata class Q goes. It is written in JPA's terms
     * (Specification, criteria), so with mapping: xml it leaves the domain
     * model for the persistence side.
     */
    private String queryPackage(ECoreModel model) {
        return xmlMapping() ? persistencePackage() : model.getNamespace("entity");
    }

    /** The Q class, rendered for the entity package, moved to the one it is written to. */
    private String movedQuery(ArtifactTarget out, String content) {
        String entityPkg = currentModel.getNamespace("entity");
        if (!"Q".equals(out.fileName()) || entityPkg == null || entityPkg.equals(out.packageName())) return content;
        String semi = kotlin ? "" : ";";
        String from = "package " + entityPkg + semi;
        int at = content.indexOf(from);
        if (at < 0) return content;
        String imports = "\n\nimport " + entityPkg + ".*" + semi;
        String enumPkg = currentModel.getNamespace("enumeration");
        if (enumPkg != null && !enumPkg.equals(entityPkg)) imports += "\nimport " + enumPkg + ".*" + semi;
        return content.substring(0, at) + "package " + out.packageName() + semi + imports
                + content.substring(at + from.length());
    }

    /** A class of the domain model package: the entity or the enumeration namespace. */
    private boolean inDomainModel(ArtifactTarget out) {
        String pkg = out.packageName();
        if (pkg == null) return false;
        return pkg.equals(currentModel.getNamespace("entity")) || pkg.equals(currentModel.getNamespace("enumeration"));
    }

    /** The DTOs the domain's run wrote, by class name, for GET /schema/info from the model (issue 373). */
    private final Map<String, io.elasticore.base.model.pub.rules.SchemaCatalog.Dto> schemaDtos =
            new java.util.HashMap<String, io.elasticore.base.model.pub.rules.SchemaCatalog.Dto>();

    /** The domain's controllers that serve GET /schema/info, in the order they were written. */
    private final List<io.elasticore.base.model.pub.rules.SchemaCatalog.Served> schemaServed =
            new ArrayList<io.elasticore.base.model.pub.rules.SchemaCatalog.Served>();

    /** The domain's entities whose controller serves POST /search. */
    private final java.util.Set<String> schemaSearched = new java.util.HashSet<String>();

    /** The search DTOs the domain's run wrote, by class name: what POST /search takes. */
    private final Map<String, io.elasticore.base.model.pub.rules.SchemaSearch.Dto> schemaSearchDtos =
            new java.util.HashMap<String, io.elasticore.base.model.pub.rules.SchemaSearch.Dto>();

    /** What each entity's MyBatis mapper or MongoDB repository applies of its search, by entity name. */
    private final Map<String, io.elasticore.base.model.pub.rules.SchemaSearch.Query> schemaQueries =
            new java.util.HashMap<String, io.elasticore.base.model.pub.rules.SchemaSearch.Query>();

    /** The operations a row's state decides, by entity name, as each entity's rules wrote them. */
    private final Map<String, java.util.Set<String>> schemaStateBound =
            new java.util.HashMap<String, java.util.Set<String>>();

    /** Whether each entity's service checks anything, by entity name, as the service was written. */
    private final Map<String, Boolean> schemaChecked = new java.util.HashMap<String, Boolean>();

    /** The module the domain's controllers are written to: the schema file goes beside them. */
    private String schemaRoot;

    /**
     * What GET /schema/info answers from, with config: schemaInfo: model in the 3.0 code: each DTO as it was
     * written (the fields its class declares) and each controller that serves the endpoint. A controller the
     * developer keeps without the runtime's call is said, by its file.
     */
    private void recordSchemaInfo(
            EntitySpec spec,
            String target,
            ArtifactTarget out,
            io.elasticore.base.model.pub.rules.SourceCode code,
            String text) {
        if (currentModel == null
                || !(v3 || kotlin)
                || typescript
                || code.compatible()
                || !io.elasticore.base.model.pub.rules.SchemaCatalog.asked(
                        currentModel.getConfig(io.elasticore.base.model.pub.rules.SchemaCatalog.SETTING))) return;
        if ("dto".equals(target)) {
            List<io.elasticore.base.model.pub.rules.FieldSpec> fields =
                    new ArrayList<io.elasticore.base.model.pub.rules.FieldSpec>();
            for (io.elasticore.base.model.pub.rules.FieldSpec f : spec.fields()) {
                io.elasticore.base.model.pub.rules.FieldCode fc = code.field(f);
                if (fc != null && !fc.isRemoved()) fields.add(f);
            }
            schemaDtos.put(
                    out.fileName(),
                    new io.elasticore.base.model.pub.rules.SchemaCatalog.Dto(
                            out.packageName() + "." + out.fileName(), spec, fields));
        } else if ("srchdto".equals(target)) {
            // The properties as the search DTO rule decided them, those still declared; its page and its sort.
            List<io.elasticore.base.model.pub.rules.base.SearchDtoBaseRules.SearchProperty> properties =
                    new ArrayList<io.elasticore.base.model.pub.rules.base.SearchDtoBaseRules.SearchProperty>();
            for (io.elasticore.base.model.pub.rules.base.SearchDtoBaseRules.SearchProperty p :
                    io.elasticore.base.model.pub.rules.base.SearchDtoBaseRules.properties(spec)) {
                io.elasticore.base.model.pub.rules.FieldCode fc = code.field(p.field());
                if (fc != null && !fc.isRemoved()) properties.add(p);
            }
            schemaSearchDtos.put(
                    out.fileName(),
                    new io.elasticore.base.model.pub.rules.SchemaSearch.Dto(
                            properties,
                            spec.searchPageSize(),
                            io.elasticore.base.model.pub.rules.base.SearchSortList.listed(spec)));
        } else if (io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.REPOSITORY.equals(target)
                && !"false"
                        .equals(spec.config(
                                io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.SERVICED_CONFIG))) {
            schemaQueries.put(
                    spec.getName(),
                    new io.elasticore.base.model.pub.rules.SchemaSearch.Query(
                            io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.searched(spec),
                            io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.sortable(spec)));
        } else if (io.elasticore.base.model.pub.rules.mongo.MongoRepositoryRules.TARGET.equals(target)
                && "true"
                        .equals(spec.config(
                                io.elasticore.base.model.pub.rules.mongo.MongoRepositoryRules.SERVICED_CONFIG))) {
            schemaQueries.put(
                    spec.getName(),
                    new io.elasticore.base.model.pub.rules.SchemaSearch.Query(
                            io.elasticore.base.model.pub.rules.mongo.MongoRepositoryRules.searched(spec),
                            io.elasticore.base.model.pub.rules.mongo.MongoRepositoryRules.sortable(spec)));
        } else if ("entity".equals(target)) {
            // What the lifecycle decides: the moves and the delete guard the entity's rules wrote.
            schemaStateBound.put(
                    spec.getName(), io.elasticore.base.model.pub.rules.SchemaActions.stateBound(spec, code));
        } else if ("service".equals(target)) {
            schemaChecked.put(spec.getName(), io.elasticore.base.model.pub.rules.SchemaActions.checked(spec, code));
        } else if ("control".equals(target) && !code.isMethodExcluded("schemaInfo")) {
            java.util.Set<String> stateBound = schemaStateBound.get(spec.getName());
            schemaServed.add(new io.elasticore.base.model.pub.rules.SchemaCatalog.Served(
                    spec,
                    String.format(
                            "%s/%s/%s",
                            code.varValue("apiPath"), code.varValue("domainName"), code.varValue("entityName")),
                    code.varValue("dtoClassName"),
                    code.varValue("searchDTOClassName"),
                    "Page".equals(code.varValue("searchReturnType")),
                    io.elasticore.base.model.pub.rules.SchemaActions.of(
                            spec,
                            io.elasticore.base.model.pub.rules.SchemaActions.served(spec, code),
                            stateBound == null ? java.util.Collections.<String>emptySet() : stateBound,
                            io.elasticore.base.model.pub.rules.SchemaActions.deleteReadsFirst(code),
                            Boolean.TRUE.equals(schemaChecked.get(spec.getName())))));
            if (!code.isMethodExcluded("search")) schemaSearched.add(spec.getName());
            if (schemaRoot == null) schemaRoot = rootFor(out);
            // A preview writes nothing: the file on disk is not yet what this run would leave.
            if (preview != null) return;
            String problem = io.elasticore.base.model.pub.rules.SchemaCatalog.keptControllerProblem(
                    out.relativePath(), text, readText(new File(rootFor(out) + "/" + out.relativePath())));
            if (problem != null) io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(problem);
        }
    }

    /**
     * src/main/resources/elasticore/<domain>-schema.json, with config: schemaInfo: model: what each controller's
     * GET /schema/info answers (SchemaCatalog), beside the controllers. A value the setting does not take, and
     * the setting in a domain of the 2.x code, are said.
     */
    private void writeSchemaInfo(ECoreModel model) {
        try {
            String domain = model.getInternalDomainName();
            String setting = model.getConfig(io.elasticore.base.model.pub.rules.SchemaCatalog.SETTING);
            String problem = io.elasticore.base.model.pub.rules.SchemaCatalog.settingProblem(domain, setting);
            if (problem != null) io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(problem);
            if (!io.elasticore.base.model.pub.rules.SchemaCatalog.asked(setting)) return;
            if (!(v3 || kotlin)) {
                io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(
                        io.elasticore.base.model.pub.rules.SchemaCatalog.compatibleProblem(domain));
                return;
            }
            if (schemaServed.isEmpty() || schemaRoot == null || captured != null) return;
            String name = schemaServed.get(0).entity().domainName();
            // A MyBatis or MongoDB search is the query its mapper or repository writes; JPA's is the mapper's toSpec.
            final boolean queried = persistence() != RulesConfig.Persistence.JPA;
            String text = io.elasticore.base.model.pub.rules.SchemaCatalog.json(
                    name, schemaServed, new io.elasticore.base.model.pub.rules.SchemaCatalog.Model() {
                        @Override
                        public io.elasticore.base.model.pub.rules.SchemaCatalog.Dto dto(String className) {
                            return schemaDtos.get(className);
                        }

                        @Override
                        public EntitySpec entity(String entityName) {
                            EntitySpec own = ownModelSpec(entityName);
                            return own != null ? own : foreignSpec(entityName);
                        }

                        @Override
                        public io.elasticore.base.model.pub.rules.EnumSpec enumeration(String enumName) {
                            ECoreModel m = modelOfEnum(enumName);
                            return m == null
                                    ? null
                                    : SpecFactory.fromEnum(
                                            m.getEnumModels().getItems().findByName(enumName), m);
                        }

                        @Override
                        public String enumerationDomain(String enumName) {
                            ECoreModel m = modelOfEnum(enumName);
                            // The domain being written is named as its controllers are; another by its own name.
                            return m == null
                                    ? null
                                    : java.util.Objects.equals(m, currentModel) ? name : m.getInternalDomainName();
                        }

                        @Override
                        public boolean searches(EntitySpec entity) {
                            if (entity.domainName() != null
                                    && entity.domainName().equals(name)) {
                                return schemaSearched.contains(entity.getName());
                            }
                            // Another domain serves it only where it names namespace.control (issue 477).
                            for (ECoreModel m : runModels) {
                                if (entity.domainName() != null
                                        && entity.domainName().equals(m.getInternalDomainName())
                                        && m.getNamespace("control") == null) return false;
                            }
                            return entity.hasMeta("expose")
                                    && !io.elasticore.base.model.pub.rules.base.ControllerBaseRules.exposeOmitted(
                                                    entity)
                                            .contains("search");
                        }

                        @Override
                        public io.elasticore.base.model.pub.rules.SchemaSearch.Dto searchDto(String className) {
                            return schemaSearchDtos.get(className);
                        }

                        @Override
                        public io.elasticore.base.model.pub.rules.SchemaSearch.Query query(EntitySpec entity) {
                            if (!queried) return null;
                            io.elasticore.base.model.pub.rules.SchemaSearch.Query q =
                                    schemaQueries.get(entity.getName());
                            // No query written for it: it searches by nothing.
                            return q != null
                                    ? q
                                    : new io.elasticore.base.model.pub.rules.SchemaSearch.Query(
                                            java.util.Collections.<String[]>emptyList(),
                                            java.util.Collections.<String>emptyList());
                        }
                    });
            File file = new File(schemaRoot + "/src/main/resources/"
                    + io.elasticore.base.model.pub.rules.SchemaCatalog.resource(name));
            writeResource("schema", file, text);
        } catch (RuntimeException e) {
            // As a failed artifact: said, counted, and the run goes on to say the rest.
            failed++;
            String message = String.format(
                    "src/main/resources/%s: %s",
                    io.elasticore.base.model.pub.rules.SchemaCatalog.resource(model.getInternalDomainName()), e);
            notes.add(message);
            System.out.println("    schema       " + message + "  ERROR");
        } finally {
            schemaDtos.clear();
            schemaServed.clear();
            schemaSearched.clear();
            schemaSearchDtos.clear();
            schemaQueries.clear();
            schemaStateBound.clear();
            schemaChecked.clear();
            schemaRoot = null;
        }
    }

    /** The model of the run that declares an enumeration, the domain being written first; null when none does. */
    private ECoreModel modelOfEnum(String enumName) {
        List<ECoreModel> models = new ArrayList<ECoreModel>();
        if (currentModel != null) models.add(currentModel);
        models.addAll(runModels);
        for (ECoreModel m : models) {
            if (m == null || m.getEnumModels() == null) continue;
            if (m.getEnumModels().getItems().findByName(enumName) != null) return m;
        }
        return null;
    }

    /**
     * src/main/resources/i18n/<domain>-messages.properties: every message the
     * domain's API can answer with, by code, in its default wording - beside
     * the error handler that reads it (same module). Regenerated with the model;
     * a translation is a file beside it (..._ko.properties), never this one.
     */
    private void writeMessages(String domainName, ArtifactTarget handler) {
        if (typescript || captured != null) return;
        String text = io.elasticore.base.model.pub.rules.ErrorCatalog.properties(domainName,
                io.elasticore.base.model.pub.rules.ErrorCatalog.shared(),
                io.elasticore.base.model.pub.rules.ErrorCatalog.recorded());
        File file = new File(rootFor(handler) + "/src/main/resources/i18n/" + domainName + "-messages.properties");
        writeResource("messages", file, text);
    }

    /**
     * src/main/resources/i18n/<domain>-labels.properties and one
     * <domain>-labels_<language>.properties for each language a label is
     * written in (@label(en="Unit cost") -- ...): the model's labels as a
     * resource bundle, beside the message bundle; an enumeration's label_en
     * columns count as translations too. Nothing when no label has a
     * translation, so a model without one writes what it always did.
     */
    private void writeLabels(String domainName, ArtifactTarget handler, ECoreModel model) {
        if (typescript || captured != null || model == null) return;
        String labelLanguage = labelLanguage(domainName, model);
        java.util.Set<String> languages =
                io.elasticore.base.model.pub.rules.LabelCatalog.languages(model, labelLanguage);
        if (languages.isEmpty()) return;
        java.util.List<String> all = new java.util.ArrayList<String>();
        all.add(null);
        all.addAll(languages);
        for (String language : all) {
            String text = io.elasticore.base.model.pub.rules.LabelCatalog.properties(
                    domainName,
                    language,
                    io.elasticore.base.model.pub.rules.LabelCatalog.labels(model, language, labelLanguage),
                    io.elasticore.base.model.pub.rules.LabelCatalog.hasConstants(model, language, labelLanguage),
                    labelLanguage);
            File file = new File(rootFor(handler) + "/src/main/resources/i18n/"
                    + io.elasticore.base.model.pub.rules.LabelCatalog.fileName(domainName, language) + ".properties");
            writeResource("labels", file, text);
        }
    }

    /**
     * env.yml {@code config: labelLanguage: ko}: the language the DSL's "--"
     * labels are written in, as an @label key is read (ko_KR is ko-KR); null
     * when it is not set, or not a language tag - which is said, and ignored.
     */
    private static String labelLanguage(String domainName, ECoreModel model) {
        String value = model.getConfig("labelLanguage");
        if (value == null || value.trim().isEmpty()) return null;
        String tag = value.trim();
        if (!io.elasticore.base.model.core.LabelTranslations.isLanguage(tag)) {
            io.elasticore.base.util.ConsoleLog.storeLog(
                    "DSL_WARN",
                    String.format(
                            "[%s] env.yml config.labelLanguage '%s' is not a language tag (ko, en, pt-BR); it is ignored",
                            domainName, tag));
            return null;
        }
        return io.elasticore.base.model.core.LabelTranslations.normalized(tag);
    }

    /** A generated resource file: merged against the cache base when there is one, else written when it differs. */
    private void writeResource(String what, File file, String text) {
        String label = String.format("    %-12s %s", what, relative(file));
        String key = cache != null ? cacheKey(file) : null;
        if (key != null) {
            writeMerged(label, file, key, text, true);
            return;
        }
        if (file.isFile()) {
            try {
                String existing = new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
                if (equalsIgnoringLineEndings(existing, text)) {
                    unchanged++;
                    System.out.println(label + "  UNCHANGED");
                    return;
                }
            } catch (IOException e) {
                // unreadable: write it again
            }
        }
        if (preview != null) {
            preview.wrote(canonical(file), text.replace("\r\n", "\n"));
            wrote++;
            System.out.println(label + "  WROTE");
            return;
        }
        File dir = file.getParentFile();
        if (dir != null && !dir.exists()) dir.mkdirs();
        try {
            java.nio.file.Files.write(file.toPath(), io.elasticore.base.model.pub.rules.ErrorCatalog.bytes(text));
            wrote++;
            System.out.println(label + "  WROTE");
        } catch (IOException e) {
            failed++;
            notes.add(file + ": " + e.getMessage());
        }
    }

    /** Writes each module's orm.xml. Not ours to overwrite if someone else wrote it. */
    private void writeOrmXml() {
        for (Map.Entry<String, OrmMapping> en : ormByRoot.entrySet()) {
            OrmMapping m = en.getValue();
            for (String w : m.warnings()) {
                String message = "[elcore3] mapping: xml - " + w;
                io.elasticore.base.util.ConsoleLog.printWarn(message);
                notes.add(message);
            }
            if (m.isEmpty()) continue;
            File file = new File(en.getKey() + "/src/main/resources/META-INF/orm.xml");
            String key = cache != null ? cacheKey(file) : null;
            if (key != null) {
                // An orm.xml of the developer's own - not the generator's, not
                // in the cache - keeps its place, and the mapping goes beside it.
                if (file.isFile() && cache.get(key) == null && !ownOrmXml(file)) {
                    file = new File(en.getKey() + "/src/main/resources/META-INF/elasticore-orm.xml");
                    key = cacheKey(file);
                    notes.add("META-INF/orm.xml is yours, so the mapping went to META-INF/elasticore-orm.xml:"
                            + " add spring.jpa.mapping-resources=META-INF/elasticore-orm.xml");
                }
                // The other domains' classes as last generated: the merge then
                // sees no change to them, and the developer's edits stay.
                String previous = null;
                if (otherDomainPackages != null) {
                    previous = cache.get(key);
                    if (previous == null && file.isFile() && ownOrmXml(file)) previous = readLf(file);
                    // Named as the cache or the file had it: renamed as this run's text is.
                    previous = renamed(key, previous);
                }
                String merged = m.toXml(previous, otherDomainPackages);
                // The sources it is taken from are rewritten already, and the other domains' part above.
                if (runtimePackages != null) merged = runtimePackages.rewrite(merged);
                if (tracksRuntime()) runtimeFiles.add(file);
                writeMerged("  " + relative(file), file, key, merged, true);
                continue;
            }
            String xml = m.toXml();
            if (file.isFile()) {
                String existing;
                try {
                    existing = new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
                } catch (IOException e) {
                    existing = "";
                }
                if (!existing.contains("Generated by ElastiCORE (mapping: xml)")) {
                    file = new File(en.getKey() + "/src/main/resources/META-INF/elasticore-orm.xml");
                    notes.add("META-INF/orm.xml is yours, so the mapping went to META-INF/elasticore-orm.xml:"
                            + " add spring.jpa.mapping-resources=META-INF/elasticore-orm.xml");
                    if (otherDomainPackages != null && file.isFile() && ownOrmXml(file)) {
                        xml = m.toXml(readLf(file), otherDomainPackages);
                    }
                } else {
                    if (otherDomainPackages != null) xml = m.toXml(existing, otherDomainPackages);
                    if (runtimePackages != null) xml = runtimePackages.rewrite(xml);
                    if (equalsIgnoringLineEndings(existing, xml)) {
                        if (tracksRuntime()) runtimeFiles.add(file);
                        unchanged++;
                        System.out.println("  " + relative(file) + "  UNCHANGED");
                        continue;
                    }
                }
            }
            if (runtimePackages != null) xml = runtimePackages.rewrite(xml);
            if (tracksRuntime()) runtimeFiles.add(file);
            if (preview != null) {
                preview.wrote(canonical(file), xml.replace("\r\n", "\n"));
                wrote++;
                System.out.println("  " + relative(file) + "  WROTE");
                continue;
            }
            File dir = file.getParentFile();
            if (dir != null && !dir.exists()) dir.mkdirs();
            Writer w = null;
            try {
                w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(file), StandardCharsets.UTF_8);
                w.write(xml);
                wrote++;
                System.out.println("  " + relative(file) + "  WROTE");
            } catch (IOException e) {
                failed++;
                notes.add(file + ": " + e.getMessage());
            } finally {
                if (w != null) {
                    try { w.close(); } catch (IOException ignore) { }
                }
            }
        }
    }

    /** Whether an orm.xml is one this generator wrote: it says so in its comment. */
    private static boolean ownOrmXml(File file) {
        String text = readLf(file);
        return text != null && text.contains("Generated by ElastiCORE (mapping: xml)");
    }

    /** Every file this run produced or considered, and the directories they are in. */
    private final java.util.Set<String> produced = new java.util.HashSet<String>();
    private final java.util.Set<File> generatedDirs = new java.util.LinkedHashSet<File>();

    private void remember(File file) {
        try {
            produced.add(file.getCanonicalPath());
        } catch (IOException e) {
            produced.add(file.getAbsolutePath());
        }
        if (file.getParentFile() != null) generatedDirs.add(file.getParentFile());
    }

    /**
     * Removes what the generator wrote and no longer would.
     *
     * A file the DSL stopped asking for - the invariants of a root whose last
     * bound moved into a value type, the command DTO of a command renamed -
     * stayed on disk, still compiled against a base that had changed shape,
     * and broke the build on nothing the developer did. Only a file that is
     * provably the generator's is removed: a 3.0 hash line, not handed over
     * ("Initially generated"), and still byte for byte what was written. One
     * that was edited is reported instead.
     *
     * Only after a run over every domain: a run over one cannot tell another
     * domain's file from a stale one.
     */
    private void removeStale() {
        Map<File, String> unedited = new java.util.LinkedHashMap<File, String>();
        for (File dir : generatedDirs) {
            // Only a directory this run is the one generator of: the project's
            // own, or a module the run was told about. A module a namespace
            // redirects into may be generated by another run as well, which
            // this one cannot tell from a stale file.
            if (!ownsDirectory(dir)) continue;
            File[] files = FileOrder.list(dir);
            if (files == null) continue;
            for (File f : files) {
                String name = f.getName();
                if (!f.isFile() || !(name.endsWith(".java") || name.endsWith(".kt") || name.endsWith(".ts")
                        || name.endsWith("-http-services.properties")
                        // a MyBatis mapper and the schema beside it; a file of the
                        // developer's has no stamp and is passed over below
                        || name.endsWith(".xml") || name.matches("(.*-)?schema(-[a-z0-9]+)?\\.sql"))) continue;
                String path;
                try {
                    path = f.getCanonicalPath();
                } catch (IOException e) {
                    path = f.getAbsolutePath();
                }
                if (produced.contains(path)) continue;
                // A base a developer's class still extends is not stale: the
                // class is theirs and kept, and removing its parent breaks it.
                // A merging run asks removeUnused instead, which lets a base go
                // with a class that is going too.
                if (cache == null && stillExtended(f)) continue;
                HashUtils.Response st;
                try {
                    st = readStatus(f);
                } catch (RuntimeException e) {
                    // A first line that is no stamp at all - empty, as a generated TypeScript DTO with
                    // nothing to import starts - which HashUtils fails on: not a stamped file, so not this
                    // pass's. A merged one is removeStaleMerged's.
                    continue;
                }
                // An edited browser copy of a specification, still under its 3.0 stamp: handed over as an
                // unedited one is (an edited stamped file is otherwise passed over below).
                if (st != null
                        && st.getStatus() == HashUtils.MODIFIED
                        && stamped3(f)
                        && handOver(f, false, relative(f))) {
                    continue;
                }
                if (st == null || st.getOldEcdLine() == null || st.getStatus() == HashUtils.UNTRACKED
                        || st.getStatus() == HashUtils.NO_ECD) continue;
                String version;
                try {
                    version = HashUtils.getVersion(st.getOldEcdLine());
                } catch (RuntimeException e) {
                    continue;
                }
                if (version == null || !version.trim().startsWith("3")) continue;
                String rel = relative(f);
                if (neverEdited(st)) {
                    unedited.put(f, rel);
                } else {
                    String text = readLf(f);
                    File twin = text == null ? null : twinOf(f, text);
                    String message = "[elcore3] " + rel + " was generated, the DSL no longer produces it,"
                            + " and it has been edited - delete it, or move what you wrote."
                            + (twin == null
                                    ? ""
                                    : " " + relative(twin) + " declares the same class now, so the"
                                            + " build has it twice until this one goes.");
                    io.elasticore.base.util.ConsoleLog.printWarn(message);
                    notes.add(message);
                }
            }
        }
        // Removed by removeUnused, together with what removeStaleMerged finds.
        for (Map.Entry<File, String> en : unedited.entrySet()) staleStamped.put(canonical(en.getKey()), en.getValue());
    }

    /** Set by elcoreMigrationCheck, which runs neither the DDL step nor orm.xml (issue 448). */
    private boolean ddlNotRun;

    /** Unedited stale files, by canonical file: stamped ones (removeStale) with their path, merged ones with their cache key. */
    private final Map<File, String> staleStamped = new java.util.LinkedHashMap<File, String>();
    private final Map<File, String> staleMerged = new java.util.LinkedHashMap<File, String>();

    /**
     * The unedited stale files both passes found go - but, in a merging run,
     * not one a kept source still uses, nor a file named like a class kept so
     * (the mapper XML of a kept mapper). It stays, and stays known, and goes
     * on a later run once nothing uses it. The code 2.x generates (no merge)
     * tidies up as it always has.
     */
    private void removeUnused() {
        java.util.Set<File> all = new java.util.LinkedHashSet<File>(staleStamped.keySet());
        all.addAll(staleMerged.keySet());
        // A project that does not merge asks only for the specifications classes, and every
        // other stale file goes as it always has - so it never counts as one of their users.
        Map<File, File> used = cache != null ? stillUsed(all) : stillUsed(all, specificationsClasses(all));
        Map<String, File> keptNames = new java.util.HashMap<String, File>();
        for (Map.Entry<File, File> en : used.entrySet()) keptNames.put(baseName(en.getKey()), en.getValue());
        int removed = 0;
        int removedMerged = 0;
        // elcoreMigrationCheck runs neither the DDL step nor orm.xml: what they write is not stale for that.
        java.util.Set<File> notRun =
                preview != null && ddlNotRun ? ddlAndOrmFiles() : java.util.Collections.<File>emptySet();
        for (File f : all) {
            boolean merged = staleMerged.containsKey(f);
            String label = merged ? staleMerged.get(f) : staleStamped.get(f);
            if (notRun.contains(f)) {
                preview.notChecked(label);
                System.out.println("  " + label + "  not checked (the DDL step or orm.xml writes it; the check runs"
                        + " neither)");
                continue;
            }
            File user = used.get(f);
            String n = f.getName();
            // The browser copy of a specification is the project's whatever JVM class shares its name.
            if (user == null && handOver(f, merged, label)) continue;
            if (user == null && !n.endsWith(".java") && !n.endsWith(".kt")) user = keptNames.get(baseName(f));
            if (user != null) {
                keptInUse(label, user);
                // Not written by this run, so as generated then: what it names is the report's too.
                if (tracksRuntime()) runtimeFiles.add(f);
                continue;
            }
            if (preview != null) {
                preview.removed(f, label);
                System.out.println("  " + label + "  REMOVED(the DSL no longer produces it)");
                continue;
            }
            if (!f.delete()) continue;
            System.out.println("  " + label + "  REMOVED(the DSL no longer produces it)");
            if (merged) {
                cache.remove(label);
                removedMerged++;
            } else {
                removed++;
            }
        }
        if (removed > 0) notes.add(removed + " generated file(s) the DSL no longer produces were removed.");
        if (removedMerged > 0) notes.add(removedMerged + " merged file(s) the DSL no longer produces were removed.");
    }

    private static String baseName(File f) {
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        return dot < 0 ? n : n.substring(0, dot);
    }

    /**
     * The stale OrderSpecifications.java / .kt among these: what @specification
     * generated until 3.1 (issue 370). A project's code calls them, and a
     * project that does not merge would otherwise lose them with no
     * question asked, as it loses every stale stamped file - so for these
     * alone the stamped run asks what still uses them too. Told by the name
     * and by the comment 3.0 wrote on each rule, so a class of another kind
     * that happens to be named so (an entity ProductSpecifications) goes as
     * it always has.
     */
    private static java.util.List<File> specificationsClasses(java.util.Collection<File> stale) {
        java.util.List<File> out = new ArrayList<File>();
        for (File f : stale) {
            String n = f.getName();
            if (!n.endsWith("Specifications.java") && !n.endsWith("Specifications.kt")) continue;
            String text = readLf(f);
            if (text != null && text.contains(SPECIFICATION_RULE)) out.add(f);
        }
        return out;
    }

    /** A line of the comment 3.0 wrote on each rule of a Java or Kotlin specifications class. */
    static final String SPECIFICATION_RULE = "Combine it rather than restating it - and() and or() are why this";

    /** Whether a file's first line is a 3.x stamp. */
    private static boolean stamped3(File f) {
        String text = readLf(f);
        if (text == null || !text.startsWith("//ecd:")) return false;
        int eol = text.indexOf('\n');
        String first = eol < 0 ? text : text.substring(0, eol);
        try {
            String version = HashUtils.getVersion(first);
            return version != null && version.trim().startsWith("3");
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** A line of the header 3.0 wrote into every browser copy of an entity's @specification. */
    static final String SPECIFICATIONS_TS =
            "Stated once on the server and generated here, so the browser asks the same";

    /** The line that hands a stamped file over to the project (HashUtils reads it as not managed). */
    private static final String HANDED_OVER =
            "// Initially generated by ElastiCORE; no longer managed - do not remove this line.";

    /**
     * The browser copy of an entity's @specification (OrderSpecifications.ts),
     * as 3.0 wrote it. 3.1 no longer generates it (issue 370), and the screens
     * that import it are TypeScript, which stillUsed does not read - deleted,
     * they would stop compiling. So it is handed over instead, whether
     * imported or not: kept as it is, no longer tracked as generated, and
     * said. Any other stale file goes the way it always has.
     *
     * @return whether the file was handed over
     */
    private boolean handOver(File f, boolean merged, String label) {
        if (!f.getName().endsWith("Specifications.ts")) return false;
        String text = readLf(f);
        if (text == null || !text.contains(SPECIFICATIONS_TS)) return false;
        String message = "[elcore3] " + label + " is no longer generated (@specification was removed in 3.1)"
                + " - it is yours now: kept as it is, and ElastiCORE no longer updates or removes it.";
        io.elasticore.base.util.ConsoleLog.printWarn(message);
        notes.add(message);
        // A check writes nothing: the build hands it over.
        if (preview != null) return true;
        if (merged) {
            cache.remove(label);
        } else {
            // A stamped copy keeps its stamp line, followed by the line that says it is the project's.
            int eol = text.indexOf('\n');
            String handed = eol < 0
                    ? text + "\n" + HANDED_OVER + "\n"
                    : text.substring(0, eol + 1) + HANDED_OVER + "\n" + text.substring(eol + 1);
            writeLf(label, f, handed);
        }
        return true;
    }

    /**
     * Of the stale generated classes about to be removed, the ones a kept
     * source still uses, each with one such source. Removing those breaks the
     * build: a class of the developer's - or one generated by an older bundle -
     * that names a class the DSL no longer produces. A source counts when it
     * names the class and can see it: same package, an import of it or of its
     * package, or its full name. Sources that are themselves going are not
     * counted, so a dropped entity's files still go together.
     */
    Map<File, File> stillUsed(java.util.Collection<File> stale) {
        return stillUsed(stale, null);
    }

    /**
     * The same, where only some of the stale files may be kept: the others go
     * whatever names them, and so never count as a user of one that could
     * stay. Null: any of them may be kept.
     */
    Map<File, File> stillUsed(java.util.Collection<File> stale, java.util.Collection<File> keepable) {
        java.util.Set<File> mayStay = null;
        if (keepable != null) {
            mayStay = new java.util.HashSet<File>();
            for (File f : keepable) mayStay.add(canonical(f));
        }
        Map<File, File> used = new java.util.LinkedHashMap<File, File>();
        // Nothing may stay: nothing to ask, and no source tree to read.
        if (mayStay != null && mayStay.isEmpty()) return used;
        java.util.Set<File> going = new java.util.HashSet<File>();
        for (File f : stale) {
            if (f.getName().endsWith(".java") || f.getName().endsWith(".kt")) going.add(canonical(f));
        }
        if (going.isEmpty()) return used;
        Map<File, String> sources = projectSources();
        // A class this run wrote in the other language - the project changed
        // it - is there whatever names it: the old file breaks nothing by
        // going, and kept, the build has the class twice. Its twin names the
        // class it declares, which counted as a use, so it stayed every run.
        java.util.Set<File> twinned = new java.util.HashSet<File>();
        for (File f : going) {
            String text = sources.get(f);
            if (text == null) text = readLf(f);
            if (text != null && twinOf(f, text) != null) twinned.add(f);
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            for (File f : new ArrayList<File>(going)) {
                if (twinned.contains(f)) continue;
                if (mayStay != null && !mayStay.contains(f)) continue;
                String text = sources.get(f);
                if (text == null) text = readLf(f);
                if (text == null) continue;
                String name = f.getName();
                String cls = name.substring(0, name.lastIndexOf('.'));
                String pkg = packageOf(text);
                java.util.regex.Pattern word = java.util.regex.Pattern.compile("\\b" + java.util.regex.Pattern.quote(cls) + "\\b");
                for (Map.Entry<File, String> src : sources.entrySet()) {
                    File s = src.getKey();
                    if (going.contains(s)) continue;
                    String t = src.getValue();
                    if (!word.matcher(t).find()) continue;
                    boolean sees = pkg.equals(packageOf(t))
                            || (!pkg.isEmpty() && (t.contains(pkg + "." + cls) || t.contains("import " + pkg + ".*")));
                    if (!sees) continue;
                    // Kept: and from now on a source that can keep others.
                    used.put(f, s);
                    going.remove(f);
                    changed = true;
                    break;
                }
            }
        }
        Map<File, File> byGiven = new java.util.LinkedHashMap<File, File>();
        for (File f : stale) {
            File user = used.get(canonical(f));
            if (user != null) byGiven.put(f, user);
        }
        return byGiven;
    }

    /**
     * The file this run wrote that declares the class of a Java or Kotlin
     * source in the other of the two languages - X.kt for X.java and the
     * reverse, in the same package - or null. What a project whose language
     * changed has in place of the old file.
     */
    File twinOf(File file, String text) {
        String name = file.getName();
        String other = name.endsWith(".java") ? ".kt" : name.endsWith(".kt") ? ".java" : null;
        if (other == null) return null;
        String cls = name.substring(0, name.lastIndexOf('.'));
        String pkg = quotedPackageOf(text);
        java.util.regex.Pattern declares = java.util.regex.Pattern.compile(
                "\\b(?:class|interface|object|enum|record)\\s+" + java.util.regex.Pattern.quote(cls) + "\\b");
        for (String path : produced) {
            File twin = new File(path);
            if (!twin.getName().equals(cls + other)) continue;
            String written = preview != null ? preview.written().get(canonical(twin)) : null;
            if (written == null) written = readLf(twin);
            if (written == null) continue;
            if (!pkg.equals(quotedPackageOf(written))) continue;
            if (declares.matcher(withoutComments(written)).find()) return twin;
        }
        return null;
    }

    /** The package of a source, a Kotlin one's quoted segments (adapter.`in`.web) read as Java names them. */
    private static String quotedPackageOf(String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^\\s*package\\s+([\\w.`]+)")
                .matcher(text);
        return m.find() ? m.group(1).replace("`", "") : "";
    }

    /**
     * The end of a migration check: what the build would remove, the files 2.x
     * wrote that it would leave - with the code of the developer's that uses
     * them - and the report. Nothing of it is written but the report.
     */
    private static int finishMigrationCheck(RulesGenRunner runner, String basePath, java.io.PrintStream shown) {
        boolean modelChecked =
                io.elasticore.base.model.pub.rules.ModelCheck.failures().isEmpty();
        String databases = System.getProperty("elasticore.ddl.databases");
        if ((databases != null && !databases.trim().isEmpty()) || runner.xmlMapping()) {
            // The build writes these before it removes what is stale, and a failure there keeps the files.
            preview.note("The check does not write the DDL or orm.xml; what they write is listed as not checked."
                    + " Should the build's DDL step fail its model"
                    + " check, the build keeps the files listed as removed until that is fixed.");
        }
        boolean generated = runner.succeeded();
        int notesOfTheGeneration = runner.notes.size();
        if (generated && modelChecked) {
            runner.removeStale();
            runner.removeStaleMerged();
            runner.ddlNotRun = true;
            runner.removeUnused();
            // Nothing is written or removed from here on: the checks below read the sources once.
            runner.heldSources = runner.projectSources();
            runner.findLeftBehind();
            runner.checkAdviceOrder();
            runner.checkStringLobs();
            runner.checkNewApiErrors();
            runner.checkServerSetWrites();
        } else {
            // Said at the report's top, in the console's words, and the sections it did not reach say so (issue 481).
            preview.stopped(
                    io.elasticore.base.model.pub.rules.ModelCheck.failures(),
                    runner.failed,
                    new ArrayList<String>(runner.notes));
        }
        runner.printSummary();
        // Read before they are printed: printing clears them.
        List<String> warned = io.elasticore.base.util.ConsoleLog.storedLogs("DSL_WARN");
        List<String> notices = io.elasticore.base.util.ConsoleLog.storedLogs(RemovedDsl.NOTICE);
        io.elasticore.base.util.ConsoleLog.printRemainingAsOrphans(
                "DSL_WARN", "[elcore3] DSL validation warnings:", "  ", true);
        RemovedDsl.print();
        // A project 2.x generated gets its first 3.0 build; one 3.x generated is told what 3.1 changes (issue 406).
        if (runner.upgradeBases != null) {
            preview.firstThreeZeroBuild();
        } else {
            try {
                preview.upgrade(runner.upgradeSection(basePath, warned, notices).render());
            } catch (RuntimeException | StackOverflowError e) {
                preview.upgrade("\n## " + UpgradeSection.HEADING + "\n\nCould not be listed (" + e + "); see "
                        + UpgradeSection.GUIDE + ".\n");
            }
        }
        System.setOut(shown);
        MigrationPreview done = preview;
        preview = null;
        merging = null;
        File report = new File(basePath, "build/elasticore/migration-check.md");
        String text = done.report(basePath);
        System.out.println("[elcore3] migration check (nothing was written):");
        for (Map.Entry<String, Integer> en : done.counts().entrySet()) {
            System.out.println("  " + en.getKey() + ": " + en.getValue());
        }
        if (done.isStopped()) {
            System.out.println(
                    "  removed, and used by your code: not checked - the run stopped; files losing an import: "
                            + done.droppedImports().size());
        } else {
            System.out.println("  removed: " + done.removed().size()
                    + ", removed or no longer written and used by your code: " + done.usedLeftBehind()
                    + ", files losing an import: " + done.droppedImports().size());
        }
        boolean written = MigrationPreview.write(report, text);
        if (written) {
            System.out.println("[elcore3] the report: " + report.getPath());
        } else {
            System.out.println(text);
        }
        if (!done.isStopped()) {
            if (runner.succeeded()) return 0;
            // A file the checks after the generation could not read fails it too: its note is the reason.
            writeFailure(
                    afterTheGeneration(runner.failed, runner.notes, notesOfTheGeneration), written ? report : null);
            return 1;
        }
        // Why it stopped, again at the end - as elcore3 says it - and for the build that ran it (issue 481).
        refusedByModelCheck("run the check again");
        if (!generated) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] the migration check did not finish: "
                    + runner.failed + " artifact(s) could not be generated - see the notes above.");
        }
        writeFailure(done.firstReason(), written ? report : null);
        return 1;
    }

    /**
     * For elcoreMigrationCheck (issue 406): the @OneToOne(mappedBy) sides the 3.0 JPA code - layered, ddd or
     * hexagonal, Java - gives no column of its own since 3.1 (issue 407). Not under MyBatis or MongoDB, which read
     * the line as the inverse side already, nor in the 2.x-compatible output, which keeps both columns.
     */
    private void noteInverseOneToOnes(ECoreModel model, List<EntitySpec> specs) {
        String mode = model.getConfig("mode");
        if (RulesConfig.mybatis(mode)
                || RulesConfig.mongo(mode)
                || contributingRules().contains("jpa-springboot")) {
            return;
        }
        for (EntitySpec e : specs) {
            for (io.elasticore.base.model.pub.rules.FieldSpec f : e.fields()) {
                String mappedBy =
                        io.elasticore.base.model.pub.rules.base.JpaEntityAnnotationRules.inverseOneToOne(e, f);
                if (mappedBy == null) continue;
                io.elasticore.base.model.pub.rules.UpgradeNotes.record(
                        io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.INVERSE_ONE_TO_ONE,
                        "[" + e.domainClassName() + "] " + e.getName() + "." + f.name(),
                        e.tableName() + "\t" + f.coreItemType() + "." + mappedBy);
            }
        }
    }

    /** Search DTOs whose properties differ from the merge base 3.x wrote, by cache key (issue 406). */
    private final Map<String, String> searchDtoChanges = new java.util.TreeMap<String, String>();

    /** A search DTO the migration check would write: what it gains and loses against the base. */
    private void noteSearchDto(String key, String base, String generated) {
        try {
            String change = UpgradeSection.searchDtoChange(key, base, generated);
            if (change != null) searchDtoChanges.put(key, change);
        } catch (RuntimeException | StackOverflowError e) {
            // The report is a help: what it cannot read never fails the check (issue 406).
        }
    }

    /**
     * What 3.1 writes differently from 3.0 in a project 3.x generated (issue 406), from what the run found: the
     * rules' records, the search DTOs against the merge base, the owned services, the root env.yml, the stored
     * warnings and notices, the statuses.
     */
    UpgradeSection upgradeSection(String basePath, List<String> warned, List<String> notices) {
        UpgradeSection s = new UpgradeSection();
        Map<String, String> carried = io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.CARRIED_ROW);
        s.carriedRows.putAll(carried);
        s.embeddedDtos.putAll(io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.EMBEDDED_DTO));
        s.searchCompared = cache != null && cache.existed();
        s.searchDtos.putAll(searchDtoChanges);
        Map<String, String> pairs = io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.CLEAN_PAIR);
        if (!pairs.isEmpty()) {
            Map<String, String> sources = new java.util.TreeMap<String, String>();
            for (Map.Entry<File, String> en : projectSources().entrySet())
                sources.put(relative(en.getKey()), en.getValue());
            s.cleanClashes.addAll(UpgradeSection.cleanClashes(pairs, sources));
        }
        java.util.Set<File> blueprints = new java.util.LinkedHashSet<File>();
        blueprints.add(canonical(new File(basePath, "src/main/resources/blueprint")));
        for (String r : moduleRoots.values()) blueprints.add(canonical(new File(r, "src/main/resources/blueprint")));
        for (File dir : blueprints) {
            File root = io.elasticore.base.model.loader.RootEnv.fileIn(dir);
            if (root != null) s.rootEnvs.add("`" + relative(root) + "`");
        }
        for (String n : notices) s.notices.add(n.trim());
        s.inverseOneToOnes.putAll(io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.INVERSE_ONE_TO_ONE));
        s.lifecycles.putAll(io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.LAYERED_LIFECYCLE));
        s.wordsSearches.putAll(io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.WORDS_SEARCH));
        s.grpcClients.putAll(UpgradeSection.grpcClientsChanging(
                io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                        io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.GRPC_CLIENT),
                preview.statuses()));
        for (String w : warned) {
            if (w.contains(UpgradeSection.UNKNOWN_ANNOTATION)) s.unknownAnnotations.add(w.trim());
        }
        for (Map.Entry<String, String> en : preview.statuses().entrySet()) {
            String status = en.getValue();
            if (en.getKey().endsWith("ApiErrors.java")
                    && (status.startsWith("KEPT") || status.startsWith("SKIP") || status.startsWith("CONFLICT"))) {
                s.apiErrorsKept.add("`" + en.getKey() + "` (" + status + ")");
            }
        }
        return s;
    }

    /**
     * The end of elcoreValidate: what the build would remove too, then the
     * verdict. It fails when the generation or the model check fails, when a
     * generated file is not what the DSL generates now (one it would write,
     * merge, regenerate or remove), on a conflict - and, with -Pstrict, on a DSL
     * warning. A file the developer edited and the run leaves alone passes, and
     * is listed. A project that keeps no generated file in its tree (generated
     * by each build) is checked for its DSL only. Nothing is written but the report.
     */
    private static int finishValidate(RulesGenRunner runner, String basePath, java.io.PrintStream shown) {
        boolean generated = runner.succeeded();
        boolean modelChecked =
                io.elasticore.base.model.pub.rules.ModelCheck.failures().isEmpty();
        if (generated && modelChecked) {
            runner.writeOrmXml();
            runner.writeDdl();
            modelChecked =
                    io.elasticore.base.model.pub.rules.ModelCheck.failures().isEmpty();
        }
        if (runner.succeeded() && modelChecked) {
            runner.removeStale();
            runner.removeStaleMerged();
            runner.removeUnused();
        }
        generated = runner.succeeded();
        runner.printSummary();
        int warnings = io.elasticore.base.util.ConsoleLog.countStoredLogkey("DSL_WARN");
        // The warnings printed next, for validate.json (printing them clears them).
        List<String> warned = io.elasticore.base.util.ConsoleLog.storedLogs("DSL_WARN");
        io.elasticore.base.util.ConsoleLog.printRemainingAsOrphans(
                "DSL_WARN", "[elcore3] DSL validation warnings:", "  ", true);
        // Listed in the report, and never a reason to fail: -Pstrict counts the warnings above only.
        List<String> deprecated = io.elasticore.base.util.ConsoleLog.storedLogs(RemovedDsl.NOTICE);
        RemovedDsl.print();
        System.setOut(shown);
        MigrationPreview done = preview;
        preview = null;
        merging = null;

        boolean strict = Boolean.getBoolean(PROP_VALIDATE_STRICT);
        List<String> conflicts = new ArrayList<String>(done.withStatus("CONFLICT"));
        conflicts.addAll(done.withStatus("ERROR"));
        List<String> removed = done.removed();
        List<String> edited = new ArrayList<String>(done.withStatus("SKIP(user-modified"));
        edited.addAll(done.withStatus("UNCHANGED(your edits kept)"));
        edited.addAll(done.withStatus("KEPT"));
        List<String> unchanged = done.withStatus("UNCHANGED");
        int upToDate =
                unchanged.size() - done.withStatus("UNCHANGED(your edits kept)").size();
        // What the run would write: a file there whose text would change, or one not there.
        List<String> changed = new ArrayList<String>();
        List<String> missing = new ArrayList<String>();
        for (Map.Entry<File, String> w : done.written().entrySet()) {
            File f = w.getKey();
            if (!f.isFile()) {
                // A migration is counted on its own, whatever the project keeps.
                if (!runner.wouldMigrate.contains(runner.relative(f))) missing.add(runner.relative(f));
                continue;
            }
            String disk = readLf(f);
            if (disk == null || !withoutStamp(disk).equals(withoutStamp(w.getValue()))) {
                changed.add(runner.relative(f));
            } else {
                upToDate++;
            }
        }
        // A file not there is stale where the project keeps its generated sources in the tree - one of the
        // sources the generator owns (not a generate-once skeleton, which is committed either way) is there;
        // one whose build generates them gets them from that build.
        boolean keepsSources = false;
        for (String path : runner.produced) {
            if (keepsSources) break;
            if (!path.endsWith(".java") && !path.endsWith(".kt") && !path.endsWith(".ts")) continue;
            File f = new File(path);
            String text = f.isFile() ? readLf(f) : null;
            keepsSources = text != null && !owned(text);
        }
        boolean inTree = keepsSources;
        if (keepsSources) changed.addAll(missing);
        java.util.Collections.sort(changed);
        List<String> failures = io.elasticore.base.model.pub.rules.ModelCheck.failures();

        List<String> reasons = new ArrayList<String>();
        if (!generated) reasons.add("the generation failed");
        if (!failures.isEmpty()) reasons.add(failures.size() + " model check failure(s)");
        if (!changed.isEmpty()) reasons.add(changed.size() + " generated file(s) not up to date");
        if (!removed.isEmpty()) reasons.add(removed.size() + " generated file(s) the DSL no longer produces");
        if (!runner.wouldMigrate.isEmpty()) reasons.add(runner.wouldMigrate.size() + " migration(s) not written yet");
        if (!conflicts.isEmpty()) reasons.add(conflicts.size() + " file(s) with a conflict or an error");
        if (strict && warnings > 0) reasons.add(warnings + " DSL warning(s) (-Pstrict)");

        StringBuilder b = new StringBuilder("# elcoreValidate\n\n");
        b.append(reasons.isEmpty() ? "**Passed.**" : "**Failed:** " + String.join(", ", reasons) + ".")
                .append(" Nothing was written but this report.\n\n");
        if (!inTree && !missing.isEmpty()) {
            b.append("The project keeps no generated source in its tree (each build generates them): ")
                    .append(missing.size())
                    .append(" file(s) the run would write are not there and were not counted; the DSL, the"
                            + " generation and the generated files that are there were checked.\n\n");
        }
        if (!failures.isEmpty()) {
            b.append("## Model check failures\n\n");
            for (String f : failures)
                b.append("- ").append(f.replace("\n", " ")).append('\n');
            b.append('\n');
        }
        validateSection(b, "Not up to date - run ./gradlew elcore3 and commit", changed);
        validateSection(b, "No longer produced by the DSL - run ./gradlew elcore3 and commit", removed);
        validateSection(b, "Migrations the build would write - run ./gradlew elcore3 and commit", runner.wouldMigrate);
        validateSection(b, "Conflicts and errors", conflicts);
        validateSection(b, "Edited by you and left as they are (not a failure)", edited);
        // Neither a header nor a base in .elasticore/generated-base.zip: the build leaves them alone, and so
        // this check - a project whose base is not committed meets every generated file here.
        List<String> unchecked = new ArrayList<String>(done.withStatus("SKIP(no ElastiCORE header"));
        unchecked.addAll(done.withStatus("SKIP(not in the cache"));
        validateSection(
                b,
                "Not checked - no ElastiCORE header and no base in " + GeneratedCache.PATH + ", so yours" + " (commit "
                        + GeneratedCache.PATH + " with the generated files)",
                unchecked);
        if (!runner.notes.isEmpty()) {
            b.append("## Notes of the run\n\n");
            for (String n : runner.notes)
                b.append("- ").append(n.replace("\n", " ")).append('\n');
            b.append('\n');
        }
        if (!deprecated.isEmpty()) {
            b.append("## DSL no longer read since 3.1 - remove it (not a failure; -Pstrict does not count it)\n\n");
            for (String d : deprecated)
                b.append("- ").append(d.replace("\n", " ")).append('\n');
            b.append('\n');
        }
        b.append("Up to date: ")
                .append(Math.max(upToDate, 0))
                .append(" file(s). DSL warnings: ")
                .append(warnings)
                .append(strict ? " (fail with -Pstrict).\n" : " (they fail only with -Pstrict).\n");

        File report = new File(basePath, "build/elasticore/validate.md");
        String text = b.toString();
        System.out.println("[elcore3] validate (nothing was written): " + (reasons.isEmpty() ? "PASSED" : "FAILED"));
        for (String r : reasons) System.out.println("  - " + r);
        for (String f : changed) System.out.println("  stale: " + f);
        for (String f : removed) System.out.println("  no longer produced: " + f);
        for (String f : conflicts) System.out.println("  conflict or error: " + f);
        boolean written = MigrationPreview.write(report, text);
        if (written) {
            System.out.println("[elcore3] the report: " + report.getPath());
        } else {
            System.out.println(text);
        }
        // The same findings for a tool, from the same lists.
        String json = new ValidateJson()
                .messages("modelCheckFailure", "modelCheckFailures", failures, true, true)
                .files("stale", "stale", changed, true)
                .files("noLongerProduced", "noLongerProduced", removed, true)
                .files("migration", "migrations", runner.wouldMigrate, true)
                .files("conflict", "conflicts", conflicts, true)
                .messages("dslWarning", "dslWarnings", warned, strict, true)
                .files("edited", "edited", edited, false)
                .files("notChecked", "notChecked", unchecked, false)
                .messages("removedDsl", "removedDsl", deprecated, false, false)
                .messages("note", "notes", runner.notes, false, false)
                .count("upToDate", Math.max(upToDate, 0))
                .count("notCounted", inTree ? 0 : missing.size())
                .text(strict, generated, reasons);
        MigrationPreview.write(new File(basePath, "build/elasticore/validate.json"), json);
        if (reasons.isEmpty()) return 0;
        // For the build that ran it: the first model check failure in its words, or the reasons (issue 481).
        writeFailure(
                failures.isEmpty()
                        ? String.join(", ", reasons)
                        : failures.get(0) + (failures.size() > 1 ? " (and " + (failures.size() - 1) + " more)" : ""),
                written ? report : null);
        return 1;
    }

    /** A text without the //ecd: stamp line a 2.x-style file starts with. */
    static String withoutStamp(String text) {
        return text.startsWith("//ecd:") && text.indexOf('\n') >= 0 ? text.substring(text.indexOf('\n') + 1) : text;
    }

    private static void validateSection(StringBuilder b, String title, List<String> files) {
        if (files.isEmpty()) return;
        b.append("## ").append(title).append("\n\n");
        for (String f : files) b.append("- `").append(f).append("`\n");
        b.append('\n');
    }

    /**
     * The sources 2.x stamped that this run does not produce: they stay, as
     * removeStale leaves every stamp but its own generation's. A repository
     * among them is also gone from the domain's helper, so code that calls
     * helper.getXxx() for it breaks as well as code that names it.
     */
    private void findLeftBehind() {
        Map<File, String> twoX = new java.util.LinkedHashMap<File, String>();
        for (File dir : generatedDirs) {
            if (!ownsDirectory(dir)) continue;
            File[] files = FileOrder.list(dir);
            if (files == null) continue;
            for (File f : files) {
                String name = f.getName();
                if (!f.isFile() || !name.endsWith(".java")) continue;
                File c = canonical(f);
                if (produced.contains(c.getPath()) || produced.contains(f.getAbsolutePath())) continue;
                HashUtils.Response st = readStatus(f);
                if (st == null || st.getOldEcdLine() == null) continue;
                String version;
                try {
                    version = HashUtils.getVersion(st.getOldEcdLine());
                } catch (RuntimeException e) {
                    continue;
                }
                if (version == null || version.trim().startsWith("3")) continue;
                twoX.put(c, relative(f));
            }
        }
        java.util.Set<File> going = new java.util.HashSet<File>(twoX.keySet());
        for (File removed : preview.removedFiles()) going.add(canonical(removed));
        Map<File, String> sources = projectSources();
        for (Map.Entry<File, String> en : twoX.entrySet()) {
            preview.leftBehind(en.getValue(), usersOf(en.getKey(), sources, going));
        }
        // And what the build would remove: code of the developer's that uses it breaks.
        for (File removed : preview.removedFiles()) {
            preview.removedUsers(relative(removed), usersOf(removed, sources, going));
        }
    }

    /**
     * A generated XxxApiErrors and an advice of the application's that answers
     * every exception (Throwable, Exception, RuntimeException), both last in
     * line: Spring consults advice beans of the same order in no set order,
     * and the first one with a handler that matches answers - so the
     * application's catch-all could turn the generated controllers' 404 or 409
     * into its own 500. Said, with the line that settles it.
     */
    private void checkAdviceOrder() {
        Map<File, String> sources = projectSources();
        Map<String, String> byPath = new java.util.TreeMap<String, String>();
        for (Map.Entry<File, String> en : sources.entrySet()) byPath.put(relative(en.getKey()), en.getValue());
        for (String message : adviceOrderClashes(byPath)) {
            io.elasticore.base.util.ConsoleLog.printWarn(message);
            notes.add(message);
            if (preview != null) preview.note(message);
        }
    }

    /**
     * A String field with @Lob in the project's code, which the 3.0 code no
     * longer writes (clob is long text in the row): on PostgreSQL Hibernate
     * keeps such a value apart as a large object and the column holds only its
     * number, which SQL cannot read and ddl-auto=validate refuses against a text
     * column. Typically one added by hand to a 2.x file. Said, with the file.
     */
    private void checkStringLobs() {
        if (!v3 && !kotlin) return;
        Map<File, String> sources = projectSources();
        Map<String, String> byPath = new java.util.TreeMap<String, String>();
        for (Map.Entry<File, String> en : sources.entrySet()) byPath.put(relative(en.getKey()), en.getValue());
        for (String message : stringLobs(byPath)) {
            io.elasticore.base.util.ConsoleLog.printWarn(message);
            notes.add(message);
            if (preview != null) preview.note(message);
        }
    }

    private static final java.util.regex.Pattern STRING_LOB = java.util.regex.Pattern.compile(
            "@(?:jakarta\\.persistence\\.|javax\\.persistence\\.)?Lob\\b(?:\\s*\\(\\s*\\))?"
                    + "((?:\\s*@[\\w.]+(?:\\([^)]*\\))?)*)\\s*"
                    + "(?:(?:private|protected|public)\\s+)?(?:java\\.lang\\.)?String\\s+(\\w+)\\s*[;=]"
                    + "|@(?:jakarta\\.persistence\\.|javax\\.persistence\\.)?Lob\\b(?:\\s*\\(\\s*\\))?"
                    + "(?:\\s*@[\\w.:]+(?:\\([^)]*\\))?)*\\s*(?:(?:private|protected|public)\\s+)?va[rl]\\s+(\\w+)\\s*:"
                    + "\\s*String\\??");

    /** The messages for String fields with @Lob, by relative path. */
    static java.util.List<String> stringLobs(Map<String, String> sources) {
        java.util.List<String> out = new ArrayList<String>();
        for (Map.Entry<String, String> en : sources.entrySet()) {
            String text = withoutComments(en.getValue());
            java.util.regex.Matcher m = STRING_LOB.matcher(text);
            java.util.List<String> fields = new ArrayList<String>();
            while (m.find()) fields.add(m.group(2) != null ? m.group(2) : m.group(3));
            if (fields.isEmpty()) continue;
            out.add("[elcore3] " + en.getKey() + ": " + String.join(", ", fields) + " - a String with @Lob. On"
                    + " PostgreSQL Hibernate keeps it apart as a large object and the column holds only its number"
                    + " (oid), which SQL cannot read and ddl-auto=validate refuses against a text column. The DSL's"
                    + " text or clob keeps the value in the row: remove the @Lob, and move the rows it wrote"
                    + " (elasticore-migration-guide.md).");
        }
        return out;
    }

    private static final java.util.regex.Pattern ADVICE =
            java.util.regex.Pattern.compile("@(?:Rest)?ControllerAdvice\\b");
    private static final java.util.regex.Pattern CATCH_ALL = java.util.regex.Pattern.compile(
            "@ExceptionHandler\\s*\\([^)]*\\b(?:java\\.lang\\.)?(?:Throwable|Exception|RuntimeException)(?:\\.class|::class)");
    private static final java.util.regex.Pattern ORDER = java.util.regex.Pattern.compile("@Order\\s*\\(([^)]*)\\)");

    /** The messages for advice of the application's that tie with a generated one; by relative path. */
    static java.util.List<String> adviceOrderClashes(Map<String, String> sources) {
        java.util.List<String> generated = new ArrayList<String>();
        java.util.List<String> catchAll = new ArrayList<String>();
        for (Map.Entry<String, String> en : sources.entrySet()) {
            String path = en.getKey();
            String text = withoutComments(en.getValue());
            if (!ADVICE.matcher(text).find() || !lastInLine(text)) continue;
            String name = baseName(new File(path));
            if (name.endsWith("ApiErrors") && text.contains("RequestShapeErrors")) {
                generated.add(path);
            } else if (CATCH_ALL.matcher(text).find()) {
                catchAll.add(path);
            }
        }
        java.util.List<String> out = new ArrayList<String>();
        if (generated.isEmpty()) return out;
        for (String c : catchAll) {
            out.add("[elcore3] " + c + " answers every exception and is last in line, as "
                    + String.join(", ", generated) + " is: Spring consults the two in no set order, so it may answer"
                    + " the generated controllers' 404 / 409 / 400 with its own. Give each generated ApiErrors"
                    + " @Order(Ordered.LOWEST_PRECEDENCE - 1), or this advice an @Order of its own after that"
                    + " (elasticore-rule-guide.md, API error responses).");
        }
        return out;
    }

    /**
     * A migration check's: by DTO class, its fields the 3.0 mapper does not
     * copy to the entity because the server sets them - @readonly / @noinput,
     * on the entity's field (every DTO of it) or on the DTO's own (issue 487).
     */
    private final Map<String, java.util.Set<String>> serverSetFields =
            new java.util.TreeMap<String, java.util.Set<String>>();

    /** The DTO's fields this mapper section took the reverse write of away for being @readonly / @noinput. */
    private void noteServerSet(String dtoName, EntitySpec spec, SourceCode code) {
        List<io.elasticore.base.model.pub.rules.FieldSpec> fields =
                new ArrayList<io.elasticore.base.model.pub.rules.FieldSpec>(
                        spec.allFields().isEmpty() ? spec.fields() : spec.allFields());
        fields.addAll(spec.dtoFields());
        for (io.elasticore.base.model.pub.rules.FieldSpec f : fields) {
            if (!io.elasticore.base.model.pub.rules.base.WriteGuardRules.serverSet(f)
                    || !code.isSystemManaged(f.name())) continue;
            java.util.Set<String> names = serverSetFields.get(dtoName);
            if (names == null) {
                names = new java.util.TreeSet<String>();
                serverSetFields.put(dtoName, names);
            }
            names.add(f.name());
        }
    }

    /**
     * The first 3.0 build of a project 2.x generated (issue 487): code of the
     * developer's that sets a @readonly / @noinput field on a DTO - which the
     * 2.x mapper copied to the entity, so save / update stored it, and the 3.0
     * mapper does not. Read off the files as they are; in a file 2.x generated,
     * only the lines the code 2.x generates for it does not have.
     */
    private void checkServerSetWrites() {
        if (upgradeBases == null || serverSetFields.isEmpty()) return;
        Map<String, String> sources = new java.util.TreeMap<String, String>();
        Map<String, String> bases = new java.util.TreeMap<String, String>();
        for (Map.Entry<File, String> en : projectSources().entrySet()) {
            File f = en.getKey();
            // The file as it is: for one the build would write, the sources hold what it would leave.
            String disk = preview.written().containsKey(f) ? readLf(f) : en.getValue();
            if (disk == null) continue;
            String rel = relative(f);
            String base = upgradeBases.get(rel);
            // Stamped by 2.x, and not what its code of today generates: no base to tell its lines from.
            if (base == null && disk.startsWith("//ecd:")) continue;
            sources.put(rel, disk);
            if (base != null) bases.put(rel, base);
        }
        for (String message : serverSetWrites(serverSetFields, sources, bases)) {
            io.elasticore.base.util.ConsoleLog.printWarn(message);
            notes.add(message);
            preview.note(message);
        }
    }

    /**
     * The messages for setters of server-set fields called on a DTO: by
     * relative path, the fields of each DTO class, the sources, and - for a
     * file 2.x generated - the code 2.x generates for it, whose lines are not
     * the developer's. A call counts on a variable the source declares of the
     * DTO's type: Java dto.setDeptCd( and Kotlin dto.deptCd = . By name, so
     * each is a line to check.
     */
    static java.util.List<String> serverSetWrites(
            Map<String, java.util.Set<String>> fieldsByDto, Map<String, String> sources, Map<String, String> bases) {
        // Per DTO, once: how a source declares a variable of it, and which field each setter name sets.
        Map<String, java.util.regex.Pattern[]> declarations =
                new java.util.HashMap<String, java.util.regex.Pattern[]>();
        Map<String, Map<String, String>> setters = new java.util.HashMap<String, Map<String, String>>();
        for (Map.Entry<String, java.util.Set<String>> dto : fieldsByDto.entrySet()) {
            declarations.put(dto.getKey(), declarationsOf(dto.getKey()));
            Map<String, String> bySetter = new java.util.HashMap<String, String>();
            for (String field : dto.getValue()) {
                bySetter.put(Character.toUpperCase(field.charAt(0)) + field.substring(1), field);
            }
            setters.put(dto.getKey(), bySetter);
        }
        java.util.List<String> out = new ArrayList<String>();
        for (Map.Entry<String, String> src : sources.entrySet()) {
            String text = null;
            String[] lines = null;
            java.util.Set<String> generated = null;
            for (Map.Entry<String, java.util.Set<String>> dto : fieldsByDto.entrySet()) {
                // A source that never names the DTO declares no variable of it.
                if (src.getValue().indexOf(dto.getKey()) < 0) continue;
                if (text == null) {
                    text = blankComments(src.getValue());
                    lines = text.split("\n", -1);
                    generated = linesOf(bases.get(src.getKey()));
                }
                java.util.Set<String> variables = variablesOf(declarations.get(dto.getKey()), text);
                if (variables.isEmpty()) continue;
                Map<String, String> bySetter = setters.get(dto.getKey());
                java.util.List<String> fieldNames = new ArrayList<String>();
                for (String field : dto.getValue()) fieldNames.add(java.util.regex.Pattern.quote(field));
                java.util.List<String> setterNames = new ArrayList<String>();
                for (String setter : bySetter.keySet()) setterNames.add(java.util.regex.Pattern.quote(setter));
                // dto.setDeptCd( or dto.deptCd = , for every field of the DTO at once.
                java.util.regex.Pattern sets = java.util.regex.Pattern.compile("\\b(?:" + String.join("|", variables)
                        + ")\\s*\\.\\s*(?:set(" + String.join("|", setterNames) + ")\\s*\\(|("
                        + String.join("|", fieldNames) + ")\\s*=(?!=))");
                java.util.List<String> hits = new ArrayList<String>();
                for (int i = 0; i < lines.length; i++) {
                    if (generated.contains(lines[i].trim())) continue;
                    java.util.regex.Matcher m = sets.matcher(lines[i]);
                    while (m.find()) {
                        hits.add((m.group(1) != null ? bySetter.get(m.group(1)) : m.group(2)) + " (line " + (i + 1)
                                + ")");
                    }
                }
                if (hits.isEmpty()) continue;
                out.add("[elcore3] " + src.getKey() + ": sets " + String.join(", ", hits) + " on a " + dto.getKey()
                        + " - @readonly / @noinput, which the 3.0 code does not copy from a DTO to the entity: save"
                        + " and update no longer store what is set there. Check each; a value the server decides"
                        + " goes on the entity, in the service's beforeSave(entity, request)"
                        + " (elasticore-migration-guide.md).");
            }
        }
        return out;
    }

    /** How a source declares a variable of a type: Java "Dto name" and var name = new Dto, Kotlin name: Dto and = Dto(. */
    private static java.util.regex.Pattern[] declarationsOf(String type) {
        String t = java.util.regex.Pattern.quote(type);
        return new java.util.regex.Pattern[] {
            java.util.regex.Pattern.compile("\\b" + t + "(?:\\s*<[^<>]*>)?\\s+([A-Za-z_$][\\w$]*)\\s*[=;,):]"),
            java.util.regex.Pattern.compile("\\bvar\\s+([A-Za-z_$][\\w$]*)\\s*=\\s*new\\s+" + t + "\\b"),
            java.util.regex.Pattern.compile("\\b([A-Za-z_][\\w]*)\\s*:\\s*" + t + "\\b(?!\\s*\\()"),
            java.util.regex.Pattern.compile("\\bva[lr]\\s+([A-Za-z_][\\w]*)\\s*=\\s*" + t + "\\s*\\(")
        };
    }

    /** The names a source declares by these patterns, quoted for a pattern. */
    private static java.util.Set<String> variablesOf(java.util.regex.Pattern[] declarations, String text) {
        java.util.Set<String> names = new java.util.TreeSet<String>();
        for (java.util.regex.Pattern declaration : declarations) {
            java.util.regex.Matcher m = declaration.matcher(text);
            while (m.find()) names.add(java.util.regex.Pattern.quote(m.group(1)));
        }
        return names;
    }

    /** The lines of a text, trimmed - those of the code 2.x generates for a file; none for null. */
    private static java.util.Set<String> linesOf(String text) {
        java.util.Set<String> lines = new java.util.HashSet<String>();
        if (text != null) {
            for (String l : text.replace("\r\n", "\n").split("\n", -1)) lines.add(l.trim());
        }
        return lines;
    }

    /** The source with its comments blanked, their line breaks kept: a line number stays the line's. */
    private static String blankComments(String text) {
        java.util.regex.Matcher m = COMMENT.matcher(text);
        StringBuilder b = new StringBuilder();
        int last = 0;
        while (m.find()) {
            String breaks = m.group().replaceAll("[^\\n]", "");
            b.append(text, last, m.start()).append(breaks.isEmpty() ? " " : breaks);
            last = m.end();
        }
        return b.append(text.substring(last)).toString();
    }

    /**
     * A migration check whose run writes a new XxxApiErrors (issue 486): the
     * advice classes of the application's that cover the package it answers
     * for and come after it - no @Order, or the lowest. For the controllers
     * there, the application's own among them, the generated one then answers
     * first, and the status and body a client reads change. Said, with the two
     * ways out.
     */
    private void checkNewApiErrors() {
        Map<String, String> written = new java.util.TreeMap<String, String>();
        for (Map.Entry<File, String> w : preview.written().entrySet()) {
            if (!w.getKey().isFile()) written.put(relative(w.getKey()), w.getValue());
        }
        Map<String, String> byPath = new java.util.TreeMap<String, String>();
        for (Map.Entry<File, String> en : projectSources().entrySet()) byPath.put(relative(en.getKey()), en.getValue());
        for (String message : answeredBefore(written, byPath)) {
            io.elasticore.base.util.ConsoleLog.printWarn(message);
            notes.add(message);
            preview.note(message);
        }
    }

    /**
     * The messages for advice of the application's that a generated ApiErrors
     * the run writes anew answers before, one for each advice: by relative
     * path, the files the run writes that are not there yet, and the project's
     * sources. An advice counts when it is in src/main (Spring Boot leaves a
     * test's out of its scan), handles an exception (@ExceptionHandler, or a
     * ResponseEntityExceptionHandler), comes after the generated one or ties
     * with it, and covers its package - or may: a scope not written out as
     * names cannot be read here.
     */
    static java.util.List<String> answeredBefore(Map<String, String> written, Map<String, String> sources) {
        // Each new generated advice: its name, path and package.
        java.util.List<String[]> generated = new ArrayList<String[]>();
        for (Map.Entry<String, String> g : written.entrySet()) {
            String name = baseName(new File(g.getKey()));
            if (!name.endsWith("ApiErrors")) continue;
            String text = withoutComments(g.getValue());
            if (!text.contains("RequestShapeErrors") || !ADVICE.matcher(text).find()) continue;
            generated.add(new String[] {name, g.getKey(), quotedPackageOf(g.getValue())});
        }
        java.util.List<String> out = new ArrayList<String>();
        if (generated.isEmpty()) return out;
        for (Map.Entry<String, String> s : sources.entrySet()) {
            String path = s.getKey();
            if (!("/" + path.replace('\\', '/')).contains("/src/main/")
                    || !s.getValue().contains("ControllerAdvice")) {
                continue;
            }
            String own = withoutComments(s.getValue());
            java.util.regex.Matcher advice = ADVICE_ARGUMENTS.matcher(own);
            if (!advice.find()) continue;
            String ownName = baseName(new File(path));
            // Another domain's generated one: one of the same order, not the application's.
            if (ownName.endsWith("ApiErrors") && own.contains("RequestShapeErrors")) continue;
            // A body envelope or a binder only: it answers no exception, so nothing changes for it.
            if (!own.contains("@ExceptionHandler")
                    && !EXCEPTION_HANDLER_BASE.matcher(own).find()) continue;
            int order = orderAgainstGenerated(own);
            if (order == ORDERED_BEFORE) continue;
            java.util.List<String[]> covered = new ArrayList<String[]>();
            java.util.List<String[]> mayCover = new ArrayList<String[]>();
            for (String[] g : generated) {
                Scope scope = covers(advice.group(1), own, g[2]);
                if (scope == Scope.COVERS) covered.add(g);
                else if (scope == Scope.MAY) mayCover.add(g);
            }
            boolean may = covered.isEmpty();
            java.util.List<String[]> met = may ? mayCover : covered;
            if (met.isEmpty()) continue;
            out.add(answeredBeforeMessage(path, ownName, order == TIED, may, met));
        }
        return out;
    }

    /** The note for one advice of the application's and the new generated ones it meets: name, path, package. */
    private static String answeredBeforeMessage(
            String path, String ownName, boolean tied, boolean may, java.util.List<String[]> met) {
        boolean one = met.size() == 1;
        java.util.Set<String> packages = new java.util.LinkedHashSet<String>();
        java.util.List<String> adds = new ArrayList<String>();
        for (String[] g : met) {
            packages.add(g[2]);
            adds.add(g[0] + (one ? " there" : "") + " (" + g[1] + ")");
        }
        String it = one ? "it" : "they";
        String handles = one ? "it handles" : "they handle";
        String its = one ? "its" : "their";
        return "[elcore3] " + path + ": an advice of yours "
                + (tied
                        ? "at @Order(Ordered.LOWEST_PRECEDENCE - 1), the generated advice's own order,"
                        : "with no @Order (or the lowest)")
                + " that " + (may ? "may cover " : "covers ") + String.join(", ", packages)
                + (may ? " (its scope is not written out as package or class names)" : "")
                + ". This build adds " + String.join(", ", adds) + (one ? "" : " there")
                + " at @Order(Ordered.LOWEST_PRECEDENCE - 1): for the controllers in "
                + (one ? met.get(0)[2] : "those packages") + " and below, yours too, "
                + (tied
                        ? "the two orders are the same and Spring consults the advice in no set order, so the"
                                + " exceptions " + handles + " - not found, conflicts, invalid values - may get " + its
                        : it + (one ? " answers" : " answer") + " first, so the exceptions " + handles
                                + " - not found, conflicts, invalid values - get " + its)
                + " status and problem body, not yours. To keep yours, give " + ownName
                + " @Order(Ordered.LOWEST_PRECEDENCE - 2), or switch the generated file" + (one ? "" : "s")
                + " off with suppress: [spring-api-errors] (elasticore-migration-guide.md).";
    }

    /** An advice annotation and what is inside its parentheses (group 1, null without). */
    private static final java.util.regex.Pattern ADVICE_ARGUMENTS = java.util.regex.Pattern.compile(
            "@(?:org\\.springframework\\.web\\.bind\\.annotation\\.)?(?:Rest)?ControllerAdvice\\b"
                    + "(?:\\s*\\(([^)]*)\\))?");

    /** An advice that handles exceptions by extending Spring MVC's base class, Java or Kotlin. */
    private static final java.util.regex.Pattern EXCEPTION_HANDLER_BASE =
            java.util.regex.Pattern.compile("(?:\\bextends|:)\\s*(?:[\\w.]+\\.)?ResponseEntityExceptionHandler\\b");

    private static final java.util.regex.Pattern QUOTED_NAME = java.util.regex.Pattern.compile("\"([\\w.]+)\"");
    private static final java.util.regex.Pattern CLASS_NAME =
            java.util.regex.Pattern.compile("([\\w.$]+)\\s*(?:\\.class|::class)");

    /** The attributes of @RestControllerAdvice / @ControllerAdvice that select controllers; name does not. */
    private static final java.util.Set<String> SELECTORS = new java.util.HashSet<String>(
            java.util.Arrays.asList("value", "basePackages", "basePackageClasses", "assignableTypes", "annotations"));

    /** Whether an advice answers for the controllers of a package: yes, no, or it may - its scope is not names. */
    private enum Scope {
        COVERS,
        MAY,
        NOT
    }

    /**
     * Whether an advice with these arguments answers for controllers in the
     * package or below it. Spring takes a controller any selector names: its
     * package (basePackages, value, basePackageClasses - one over the package
     * or under it), its type (assignableTypes - read as the package of the
     * type), or an annotation it carries (RestController, Controller). With no
     * selector, or only empty ones, every controller. A selector whose value is
     * not a name - a constant - may cover it.
     */
    private static Scope covers(String arguments, String source, String pkg) {
        if (arguments == null || arguments.trim().isEmpty()) return Scope.COVERS;
        boolean selects = false;
        boolean unread = false;
        for (String part : topLevel(arguments)) {
            int eq = part.indexOf('=');
            String key = eq < 0 ? "value" : part.substring(0, eq).trim();
            if (!SELECTORS.contains(key)) continue;
            String value = (eq < 0 ? part : part.substring(eq + 1)).trim();
            String inner = value.replaceAll("^(?:arrayOf\\s*\\(|[\\[{])", "")
                    .replaceAll("[)\\]}]$", "")
                    .trim();
            for (String item : topLevel(inner)) {
                selects = true;
                boolean names = key.equals("value") || key.equals("basePackages");
                java.util.regex.Matcher m = (names ? QUOTED_NAME : CLASS_NAME).matcher(item);
                if (!m.matches()) {
                    unread = true;
                } else if (names || key.equals("basePackageClasses")) {
                    String p = names ? m.group(1) : packageOfClass(m.group(1), source);
                    if (p.equals(pkg) || pkg.startsWith(p + ".") || p.startsWith(pkg + ".")) return Scope.COVERS;
                } else if (key.equals("assignableTypes")) {
                    String p = packageOfClass(m.group(1), source);
                    if (p.equals(pkg) || p.startsWith(pkg + ".")) return Scope.COVERS;
                } else {
                    String simple = m.group(1).substring(m.group(1).lastIndexOf('.') + 1);
                    if (simple.equals("RestController") || simple.equals("Controller")) return Scope.COVERS;
                }
            }
        }
        if (!selects) return Scope.COVERS;
        return unread ? Scope.MAY : Scope.NOT;
    }

    /** The parts of an annotation's arguments between the commas outside braces, brackets and parentheses. */
    private static java.util.List<String> topLevel(String arguments) {
        java.util.List<String> parts = new ArrayList<String>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < arguments.length(); i++) {
            char c = arguments.charAt(i);
            if (c == '{' || c == '[' || c == '(') depth++;
            else if (c == '}' || c == ']' || c == ')') depth--;
            else if (c == ',' && depth == 0) {
                parts.add(arguments.substring(start, i));
                start = i + 1;
            }
        }
        parts.add(arguments.substring(start));
        java.util.List<String> out = new ArrayList<String>();
        for (String p : parts) if (!p.trim().isEmpty()) out.add(p.trim());
        return out;
    }

    /** The package of a class a source names: its full name, its import, or the source's own package. */
    private static String packageOfClass(String reference, String source) {
        int dot = reference.lastIndexOf('.');
        if (dot > 0 && Character.isLowerCase(reference.charAt(0))) return reference.substring(0, dot);
        java.util.regex.Matcher imported = java.util.regex.Pattern.compile(
                        "(?m)^\\s*import\\s+([\\w.]+)\\." + java.util.regex.Pattern.quote(reference) + "\\s*;?\\s*$")
                .matcher(source);
        return imported.find() ? imported.group(1) : quotedPackageOf(source);
    }

    private static final java.util.regex.Pattern CLASS_DECLARATION =
            java.util.regex.Pattern.compile("(?<![.:\\w])(?:class|object)\\s+[A-Za-z_$]");
    private static final java.util.regex.Pattern COMMENT =
            java.util.regex.Pattern.compile("/\\*.*?\\*/|//[^\\n]*", java.util.regex.Pattern.DOTALL);

    /**
     * The source without its comments, so a word in a comment - "in this
     * class", "with no @Order (...)" - is not read as the declaration.
     */
    static String withoutComments(String text) {
        return COMMENT.matcher(text).replaceAll(" ");
    }

    /** No @Order on the class, or the lowest precedence: last in line. */
    private static boolean lastInLine(String text) {
        return orderAgainstGenerated(text) == LAST;
    }

    /** Where an advice stands against a generated ApiErrors (LOWEST_PRECEDENCE - 1). */
    private static final int LAST = 1;

    private static final int TIED = 0;
    private static final int ORDERED_BEFORE = -1;

    /**
     * Where an advice's order puts it against a generated ApiErrors: LAST (no
     * order annotation, or the lowest), TIED (LOWEST_PRECEDENCE - 1, the
     * generated one's: Spring consults the two in no set order), or
     * ORDERED_BEFORE - another order, or one the source does not write as an
     * order annotation (a priority, Ordered implemented), which is taken as
     * the developer's choice.
     */
    private static int orderAgainstGenerated(String text) {
        java.util.regex.Matcher cls = CLASS_DECLARATION.matcher(text);
        boolean declared = cls.find();
        String head = declared ? text.substring(0, cls.start()) : text;
        if (head.contains("@Priority")) return ORDERED_BEFORE;
        if (declared) {
            int body = text.indexOf('{', cls.start());
            String declaration = text.substring(cls.start(), body < 0 ? text.length() : body);
            if (java.util.regex.Pattern.compile("\\bOrdered\\b")
                    .matcher(declaration)
                    .find()) return ORDERED_BEFORE;
        }
        java.util.regex.Matcher m = ORDER.matcher(head);
        String order = null;
        while (m.find()) order = m.group(1).replace(" ", "");
        if (order == null) return LAST;
        if (order.endsWith("LOWEST_PRECEDENCE")
                || order.endsWith(String.valueOf(Integer.MAX_VALUE))
                || order.endsWith("Integer.MAX_VALUE")) {
            return LAST;
        }
        if (order.endsWith("LOWEST_PRECEDENCE-1")
                || order.endsWith(String.valueOf(Integer.MAX_VALUE - 1))
                || order.endsWith("Integer.MAX_VALUE-1")) {
            return TIED;
        }
        return ORDERED_BEFORE;
    }

    private void keptInUse(String rel, File user) {
        String message = "[elcore3] " + rel + " is no longer generated, but " + relative(user)
                + " still uses it - kept; it goes on a later run once nothing uses it.";
        io.elasticore.base.util.ConsoleLog.printWarn(message);
        notes.add(message);
    }

    /** The Java and Kotlin sources under src of the project and its modules, by canonical file. */
    private Map<File, String> projectSources() {
        if (heldSources != null) return heldSources;
        java.util.Set<File> roots = new java.util.LinkedHashSet<File>();
        roots.add(canonical(new File(projectRoot, "src")));
        if (domainRoot != null) roots.add(canonical(new File(domainRoot, "src")));
        for (String r : moduleRoots.values()) roots.add(canonical(new File(r, "src")));
        Map<File, String> sources = new java.util.LinkedHashMap<File, String>();
        for (File root : roots) {
            if (!root.isDirectory()) continue;
            try (java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files.walk(root.toPath())) {
                java.util.Iterator<java.nio.file.Path> it = walk.iterator();
                while (it.hasNext()) {
                    File f = it.next().toFile();
                    String n = f.getName();
                    if (!f.isFile() || !(n.endsWith(".java") || n.endsWith(".kt"))) continue;
                    File c = canonical(f);
                    if (sources.containsKey(c)) continue;
                    String text = readLf(f);
                    if (text != null) sources.put(c, text);
                }
            } catch (IOException | java.io.UncheckedIOException e) {
                // what could be read is used; a source missed only lets a file go
            }
        }
        // A migration check wrote nothing: a source is what the build would leave in it.
        if (preview != null) {
            for (Map.Entry<File, String> w : preview.written().entrySet()) {
                if (sources.containsKey(w.getKey())) sources.put(w.getKey(), w.getValue());
            }
        }
        return sources;
    }

    /**
     * A migration check's sources once nothing more is written or removed: the
     * checks that follow the generation read them from here, not each from
     * the disk again. Null until then.
     */
    private Map<File, String> heldSources;

    /**
     * The sources that use a class: name it, or - for a repository - call
     * the domain helper's getter of it (helper.getCode()), which goes with it.
     */
    java.util.List<String> usersOf(File file, Map<File, String> sources, java.util.Set<File> going) {
        File f = canonical(file);
        String cls = baseName(f);
        java.util.regex.Pattern names =
                java.util.regex.Pattern.compile("\\b" + java.util.regex.Pattern.quote(cls) + "\\b");
        java.util.regex.Pattern getter = cls.endsWith("Repository")
                ? java.util.regex.Pattern.compile(
                        "\\.get" + java.util.regex.Pattern.quote(cls.substring(0, cls.length() - "Repository".length()))
                                + "\\(\\)")
                : null;
        String own = sources.get(f);
        if (own == null) own = readLf(f);
        String pkg = own == null ? "" : packageOf(own);
        // helper.getCode() counts in a source that names a domain helper, not order.getCode() anywhere.
        java.util.regex.Pattern helper = java.util.regex.Pattern.compile("\\w+RepositoryHelper\\b");
        java.util.Set<String> users = new java.util.TreeSet<String>();
        for (Map.Entry<File, String> src : sources.entrySet()) {
            if (src.getKey().equals(f) || going.contains(src.getKey())) continue;
            String t = src.getValue();
            // A name counts where the source can see the class, as stillUsed reads it.
            boolean named = names.matcher(t).find()
                    && (pkg.equals(packageOf(t))
                            || (!pkg.isEmpty() && (t.contains(pkg + "." + cls) || t.contains("import " + pkg + ".*"))));
            boolean called = getter != null
                    && getter.matcher(t).find()
                    && helper.matcher(t).find();
            if (named || called) users.add(relative(src.getKey()));
        }
        return new ArrayList<String>(users);
    }

    private static String packageOf(String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^\\s*package\\s+([\\w.]+)").matcher(text);
        return m.find() ? m.group(1) : "";
    }

    private static File canonical(File f) {
        try {
            return f.getCanonicalFile();
        } catch (IOException e) {
            return f.getAbsoluteFile();
        }
    }

    private boolean ownsDirectory(File dir) {
        String d = dir.getAbsolutePath().replace('\\', '/');
        java.util.List<String> roots = new java.util.ArrayList<String>();
        roots.add(new File(projectRoot).getAbsolutePath());
        if (domainRoot != null) roots.add(new File(domainRoot).getAbsolutePath());
        for (String r : moduleRoots.values()) roots.add(new File(r).getAbsolutePath());
        // Without a module list, a redirected module is someone else's too.
        boolean multiModule = !moduleRoots.isEmpty();
        String project = roots.get(0).replace('\\', '/');
        for (String r : roots) {
            String root = r.replace('\\', '/');
            if (!multiModule && !root.equals(project)) continue;
            if (!d.startsWith(root + "/")) continue;
            // A module nested inside the project root is only the project's
            // when the run knows the modules.
            if (!multiModule && root.equals(project)) {
                String rest = d.substring(root.length() + 1);
                if (!rest.startsWith("src/")) return false;
            }
            return true;
        }
        return false;
    }

    /** Whether f is XxxBase and a kept Xxx beside it still extends it. */
    static boolean stillExtended(File f) {
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        String cls = name.substring(0, dot);
        if (!cls.endsWith("Base")) return false;
        File sibling = new File(f.getParentFile(), cls.substring(0, cls.length() - 4) + name.substring(dot));
        if (!sibling.isFile()) return false;
        try {
            String s = new String(java.nio.file.Files.readAllBytes(sibling.toPath()), StandardCharsets.UTF_8);
            return s.contains("extends " + cls) || s.contains(": " + cls + "(");
        } catch (IOException e) {
            return true;
        }
    }

    private String relative(File f) {
        String p = f.getAbsolutePath().replace('\\', '/');
        String root = new File(projectRoot).getAbsolutePath().replace('\\', '/');
        if (p.startsWith(root + "/")) return p.substring(root.length() + 1);
        // A canonical file (stillUsed's) under a root given another way: through
        // a link, /var for /private/var on macOS, an 8.3 short name on Windows.
        String c = canonical(f).getPath().replace('\\', '/');
        String croot = canonical(new File(projectRoot)).getPath().replace('\\', '/');
        return c.startsWith(croot + "/") ? c.substring(croot.length() + 1) : p;
    }

    /** What was generated last (elasticore.merge), or null when the project does not merge. */
    private GeneratedCache cache;

    /** A validation, a migration check or a listing: the base is read, never saved. */
    private boolean readOnly;

    /** The run of this JVM that holds a cache, for run() to save it whatever ends the run. */
    private static RulesGenRunner merging;

    /** While twoXBases runs: what each file would be, by cache key, instead of writing it. */
    private static Map<String, String> captured;

    /**
     * elcoreMigrationCheck: the next build - the first 3.0 build of a project
     * 2.x generated, or the 3.1 build of one 3.x generated (issue 406) - run
     * with nothing written - no source, no delete, no cache, no DDL - and a
     * report of what it would do (build/elasticore/migration-check.md).
     */
    static final String PROP_MIGRATION_CHECK = "elasticore.migration.check";

    /**
     * elcoreValidate: the build as configured, run with nothing written, failing
     * when the DSL does not pass or the project's generated files are not what
     * the DSL generates now (build/elasticore/validate.md). For a CI step.
     */
    static final String PROP_VALIDATE = "elasticore.validate";

    /** With elcoreValidate: a DSL warning fails it too (-Pstrict). */
    static final String PROP_VALIDATE_STRICT = "elasticore.validate.strict";

    /**
     * Where elcoreMigrationCheck and elcoreValidate write, when they fail, the
     * first reason and the report's path - one line each - for the Gradle
     * plugin to fail the task with, rather than with the exit value alone
     * (issue 481). Unset, nothing is written.
     */
    static final String PROP_FAILURE_FILE = "elasticore.failure.file";

    /**
     * Why a migration check failed after the generation succeeded - a file the
     * checks that follow could not read: the first note said since then, or
     * the count when there is none.
     */
    static String afterTheGeneration(int failed, List<String> notes, int from) {
        return notes.size() > from ? notes.get(from) : failed + " file(s) could not be checked after the generation";
    }

    /** Writes why the check failed where the build asked for it (PROP_FAILURE_FILE); report null: none written. */
    private static void writeFailure(String reason, File report) {
        String path = System.getProperty(PROP_FAILURE_FILE);
        if (path == null || path.trim().isEmpty()) return;
        MigrationPreview.write(
                new File(path.trim()),
                reason.replace("\r", "").replace('\n', ' ') + "\n" + (report == null ? "" : report.getPath()) + "\n");
    }

    /** While the migration check runs: what the run would do, gathered instead of done. */
    private static MigrationPreview preview;

    /** For a project moving from the code 2.x generates: that code, by cache key - bases to confirm by hash. */
    private Map<String, String> upgradeBases;

    /**
     * The code 2.x generates for this project as its model is now, by cache
     * key: a run of the 2.x bundle inside this run that writes nothing. Its
     * texts are bases only where a stamp's hash says so (confirmedBase) - the
     * code a 2.x project was generated with, before the developer edited it.
     */
    private static Map<String, String> twoXBases() {
        String[] keys = {
            "elasticore.rules.v2",
            "elasticore.rules.v3",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.merge",
            "elasticore.ddl.databases",
            "elasticore.ddl.migration",
            "elasticore.ddl.only",
            io.elasticore.base.model.pub.rules.schema.DdlConfig.ERD,
            io.elasticore.base.model.pub.rules.schema.DdlConfig.ERD_WITH_DDL,
            "elasticore.rules.ts",
            "elasticore.rules.kt",
            "elasticore.rules.list",
            // the bases are what 2.x wrote, with its own package names
            RuntimePackages.PROPERTY,
            // a migration check's: the bases are the 2.x code, generated as the 2.x code
            PROP_MIGRATION_CHECK,
            PROP_VALIDATE,
            PROP_VALIDATE_STRICT
        };
        Map<String, String> saved = new java.util.HashMap<String, String>();
        for (String k : keys) saved.put(k, System.getProperty(k));
        Object logs = io.elasticore.base.util.ConsoleLog.snapshot();
        List<String> failures = io.elasticore.base.model.pub.rules.ModelCheck.failures();
        java.io.PrintStream out = System.out;
        java.io.PrintStream err = System.err;
        Map<String, String> found = new java.util.HashMap<String, String>();
        try {
            for (String k : keys) System.clearProperty(k);
            System.setProperty("elasticore.rules.v2", "true");
            System.setProperty("elasticore.merge", "false");
            java.io.PrintStream quiet = new java.io.PrintStream(new java.io.ByteArrayOutputStream());
            System.setOut(quiet);
            System.setErr(quiet);
            captured = found;
            generateAll(new String[0]);
        } catch (RuntimeException e) {
            found.clear();
        } finally {
            captured = null;
            System.setOut(out);
            System.setErr(err);
            for (String k : keys) {
                if (saved.get(k) == null) System.clearProperty(k);
                else System.setProperty(k, saved.get(k));
            }
            io.elasticore.base.util.ConsoleLog.restore(logs);
            io.elasticore.base.model.pub.rules.ModelCheck.reset();
            for (String f : failures) io.elasticore.base.model.pub.rules.ModelCheck.failSaid(f);
            SpecFactory.applicationSignIns(-1, null);
            SpecFactory.compatibleServer(false);
            // Said once per run: what that run said, this one says again.
            io.elasticore.base.model.pub.rules.SourceCode.resetWarnings();
        }
        return found;
    }

    /** The cache entries this run wrote or kept - the rest are stale after a whole run. */
    private final java.util.Set<String> mergedKeys = new java.util.HashSet<String>();

    /** Sources this merging run left to their stamp: edited, and their base not confirmed. */
    private final java.util.Set<String> stampKept = new java.util.TreeSet<String>();

    /** Sources a merging run found without a stamp and outside the cache: no base, so left as they are. */
    private final java.util.Set<String> unbased = new java.util.TreeSet<String>();

    /** How the merge went, for the summary: merged with edits, edits kept as they are, conflicts. */
    private int mergedWithEdits;
    private int keptAsYours;
    private int conflicts;

    /**
     * Whether this run merges: the 3.0 code does unless the build said
     * merge = false (elasticore.merge); the code 2.x generates keeps its
     * stamps, and stays byte for byte what 2.x wrote, unless it was asked.
     */
    static boolean merges(boolean v3, boolean kotlin) {
        String said = System.getProperty("elasticore.merge");
        if (said == null || said.trim().isEmpty()) return v3 || kotlin;
        return Boolean.parseBoolean(said.trim());
    }

    /**
     * Whether a file is merged as text rather than as a source: every file
     * but the Java and Kotlin sources, which mergesSource takes.
     */
    private boolean merges(ArtifactTarget out) {
        return cache != null && !"java".equals(out.extension()) && !"kt".equals(out.extension());
    }

    /** Whether a Java or Kotlin source is merged: by its imports as a set and its lines (ThreeWayMerge.mergeSource). */
    private boolean mergesSource(ArtifactTarget out) {
        return cache != null && ("java".equals(out.extension()) || "kt".equals(out.extension()));
    }

    /** The generate-once marker a skeleton carries: the developer's from the first write. */
    private static final String OWNED_MARKER = "// Initially generated by ElastiCORE;";

    private static boolean owned(String content) {
        int at = content.indexOf(OWNED_MARKER);
        return at >= 0 && at < 300;
    }

    /**
     * A Java or Kotlin source, merged. True when it was dealt with; false
     * leaves it to the stamp's rules (write), which is what happens to a file
     * whose base cannot be known - stamped, edited, and no generation of the
     * generator this run has, or of the code 2.x generates, is what its
     * stamp's hash says was written.
     *
     * A generated file is merged as any other, conflicts failing the build. A
     * skeleton (generate-once) follows the DSL until it is edited, and after
     * that takes the DSL's changes where they merge cleanly; where they do
     * not, the developer's file is left as it is and the warnings a file of
     * theirs has always had say what the DSL now wants - never conflict
     * marks in code that is the developer's own.
     */
    /**
     * A file whose code of the developer's is in preserved blocks, put back
     * into the new text: the blocks keep their lines, not the imports above
     * them. An import the file had that the new text has not, and that a
     * block's line may need, is said - by the check in its report, by the
     * build as a warning - with where it goes: the header's preserved block.
     */
    private void blockImports(String key, String base, String asOnDisk, String written) {
        if (preview != null) {
            preview.merged(key, base, asOnDisk, written);
            return;
        }
        java.util.List<String> lost = MigrationPreview.dropped(base, asOnDisk, written);
        if (lost.isEmpty()) return;
        String message = "[elcore3] " + key + ": the code in its preserved blocks may need "
                + String.join(", ", lost) + ", which the generated code no longer imports - put the import(s) in the"
                + " header's preserved block (elasticore-migration-guide.md)";
        io.elasticore.base.util.ConsoleLog.printWarn(message);
        notes.add(message);
    }

    /**
     * Why a mapping cannot be applied to these domains, or null. A key names a
     * package of the runtime: one over a namespace of the project's would
     * rename the project. A value is the project's copy of the runtime: one
     * that is a namespace, or holds one, would put the runtime's packages
     * among the project's (its {@code entity} package beside the project's)
     * - and renaming back from it, when the mapping changes, would rename the
     * project's classes too. Every namespace of every domain is checked.
     */
    static String refusedByNamespaces(RuntimePackages mapping, java.util.Collection<ECoreModel> models) {
        // The keys first, then a value that is a namespace, then one that holds one: the plainest reason.
        for (int pass = 0; pass < 3; pass++) {
            for (ECoreModel m : models) {
                Map<String, String> namespaces = new java.util.TreeMap<String, String>(m.getNamespaceMap());
                for (Map.Entry<String, String> ns : namespaces.entrySet()) {
                    String pkg = ns.getValue() == null ? "" : ns.getValue().trim();
                    if (pkg.isEmpty()) continue;
                    String where =
                            pkg + ", the " + ns.getKey() + " namespace of domain '" + m.getInternalDomainName() + "'";
                    for (Map.Entry<String, String> en : mapping.mapping().entrySet()) {
                        String key = en.getKey();
                        String value = en.getValue();
                        if (pass == 0 && (pkg.equals(key) || pkg.startsWith(key + "."))) {
                            return "[elcore3] runtimePackages: the key '" + key + "' covers " + where
                                    + " - a key names a package of the ElastiCORE runtime, not one of the project's.";
                        }
                        if ((pass == 1 && pkg.equals(value)) || (pass == 2 && pkg.startsWith(value + "."))) {
                            return "[elcore3] runtimePackages: the value '" + value + "' of '" + key + "' "
                                    + (pass == 1 ? "is " : "holds ") + where + " - the copy of the runtime"
                                    + " goes in a package of its own, e.g. '" + value + ".runtime'.";
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * The mappings other than this run's that cached texts were renamed with
     * (GeneratedCache.mappingOf), by the spec the cache records - those a text
     * can be renamed back from. Each cached text carries its own: a run of one
     * domain, one that stopped half way, one whose model check failed, leave
     * every text paired with the mapping it was renamed with.
     */
    private final Map<String, RuntimePackages> reversible = new java.util.HashMap<String, RuntimePackages>();

    /** Every other mapping the cache holds that can be read: what the files may still name. */
    private final List<RuntimePackages> previousMappings = new ArrayList<RuntimePackages>();

    /** This run's mapping as the cache records it; empty: none. */
    private String currentSpec = "";

    /**
     * The mappings the cache's texts were renamed with, against this run's.
     * Compared as mappings, not as text. One that cannot be read, that a key
     * or value of it would rename the project by (refusedByNamespaces), or
     * that has no way back (two keys on one value), is said; its files are
     * renamed with this run's mapping only, and from then on recorded with it.
     */
    private void readCachedMappings(java.util.Collection<ECoreModel> models) {
        currentSpec = runtimePackages == null ? "" : runtimePackages.spec();
        cache.putMapping(currentSpec);
        List<String> changedFrom = new ArrayList<String>();
        for (String said : cache.mappingsHeld()) {
            RuntimePackages previous;
            try {
                previous = RuntimePackages.parse(said);
            } catch (IllegalArgumentException e) {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + cache.path()
                        + " records a mapping that cannot be read ('" + said + "': " + e.getMessage() + ") - its files"
                        + " are renamed with this run's mapping only, and recorded with it from now on");
                continue;
            }
            if (previous == null || previous.spec().equals(currentSpec)) {
                if (previous != null) reversible.put(said, null);
                continue;
            }
            previousMappings.add(previous);
            String refused = refusedByNamespaces(previous, models);
            if (refused != null || previous.inverse() == null) {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] runtimePackages: the files of the previous"
                        + " mapping " + previous.describe() + " are not renamed back from it - "
                        + (refused != null
                                ? refused.replace("[elcore3] runtimePackages: ", "")
                                : "it cannot be undone by name: two keys share a value, or one value is under another")
                        + " They are renamed with this run's mapping only, and recorded with it from now on;"
                        + " what still names the previous one is said at the end.");
                continue;
            }
            reversible.put(said, previous);
            changedFrom.add(previous.describe());
        }
        if (!changedFrom.isEmpty()) {
            System.out.println("[elcore3] runtime   : changed since the last run - " + String.join(" | ", changedFrom)
                    + "  =>  " + (runtimePackages == null ? "io.elasticore" : runtimePackages.describe())
                    + "; each merged file is renamed from the mapping it was written with");
        }
    }

    private static void addTo(Map<String, java.util.Set<String>> map, String key, String value) {
        java.util.Set<String> values = map.get(key);
        if (values == null) {
            values = new java.util.TreeSet<String>();
            map.put(key, values);
        }
        values.add(value);
    }

    /** Whether this run renames or reports runtime package names at all. */
    private boolean tracksRuntime() {
        return runtimePackages != null || !previousMappings.isEmpty();
    }

    /**
     * A text of a file - its cached base, or the file as it is - renamed as
     * this run's new text is: back from the mapping the cache records for that
     * file, when it is another one that can be undone, and on to this run's.
     * With this run's mapping alone otherwise; as it is without any; null for null.
     */
    private String renamed(String key, String text) {
        if (text == null) return null;
        String was = cache == null || key == null ? "" : cache.mappingOf(key);
        RuntimePackages previous = was.isEmpty() ? null : reversible.get(was);
        if (previous != null) return RuntimePackages.transit(text, previous, runtimePackages);
        return runtimePackages == null ? text : runtimePackages.rewrite(text);
    }

    /**
     * The generated text without runtimePackages' renaming - the text a stamp
     * of a 3.0 run before the setting has the hash of - or null when there is
     * no mapping, or no way back.
     */
    private String unrenamed(String generated) {
        if (runtimePackages == null) return null;
        RuntimePackages back = runtimePackages.inverse();
        return back == null ? null : back.rewrite(generated);
    }

    /**
     * withBlocks, and the blocks renamed: they come from a stamp's file, which
     * names io.elasticore; the text around them is renamed already.
     */
    private String withBlocksRenamed(String text, HashUtils.Response blocks) {
        if (blocks == null || runtimePackages == null) return withBlocks(text, blocks);
        return runtimePackages.rewrite(withCustomBlocks(text, blocks));
    }

    private boolean writeMergedSource(String label, ArtifactTarget out, File file, String key, String content) {
        String generated = content.replace("\r\n", "\n");
        boolean skeleton = owned(generated);
        String base = cache.get(key);
        if (preview != null && upgradeBases == null && cache.existed()) noteSearchDto(key, base, generated);
        String disk = null;
        if (file.isFile()) {
            disk = readLf(file);
            if (disk == null) return false;
        }
        if (disk == null) {
            mergedKeys.add(key);
            if (writeLf(label, file, generated)) {
                cache.put(key, generated);
                wrote++;
                System.out.println(label + "  WROTE");
            }
            return true;
        }
        boolean stamped = false;
        HashUtils.Response blocks = null;
        // With blocks: the file as it was, blocks where the developer put them - what is
        // written where the run keeps the developer's text rather than making a new one.
        String asOnDisk = null;
        if (base == null) {
            HashUtils.Response st = readStatus(file);
            if (st == null || st.getEcd() == null || st.getPreSourceContent() == null) {
                // No stamp: the developer's - unless it is exactly what is generated now (renamed as it is).
                if (!renamed(key, disk).equals(generated)) return false;
                base = disk;
            } else {
                int eol = disk.indexOf('\n');
                String stamp = eol < 0 ? disk : disk.substring(0, eol);
                String stripped = disk.substring(eol + 1);
                if (st.getStatus() == HashUtils.NO_MODIFIED
                        || (st.getStatus() == HashUtils.UNTRACKED && neverEdited(st))) {
                    base = st.getPreSourceContent().replace("\r\n", "\n");
                } else if (st.getStatus() == HashUtils.UNTRACKED && !skeleton) {
                    // A managed file the developer marked as their own (the generate-once marker) and
                    // edited: theirs, whatever base a hash could confirm - the stamp's rules leave it,
                    // SKIP(user-owned), as the migration guide says of a 2.x gRPC client kept on 3.0
                    // (issue 485). A skeleton the developer edited is merged as before.
                    return false;
                } else {
                    // With runtimePackages the stamp's hash is of the text before the renaming: that, too.
                    base = confirmedBase(
                            stamp,
                            st.getEcd(),
                            generated,
                            unrenamed(generated),
                            upgradeBases == null ? null : upgradeBases.get(key));
                    if (base == null) return false;
                }
                disk = stripped;
                stamped = true;
                if (st.hasCustomizedScopeContent() && blocksPutBackWhole(stripped)) {
                    // The custom blocks are out of the hash, and out of this merge too: the text around
                    // them is merged, and they go back where the stamp's generator writes them on a
                    // rewrite. Merged as edits, wherever the developer put them, they conflicted with
                    // what the new text changes beside them - the closing line, the imports. A file
                    // whose blocks would not all come back as they are stays on the merge as edits.
                    disk = st.getPreSourceContent().replace("\r\n", "\n");
                    blocks = st;
                    asOnDisk = stripped;
                }
            }
        }
        // runtimePackages: the base and the file renamed as the new text is, so the merge sees the
        // developer's edits and the DSL's changes, not the renaming - which would conflict wherever
        // an edit is next to a runtime name. A renamed file is written even where nothing else changed.
        String asRead = disk;
        String asOnDiskRead = asOnDisk;
        base = renamed(key, base);
        disk = renamed(key, disk);
        asOnDisk = renamed(key, asOnDisk);
        // Renamed on disk by this run: the file is written, and the run says so.
        boolean renamedHere = !disk.equals(asRead) || (asOnDisk != null && !asOnDisk.equals(asOnDiskRead));
        boolean rewrite = stamped || renamedHere;
        mergedKeys.add(key);
        if (disk.equals(base)) {
            // Nor did the DSL change it: the file as it was, its blocks where they stand.
            String text = asOnDisk != null && base.equals(generated) ? asOnDisk : withBlocksRenamed(generated, blocks);
            if (asOnDisk != null) blockImports(key, base, asOnDisk, text);
            if ((rewrite || !disk.equals(generated)) && !writeLf(label, file, text)) return true;
            cache.put(key, generated);
            if (disk.equals(generated) && !rewrite) {
                unchanged++;
                System.out.println(label + "  UNCHANGED");
            } else {
                wrote++;
                System.out.println(label + "  WROTE");
            }
            return true;
        }
        if (io.elasticore.base.util.ThreeWayMerge.hasConflictMarks(disk)) {
            failed++;
            System.out.println(label + "  CONFLICT(unresolved)");
            notes.add("[elcore3] " + key + " still has conflict marks (<<<<<<< yours) - resolve them first");
            return true;
        }
        if (disk.equals(generated) || base.equals(generated)) {
            if (rewrite && !writeLf(label, file, asOnDisk != null ? asOnDisk : disk)) return true;
            cache.put(key, generated);
            if (renamedHere) {
                wrote++;
                System.out.println(label + "  RENAMED(your edits kept; the runtime's packages, runtimePackages)");
            } else {
                unchanged++;
                System.out.println(label + (disk.equals(generated) ? "  UNCHANGED" : "  UNCHANGED(your edits kept)"));
            }
            return true;
        }
        io.elasticore.base.util.ThreeWayMerge.Result merged =
                io.elasticore.base.util.ThreeWayMerge.mergeSource(base, disk, generated);
        if (merged.conflicts() > 0 && asOnDisk != null) {
            // Conflict marks around the end of the file would leave a block put back there on one
            // side of them: a conflict is the merge with the blocks as edits, where they stand.
            merged = io.elasticore.base.util.ThreeWayMerge.mergeSource(base, asOnDisk, generated);
            disk = asOnDisk;
            blocks = null;
        }
        if (merged.conflicts() == 0 && blocks != null) {
            blockImports(key, base, asOnDisk, withBlocksRenamed(merged.text(), blocks));
        } else if (preview != null && merged.conflicts() == 0) {
            preview.merged(key, base, disk, merged.text());
        }
        if (merged.conflicts() == 0) {
            if (!writeLf(label, file, withBlocksRenamed(merged.text(), blocks))) return true;
            cache.put(key, generated);
            wrote++;
            mergedWithEdits++;
            System.out.println(label + "  MERGED(your edits kept)");
            return true;
        }
        if (skeleton) {
            // The developer's own code: left as it is, against the base it
            // was written from, so the next run tries again - renamed, with runtimePackages.
            if (rewrite && !writeLf(label, file, disk)) return true;
            cache.put(key, base);
            skipped++;
            keptAsYours++;
            System.out.println(label + "  KEPT(yours - the DSL's changes to it do not merge"
                    + (renamedHere ? "; the runtime's packages renamed" : "") + ")");
            notes.add("[elcore3] " + key + ": the DSL changes this file of yours where you changed it too ("
                    + merged.conflicts() + " place(s), at line(s) " + joinLines(merged.lines())
                    + ") - it is left as it is"
                    + (renamedHere ? " but for the runtime's package names (runtimePackages)" : "")
                    + "; take the changes over by hand");
            warnIfEndpointsDropped(out, disk, base, generated);
            warnIfEndpointsMissing(out, file, content);
            if ((v3 || kotlin) && !typescript) warnIfSignInLeft(out, file, content);
            warnIfConstructorDrifted(out, file, content);
            warnIfClassAnnotationsDrifted(out, file, content);
            warnIfBaseNotExtended(out, file, content);
            return true;
        }
        if (!writeLf(label, file, merged.text())) return true;
        cache.put(key, generated);
        failed++;
        conflicts++;
        System.out.println(label + "  CONFLICT");
        notes.add("[elcore3] " + key + ": " + merged.conflicts() + " place(s) where your edits and the DSL's"
                + " change the same lines - marked <<<<<<< yours / >>>>>>> elasticore in the file; resolve them"
                + " and run again");
        return true;
    }

    /** "12", "12, 40": where the conflicts of a kept file start. */
    static String joinLines(java.util.List<Integer> lines) {
        StringBuilder sb = new StringBuilder();
        for (Integer line : lines) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(line);
        }
        return sb.toString();
    }

    /**
     * The base of a stamped file that was edited: what was generated into it
     * then, if this run can produce it again - the text this generator writes
     * now, or, for a project moving from the code 2.x generates, that code.
     * Only a text whose hash is the one on the stamp is taken: a guessed base
     * would merge the wrong changes in silently.
     */
    static String confirmedBase(String stampLine, String ecd, String... candidates) {
        String version;
        try {
            version = HashUtils.getVersion(stampLine.trim());
        } catch (RuntimeException e) {
            return null;
        }
        for (String c : candidates) {
            if (c == null) continue;
            String text = c.endsWith("\n") ? c : c + "\n";
            try {
                if (HashUtils.checkHashCode(text, ecd, version)) return text;
            } catch (RuntimeException e) {
                // not this one
            }
        }
        return null;
    }

    /**
     * Whether a cache entry is this run's to call stale: the client run
     * (TypeScript) and the server run write into one project and one cache,
     * and neither produces the other's files.
     */
    private boolean ownsEntry(String key) {
        return key.endsWith(".ts") == typescript;
    }

    /** The files the cache holds, by absolute path; empty when this run does not merge. */
    private java.util.Set<String> cachedFiles() {
        java.util.Set<String> files = new java.util.HashSet<String>();
        if (cache == null) return files;
        for (String key : cache.paths()) files.add(absolute(new File(projectRoot, key)));
        return files;
    }

    private static String absolute(File f) {
        return f.getAbsoluteFile().toPath().normalize().toString().replace('\\', '/');
    }

    /** The file's path in the cache: relative to the project, or null outside it. */
    private String cacheKey(File file) {
        String p = absolute(file);
        String root = absolute(new File(projectRoot));
        return p.startsWith(root + "/") ? p.substring(root.length() + 1) : null;
    }

    /**
     * A generated file without a stamp, kept in step with the DSL and with
     * whatever the developer wrote into it.
     *
     * The base is what this generator wrote into the file last time, from the
     * cache. The developer's edits are what the file has and the base has
     * not; the DSL's are what the new text has and the base has not. Both are
     * kept - whatever kind of edit it was - unless they touch the same lines:
     * then the file gets git's conflict marks and the run fails, as a merge
     * would. The cache takes the new text either way, so the file, resolved,
     * is the developer's against it.
     */
    private void writeMerged(String label, File file, String key, String content) {
        writeMerged(label, file, key, content, false);
    }

    /**
     * overwritten: a file the generator used to write over on every run
     * (orm.xml, the messages) - on the project's first merging run, one it
     * finds is its own last output, not something to leave alone. Once there
     * is a cache, one it does not hold is treated as any other.
     */
    private void writeMerged(String label, File file, String key, String content, boolean overwritten) {
        mergedKeys.add(key);
        String generated = content.replace("\r\n", "\n");
        String base = cache.get(key);
        String disk = null;
        if (file.isFile()) {
            disk = readLf(file);
            if (disk == null) {
                failed++;
                notes.add(key + ": cannot be read");
                System.out.println(label + "  ERROR cannot read " + key);
                return;
            }
        }
        if (disk == null) {
            if (writeLf(label, file, generated)) {
                cache.put(key, generated);
                wrote++;
                System.out.println(label + "  WROTE");
            }
            return;
        }
        boolean stamped = false;
        HashUtils.Response blocks = null;
        String asOnDisk = null;
        if (base == null) {
            // Written before the project merged: the stamp says whether it is
            // still what was generated then. That text is the base - custom
            // blocks are left out of the hash and out of the merge, and go back
            // where the stamp's generator writes them (writeMergedSource) - and
            // the stamp goes with this run.
            HashUtils.Response st = readStatus(file);
            if (st != null && st.getStatus() == HashUtils.NO_MODIFIED && st.getPreSourceContent() != null) {
                base = st.getPreSourceContent().replace("\r\n", "\n");
                disk = disk.substring(disk.indexOf('\n') + 1);
                stamped = true;
                if (st.hasCustomizedScopeContent() && blocksPutBackWhole(disk)) {
                    asOnDisk = disk;
                    disk = base;
                    blocks = st;
                }
            } else if (overwritten && !cache.existed()) {
                // The first merging run: the file holds what the last run wrote over it.
                base = disk;
            } else if (!renamed(key, disk).equals(generated)) {
                skipped++;
                System.out.println(label + "  SKIP(not in the cache)");
                notes.add("[elcore3] " + key + ": not in " + cache.path()
                        + " - edited before merging was turned on, or not written by ElastiCORE - so what to merge"
                        + " it with is not known; left as it is (delete it to have it generated)");
                return;
            }
        }
        // -Pforce does not reach here: builds leave it on to regenerate every
        // run, which merging does anyway, and an edit is never thrown away by
        // a setting. Deleting the file is how to have it generated afresh.
        // runtimePackages: the base and the file renamed as the new text is (writeMergedSource).
        String asRead = disk;
        String asOnDiskRead = asOnDisk;
        base = renamed(key, base);
        disk = renamed(key, disk);
        asOnDisk = renamed(key, asOnDisk);
        boolean renamedHere = !disk.equals(asRead) || (asOnDisk != null && !asOnDisk.equals(asOnDiskRead));
        boolean rewrite = stamped || renamedHere;
        if (base == null || disk.equals(base)) {
            // Nor did the DSL change it: the file as it was, its blocks where they stand.
            String text = asOnDisk != null && base.equals(generated) ? asOnDisk : withBlocksRenamed(generated, blocks);
            if ((rewrite || !disk.equals(generated)) && !writeLf(label, file, text)) return;
            cache.put(key, generated);
            if (disk.equals(generated) && !rewrite) {
                unchanged++;
                System.out.println(label + "  UNCHANGED");
            } else {
                wrote++;
                System.out.println(label + "  WROTE");
            }
            return;
        }
        if (io.elasticore.base.util.ThreeWayMerge.hasConflictMarks(disk)) {
            failed++;
            String message = "[elcore3] " + key + " still has conflict marks (<<<<<<< yours) - resolve them first";
            System.out.println(label + "  CONFLICT(unresolved)");
            notes.add(message);
            return;
        }
        if (disk.equals(generated) || base.equals(generated)) {
            // The developer's text already is the new one, or the DSL did not
            // change this file: nothing to write - but a stamp to take off, or names to rename.
            if (rewrite && !writeLf(label, file, disk)) return;
            cache.put(key, generated);
            if (renamedHere) {
                wrote++;
                System.out.println(label + "  RENAMED(your edits kept; the runtime's packages, runtimePackages)");
            } else {
                unchanged++;
                System.out.println(label + (disk.equals(generated) ? "  UNCHANGED" : "  UNCHANGED(your edits kept)"));
            }
            return;
        }
        io.elasticore.base.util.ThreeWayMerge.Result merged = io.elasticore.base.util.ThreeWayMerge.merge(base, disk, generated);
        if (!writeLf(label, file, merged.text())) return;
        cache.put(key, generated);
        if (merged.conflicts() == 0) {
            wrote++;
            mergedWithEdits++;
            System.out.println(label + "  MERGED(your edits kept)");
        } else {
            failed++;
            String message = "[elcore3] " + key + ": " + merged.conflicts() + " place(s) where your edits and the DSL's"
                    + " change the same lines - marked <<<<<<< yours / >>>>>>> elasticore in the file; resolve them"
                    + " and run again";
            conflicts++;
            System.out.println(label + "  CONFLICT");
            notes.add(message);
        }
    }

    /**
     * After a whole run: a merged file the DSL no longer produces is removed
     * when it is still what was generated, and kept with a warning when the
     * developer edited it - then it is theirs, and leaves the cache.
     */
    private void removeStaleMerged() {
        if (cache == null) return;
        Map<File, String> unedited = new java.util.LinkedHashMap<File, String>();
        for (String key : cache.paths()) {
            if (mergedKeys.contains(key) || !ownsEntry(key)) continue;
            File f = new File(projectRoot, key);
            // A base a developer's class still extends stays, and stays known:
            // removeUnused finds the class using it - unless that is going too.
            String disk = f.isFile() ? readLf(f) : null;
            if (disk != null && disk.equals(cache.get(key))) {
                unedited.put(f, key);
                continue;
            } else if (disk != null && handOver(f, true, key)) {
                // An edited browser copy of a specification: handed over, and said so, as an unedited one.
                continue;
            } else if (disk != null) {
                File twin = twinOf(f, disk);
                String message = "[elcore3] " + key + " was generated, the DSL no longer produces it,"
                        + " and it has been edited - it is yours now; delete it, or move what you wrote."
                        + (twin == null
                                ? ""
                                : " " + relative(twin) + " declares the same class now, so the"
                                        + " build has it twice until this one goes.");
                io.elasticore.base.util.ConsoleLog.printWarn(message);
                notes.add(message);
            }
            cache.remove(key);
        }
        // Removed by removeUnused - one a kept source still uses stays known.
        for (Map.Entry<File, String> en : unedited.entrySet()) staleMerged.put(canonical(en.getKey()), en.getValue());
    }

    private void saveCache() {
        // elcoreMigrationCheck writes nothing: the cache would say the project has moved.
        // Nor does a listing (-PlistRules), a validation or a check refused before it began (readOnly), which would
        // otherwise move a base read from the old name.
        if (cache == null || preview != null || readOnly) return;
        boolean renaming = cache.renaming();
        try {
            cache.save();
            if (renaming && cache.oldKeptBecause() == null) {
                System.out.println("[elcore3] " + GeneratedCache.OLD_PATH + " was renamed to " + GeneratedCache.PATH
                        + " - commit both changes (the delete and the new file)");
            } else if (renaming) {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + GeneratedCache.PATH + " was written, but "
                        + GeneratedCache.OLD_PATH + " could not be removed (" + cache.oldKeptBecause() + ") - it is no"
                        + " longer read; delete it, and commit the delete and the new file");
            }
        } catch (IOException e) {
            failed++;
            notes.add(cache.file() + " cannot be written: " + e.getMessage()
                    + " - the next run merges against what it held before");
        }
    }

    /** A file's text with LF line ends, or null when it cannot be read. */
    private static String readLf(File file) {
        try {
            return new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
                    .replace("\r\n", "\n");
        } catch (IOException e) {
            return null;
        }
    }

    /** LF text written with the line ends a stamped file would get, in UTF-8. */
    private boolean writeLf(String label, File file, String text) {
        // elcoreMigrationCheck: what would be written, held back.
        if (preview != null) {
            preview.wrote(canonical(file), text);
            return true;
        }
        File dir = file.getParentFile();
        if (dir != null && !dir.exists() && !dir.mkdirs()) {
            failed++;
            notes.add(file + ": cannot create " + dir);
            System.out.println(label + "  ERROR cannot create " + dir);
            return false;
        }
        String eol = style.lineEnding() == null ? System.lineSeparator() : style.lineEnding();
        try {
            java.nio.file.Files.write(file.toPath(), text.replace("\n", eol).getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (IOException e) {
            failed++;
            notes.add(file + ": " + e);
            System.out.println(label + "  ERROR " + e.getMessage());
            return false;
        }
    }

    private void write(String label, ArtifactTarget out, String rendered) {
        File file = new File(rootFor(out) + "/" + out.relativePath());
        remember(file);

        // elasticore { runtimePackages }: before the style, the merge, the cache
        // and the stamp, so all of them see the text that lands on disk.
        if (runtimePackages != null) rendered = runtimePackages.rewrite(rendered);

        // What would actually land on disk, so that a file already carrying
        // the house style is recognised as unchanged - and one that does not
        // is rewritten.
        //
        // 2.x always terminates the file with a newline; templates do not
        // necessarily end with one.
        String content = rendered.endsWith("\n") ? rendered : rendered + "\n";
        content = style.apply(content);
        // mapping: xml - the domain class says nothing of JPA; orm.xml does.
        if (xmlMapping() && inDomainModel(out) && ("java".equals(out.scheme()) || "kotlin".equals(out.scheme()))) {
            content = orm(out).extract(content, out.packageName(), out.fileName(), kotlin);
        }
        if (xmlMapping()) content = movedQuery(out, content);
        if (runtimePackages != null) {
            // Again: the XML mapping puts the runtime's PersistentModel on a Kotlin domain class by its
            // full name. A text rewritten already is as it was (RuntimePackages.parse).
            if (xmlMapping()) content = runtimePackages.rewrite(content);
            // A class of the project's in a package a key covers would have its own package renamed:
            // refused before the run (refusedByNamespaces) for every namespace; this is any other package.
            // Nor one in the package of the project's copy of the runtime, or under it: the two would mix.
            String pkg = out.packageName();
            boolean underKey = pkg != null && runtimePackages.covers(pkg);
            if (underKey || (pkg != null && runtimePackages.isUnderValue(pkg))) {
                failed++;
                notes.add("[elcore3] " + out.relativePath() + ": its package " + pkg + " is under a runtimePackages "
                        + (underKey
                                ? "key - a key names a package of the ElastiCORE runtime"
                                : "value - the copy of the runtime goes in a package of its own"));
                System.out.println(label + "  ERROR package under a runtimePackages " + (underKey ? "key" : "value"));
                return;
            }
        }
        if (tracksRuntime()) {
            runtimeFiles.add(file);
            boolean source = "java".equals(out.extension()) || "kt".equals(out.extension());
            if (source && out.packageName() != null) writtenPackages.add(out.packageName());
        }

        // Gathering what the code 2.x generates, for an upgrade's bases: nothing is written.
        if (captured != null) {
            String key = cacheKey(file);
            if (key != null) captured.put(key, content.replace("\r\n", "\n"));
            return;
        }
        if (merges(out)) {
            String key = cacheKey(file);
            if (key != null) {
                writeMerged(label, file, key, content);
                return;
            }
        }
        if (mergesSource(out)) {
            String key = cacheKey(file);
            if (key != null && writeMergedSource(label, out, file, key, content)) return;
            // Left to the stamp below: a file whose base no run could confirm -
            // or, without a stamp, one the cache does not know.
            if (key != null && file.isFile()) {
                String text = readLf(file);
                if (text != null && text.startsWith("//ecd:")) stampKept.add(key);
                else unbased.add(key);
            }
        }

        HashUtils.Response st = null;
        if (file.isFile()) {
            st = readStatus(file);
            if (st != null && st.getStatus() == HashUtils.UNTRACKED && (v3 || kotlin)
                    && neverEdited(st) && !equalsIgnoringLineEndings(st.getPreSourceContent(), content)) {
                // Written once and handed over - but nobody took it: the file
                // is still exactly what the generator wrote, as its own hash
                // says. Left alone it would keep what the DSL said then - a
                // controller calling a save that @readonly has since removed -
                // and break the build on nothing the developer did. So it
                // follows the DSL until the first edit makes it theirs.
                System.out.println(label + "  REGENERATED(owned, never edited)");
            } else if (st != null && st.getStatus() == HashUtils.NO_ECD) {
                // No hash line: not a file ElastiCORE wrote, or one whose
                // header the developer removed. Either way it is theirs - 2.x
                // skips it too - and writing over it would lose their code.
                skipped++;
                System.out.println(label + "  SKIP(no ElastiCORE header - yours)");
                if ((v3 || kotlin) && !typescript) failIfSoftDeleteMissing(out, readLf(file), content);
                return;
            } else if (st != null && st.getStatus() == HashUtils.UNTRACKED) {
                skipped++;
                System.out.println(label + "  SKIP(user-owned)");
                warnIfEndpointsMissing(out, file, content);
                if ((v3 || kotlin) && !typescript) warnIfSignInLeft(out, file, content);
                warnIfConstructorDrifted(out, file, content);
                warnIfClassAnnotationsDrifted(out, file, content);
                warnIfBaseNotExtended(out, file, content);
                return;
            }
            if (st != null && st.getStatus() == HashUtils.MODIFIED && !force) {
                skipped++;
                System.out.println(label + "  SKIP(user-modified; -Pforce to overwrite)");
                return;
            }
            if (st != null && st.getPreSourceContent() != null
                    && equalsIgnoringLineEndings(st.getPreSourceContent(), content)) {
                unchanged++;
                System.out.println(label + "  UNCHANGED");
                return;
            }
        }

        if (preview != null) {
            preview.wrote(canonical(file), content.replace("\r\n", "\n"));
            wrote++;
            System.out.println(label + "  WROTE");
            return;
        }
        File dir = file.getParentFile();
        if (dir != null && !dir.exists() && !dir.mkdirs()) {
            failed++;
            notes.add(out.relativePath() + ": cannot create " + dir);
            System.out.println(label + "  ERROR cannot create " + dir);
            return;
        }
        // UTF-8 always; never FileWriter, which uses the platform charset.
        //
        // Line endings come from the platform unless the build named a house
        // style, in which case the style owns them and the converting writer
        // would undo its choice.
        Writer w = null;
        try {
            w = style.lineEnding() == null
                    ? FileBasedSourceFileAccessFactory.newPlatformLineWriter(file)
                    : new java.io.OutputStreamWriter(
                            new java.io.FileOutputStream(file), java.nio.charset.StandardCharsets.UTF_8);

            // The hash covers the generated text only, so the user's blocks
            // are put back after it is taken - where 2.x puts them.
            w.write(HashUtils.makeEcdCode(content, out.extension()));
            w.write(st != null && st.hasCustomizedScopeContent() ? withCustomBlocks(content, st) : content);
            w.flush();
            wrote++;
            System.out.println(label + "  WROTE");
        } catch (IOException e) {
            failed(label, out, e);
        } finally {
            if (w != null) {
                try { w.close(); } catch (IOException ignore) { }
            }
        }
    }

    /** A merged text with the custom blocks of the stamped file it replaces put back; as it is when there are none. */
    private static String withBlocks(String text, HashUtils.Response blocks) {
        return blocks == null ? text : withCustomBlocks(text, blocks);
    }

    /**
     * Whether every custom block of a stamped file comes back whole when put
     * back as the stamp's generator puts it (withCustomBlocks over HashUtils):
     * at most one block of imports, and that one first. HashUtils keeps only
     * the last block of imports, and takes the blocks above one into it - two
     * blocks of imports lost the first, and a block of code above the imports
     * went into the import area. Such a file merges its blocks as edits, where
     * they stand.
     */
    static boolean blocksPutBackWhole(String text) {
        int index = 0;
        int imports = 0;
        boolean inBlock = false;
        boolean hasImport = false;
        for (String line : text.replace("\r\n", "\n").split("\n", -1)) {
            if (line.contains("// !----------")) {
                inBlock = true;
                hasImport = false;
            } else if (inBlock && line.contains("------------!") && line.contains("//")) {
                if (hasImport && (++imports > 1 || index > 0)) return false;
                index++;
                inBlock = false;
            } else if (inBlock && line.startsWith("import ")) {
                hasImport = true;
            }
        }
        // A block never closed runs, for HashUtils, to the end of the file - the closing brace with it.
        return !inBlock;
    }

    /**
     * The generated text with the user's custom blocks (from a line holding
     * "// !----------" to one holding "------------!") put back.
     *
     * The blocks are left out of the hash and the comparison, so a file that
     * carries them reads as unchanged while the DSL is. When the DSL changed
     * the file was rewritten without them, losing code the user had been told
     * was safe there. Placement is 2.x's: a block of imports after the second
     * line, the rest before the closing line.
     */
    static String withCustomBlocks(String content, HashUtils.Response st) {
        String[] lines = content.split("\n", -1);
        int last = lines.length - 1;
        while (last > 0 && lines[last].trim().isEmpty()) last--;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i == last && st.getCustomizedScopeContent() != null) {
                out.append(st.getCustomizedScopeContent());
            }
            out.append(lines[i]);
            if (i < lines.length - 1) out.append("\n");
            if (i == 1 && st.getCustomizedScopeContent4Header() != null) {
                out.append(st.getCustomizedScopeContent4Header());
            }
        }
        return out.toString();
    }

    private HashUtils.Response readStatus(File file) {
        Reader r = null;
        try {
            r = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8);
            return HashUtils.checkContentModified(r);
        } catch (IOException e) {
            return null;
        } finally {
            if (r != null) {
                try { r.close(); } catch (IOException ignore) { }
            }
        }
    }

    /**
     * Where an artifact is written: the module its namespace redirects to,
     * otherwise the module that owns the domain, otherwise the project root.
     *
     * The redirect is what "app-admin://com.acme.shop.domain.service" in an
     * env.yml namespace asks for; the package it names arrives here clean,
     * so the mapping is kept beside it.
     */
    private String rootFor(ArtifactTarget out) {
        if (packageModuleMap != null && out.packageName() != null) {
            for (Map.Entry<String, String> en : packageModuleMap.entrySet()) {
                if (!out.packageName().startsWith(en.getKey())) continue;
                String moduleRoot = moduleRoots.get(en.getValue());
                if (moduleRoot != null) return moduleRoot;
            }
        }
        return domainRoot != null ? domainRoot : projectRoot;
    }

    private static boolean equalsIgnoringLineEndings(String a, String b) {
        return a.replace("\r\n", "\n").trim().equals(b.replace("\r\n", "\n").trim());
    }

    private void printSummary() {
        System.out.println();
        System.out.println("=== elcore3: " + wrote + " written / "
                + unchanged + " unchanged / " + skipped + " skipped / "
                + failed + " failed ===");
        // Where each generated file stands, now that a stamp no longer says it.
        if (cache != null) {
            System.out.println("=== merge: " + mergedWithEdits + " merged with your edits / " + keptAsYours
                    + " kept as yours / " + conflicts + " conflict(s) / " + stampKept.size()
                    + " still stamped (edited, base not confirmed) ===");
            for (String k : stampKept) System.out.println("  still stamped: " + k);
            if (!unbased.isEmpty()) {
                // Without a stamp and unknown to the cache there is no base: left as it is.
                System.out.println("  " + unbased.size() + " source(s) without a stamp that " + cache.path()
                        + " does not hold were left as they are"
                        // "the cache is missing" stays: tools read the line by these words.
                        + (cache.existed() ? "" : " - the cache is missing: take it from git and run again"));
            }
        }
        // testCode: contract - what was written, and what the generator knew it could not test, with why.
        if (contract != null) System.out.println("=== " + contract.summary() + " ===");
        for (String n : notes) {
            System.out.println("  " + n);
        }
        if (failed > 0) {
            System.out.println();
            System.out.println("[elcore3] " + failed
                    + " artifact(s) could not be generated - see the notes above.");
        }
    }

    /** elasticore { runtimePackages }, when this run rewrites the runtime's packages; null otherwise. */
    private RuntimePackages runtimePackages;

    /**
     * With runtimePackages: the files this run generated, or kept because a
     * source still uses them - read from disk at the end, not held in memory.
     */
    private final java.util.Set<File> runtimeFiles = new java.util.LinkedHashSet<File>();

    /** With runtimePackages: the packages this run wrote Java or Kotlin classes into - the project's own. */
    private final java.util.Set<String> writtenPackages = new java.util.TreeSet<String>();

    /**
     * With runtimePackages, after the run: what the generated files still name
     * under io.elasticore - a mapping missing, or a file the run did not
     * write: the developer's, or one kept because a source of theirs uses it -
     * and the runtime classes they now name under the project's packages,
     * which the project has to provide. The list is also written to
     * build/elasticore/runtime-classes.txt by a run of every domain. Each file
     * is read as it is on disk; one that could not be written is not there,
     * and the run has failed already.
     */
    private void reportRuntimePackages(String basePath, boolean wholeRun) {
        if (!tracksRuntime() || runtimeFiles.isEmpty()) return;
        java.util.Set<String> own = RuntimePackages.ownRoots(writtenPackages);
        Map<String, java.util.Set<String>> leftovers = new java.util.TreeMap<String, java.util.Set<String>>();
        // What files still name of the previous run's mapping, where this run maps elsewhere or not at all.
        Map<String, java.util.Set<String>> previousNames = new java.util.TreeMap<String, java.util.Set<String>>();
        java.util.Set<String> required = new java.util.TreeSet<String>();
        for (File file : runtimeFiles) {
            String text = file.isFile() ? readLf(file) : null;
            if (text == null) continue;
            if (runtimePackages != null) {
                for (String pkg : RuntimePackages.leftovers(text, own)) addTo(leftovers, pkg, relative(file));
                required.addAll(runtimePackages.requiredClasses(text, own));
            }
            for (RuntimePackages previous : previousMappings) {
                for (String pkg : previous.packagesNamed(text, own)) {
                    if (runtimePackages == null || !runtimePackages.isUnderValue(pkg)) {
                        addTo(previousNames, pkg, relative(file));
                    }
                }
            }
        }
        for (Map.Entry<String, java.util.Set<String>> en : previousNames.entrySet()) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] runtimePackages: " + en.getKey() + ", a package of"
                    + " the previous run's mapping, is still named in "
                    + en.getValue().size() + " file(s), e.g. "
                    + en.getValue().iterator().next() + " - a file the run did not rename; change its imports by hand");
        }
        if (runtimePackages == null) return;
        for (Map.Entry<String, java.util.Set<String>> en : leftovers.entrySet()) {
            String pkg = en.getKey();
            java.util.Set<String> files = en.getValue();
            String where = files.size() + " file(s), e.g. " + files.iterator().next();
            io.elasticore.base.util.ConsoleLog.printWarn(
                    runtimePackages.covers(pkg)
                            ? "[elcore3] runtimePackages: " + pkg + " is still named in " + where
                                    + " - a file the run did not write (yours, or kept because a source of yours"
                                    + " uses it); change its imports by hand"
                            : "[elcore3] runtimePackages: the generated code still names " + pkg + " (" + where
                                    + ") - no" + " mapping covers it; add one to elasticore { runtimePackages }");
        }
        File report = new File(basePath, RuntimePackages.REPORT);
        System.out.println("[elcore3] runtimePackages: the generated code uses " + required.size()
                + " runtime class(es) your packages have to provide"
                + (wholeRun ? " - " + RuntimePackages.REPORT : ""));
        StringBuilder list = new StringBuilder();
        for (String cls : required) {
            System.out.println("  " + cls);
            list.append(cls).append('\n');
        }
        // A run of one domain lists that domain's classes: the file is the whole project's.
        if (wholeRun) writeText(report, list.toString());
    }

    /** Whether the run produced everything it was asked for. */
    private boolean succeeded() {
        return failed == 0;
    }
}
