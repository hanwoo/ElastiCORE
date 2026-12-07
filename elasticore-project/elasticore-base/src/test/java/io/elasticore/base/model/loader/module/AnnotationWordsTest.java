package io.elasticore.base.model.loader.module;

import io.elasticore.base.model.dto.DataTransferAnnotation;
import io.elasticore.base.model.entity.BaseFieldType;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.loader.ModelLoaderContext;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.util.ConsoleLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue 399: a word after '@' that ElastiCORE does not read was dropped without
 * a word. It is a DSL warning now - and never for a word a project may write.
 */
public class AnnotationWordsTest {

    private static final Set<String> NONE = Collections.<String>emptySet();

    @BeforeEach
    @AfterEach
    void reset() {
        BaseFieldType.ruleEngineTypes(false);
        System.clearProperty(RulesConfig.PROP_RULES_ADD);
        System.clearProperty(RulesConfig.PROP_RULES);
        ConsoleLog.clear();
    }

    // ---- the warning ------------------------------------------------------------------

    @Test
    public void aTypoOnAFieldIsSaidWithTheAnnotationItMeant() {
        assertEquals(
                Collections.singletonList("[petstore] Category.description: @requird is not an annotation"
                        + " ElastiCORE reads - did you mean @required?"),
                AnnotationWords.warnings("petstore", "Category.description", "string(3000) @requird", NONE));
        assertEquals(
                Collections.singletonList("[petstore] Category.name: @serch is not an annotation ElastiCORE reads"
                        + " - did you mean @search?"),
                AnnotationWords.warnings("petstore", "Category.name", "string(30)! @serch(like)", NONE));
    }

    @Test
    public void aTypoOnTheMetaLineIsSaid() {
        assertEquals(
                Collections.singletonList("[petstore] Category meta: @exposse is not an annotation ElastiCORE"
                        + " reads - did you mean @expose?"),
                AnnotationWords.warnings("petstore", "Category meta", "entity @exposse(20) @root", NONE));
    }

    @Test
    public void aWordCloseToNothingOrToTwoIsSaidWithoutAGuess() {
        assertEquals(
                Collections.singletonList("[d] A.b: @frobnicate is not an annotation ElastiCORE reads; it is ignored"),
                AnnotationWords.warnings("d", "A.b", "string @frobnicate", NONE));
        // "mix" is one letter from both min and max: no guess.
        assertNull(AnnotationWords.suggestion("mix"));
        // A word as written, a guess lowercased as the name is.
        assertEquals(
                "[d] A.b: @Requird is not an annotation ElastiCORE reads - did you mean @required?",
                AnnotationWords.warnings("d", "A.b", "string @Requird", NONE).get(0));
    }

    /**
     * The guides showed @relation(mappedBy=...) as a DSL annotation; nothing reads it
     * (it is how schema.yml describes a relation). A project that copied it is told
     * what to write instead, not left to believe it set mappedBy.
     */
    @Test
    public void relationCopiedFromTheGuideIsSaidWithWhatToWriteInstead() {
        assertEquals(
                Collections.singletonList("[d] Board.posts: @relation is not an annotation ElastiCORE reads"
                        + " - did you mean @OneToMany(mappedBy=...)?"),
                AnnotationWords.warnings("d", "Board.posts", "List<Post> @relation(mappedBy=\"board\")", NONE));
        // The guide's own example was one entity, and schema.yml writes it for the other side of a 1:1.
        assertEquals(
                Collections.singletonList("[d] VipProfile.customer: @relation is not an annotation ElastiCORE reads"
                        + " - did you mean @OneToOne(mappedBy=...)?"),
                AnnotationWords.warnings(
                        "d", "VipProfile.customer", "Customer @relation(mappedBy=\"vipProfile\")", NONE));
        // List in any case, as the loader reads the type.
        assertEquals(
                "OneToMany(mappedBy=...)", AnnotationWords.relationInstead("list<Post> @relation(mappedBy=\"b\")"));
    }

    /** RelationType.ONE_TO_ONE was "ontToOne"; with its name fixed nothing reads @ontToOne. */
    @Test
    public void theOldMisspellingOfOneToOneIsATypo() {
        assertEquals(
                Collections.singletonList("[d] User.profile: @ontToOne is not an annotation ElastiCORE reads"
                        + " - did you mean @onetoone?"),
                AnnotationWords.warnings("d", "User.profile", "Profile @ontToOne", NONE));
    }

    @Test
    public void theGuessIsTheOneCloseName() {
        assertEquals("required", AnnotationWords.suggestion("requird"));
        assertEquals("search", AnnotationWords.suggestion("serch"));
        assertEquals("length", AnnotationWords.suggestion("lenght"));
        assertEquals("notnull", AnnotationWords.suggestion("notnul"));
        assertEquals("readonly", AnnotationWords.suggestion("raedonly"));
        assertNull(AnnotationWords.suggestion("completelyunrelated"));
        // A one- or two-letter name is no guess: @x is not @s.
        assertNull(AnnotationWords.suggestion("x"));
        assertNull(AnnotationWords.suggestion("dc"));
    }

    // ---- what is never said -----------------------------------------------------------

    @Test
    public void everyNameAndAliasTheAnnotationInterfacesHoldIsKnown() throws Exception {
        List<String> unknown = new ArrayList<String>();
        for (Class<?> c : new Class<?>[] {EntityAnnotation.class, DataTransferAnnotation.class}) {
            for (java.lang.reflect.Field f : c.getFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                Object v = f.get(null);
                List<String> names = v instanceof String[]
                        ? Arrays.asList((String[]) v)
                        : v instanceof String ? Collections.singletonList((String) v) : Collections.<String>emptyList();
                for (String n : names) {
                    String head = n.split("\\.")[0].toLowerCase(Locale.ROOT);
                    if (!AnnotationWords.KNOWN.contains(head))
                        unknown.add(c.getSimpleName() + "." + f.getName() + "=" + n);
                }
            }
        }
        // The readers' names held as constants elsewhere: hasDsl(EncryptRules.ENCRYPT), ...
        for (String n : new String[] {
            io.elasticore.base.model.pub.rules.base.EncryptRules.ENCRYPT,
            io.elasticore.base.model.pub.rules.base.EncryptRules.INDEX_OF,
            io.elasticore.base.model.pub.rules.base.EncryptRules.INDEX_DIGITS,
            io.elasticore.base.model.pub.rules.base.HtmlRules.HTML,
            io.elasticore.base.model.pub.rules.base.SoftDelete.DELETED,
            io.elasticore.base.model.pub.rules.ddd.DddStateRules.STAMP
        }) {
            if (!AnnotationWords.KNOWN.contains(n)) unknown.add(n);
        }
        assertEquals(Collections.emptyList(), unknown);
    }

    /**
     * Every name a reader in the main sources asks for by a literal - hasDsl("x"),
     * getMetaAnnotationValue("x.y"), ... - is known: a reader added without adding its
     * name to AnnotationWords.KNOWN would make the word it reads a warning.
     */
    @Test
    public void everyNameTheMainSourcesReadIsKnown() throws IOException {
        Pattern call = Pattern.compile("\\b(hasAnnotation|getAnnotation|getAnnotationValue|removeAnnotation"
                + "|hasMetaAnnotation|getMetaAnnotation|getMetaAnnotationValue|hasMeta|metaValue|metaValues|metaText"
                + "|metaProperty|metaProperties|metaFlags|hasDsl|hasDslAny|dslValue|dslValueAny|dslProperty"
                + "|dslProperties|dslFlags|hasInfoAnnotation|getInfoAnnotation|getInfoAnnotationValue)\\s*\\(");
        Pattern literal = Pattern.compile("\"([A-Za-z_][\\w.]*)\"");
        Set<String> unknown = new TreeSet<String>();
        int read = 0;
        try (Stream<Path> files = Files.walk(new File("src/main/java").toPath())) {
            for (Path p : (Iterable<Path>) files.filter(x -> x.toString().endsWith(".java"))::iterator) {
                String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8)
                        .replaceAll("(?s)/\\*.*?\\*/", "")
                        .replaceAll("//[^\\n]*", "");
                Matcher m = call.matcher(src);
                while (m.find()) {
                    int depth = 1;
                    int i = m.end();
                    StringBuilder args = new StringBuilder();
                    boolean quoted = false;
                    for (; i < src.length() && depth > 0; i++) {
                        char ch = src.charAt(i);
                        if (ch == '"' && src.charAt(i - 1) != '\\') quoted = !quoted;
                        if (!quoted && ch == '(') depth++;
                        if (!quoted && ch == ')') depth--;
                        if (depth > 0) args.append(ch);
                    }
                    Matcher l = literal.matcher(args);
                    while (l.find()) {
                        // A class name (lombok.Builder, jakarta.persistence.Id) asks the generated code, not the DSL.
                        String[] parts = l.group(1).split("\\.");
                        if (parts.length > 1 && Character.isUpperCase(parts[parts.length - 1].charAt(0))) continue;
                        read++;
                        String head = l.group(1).split("\\.")[0].toLowerCase(Locale.ROOT);
                        if (!AnnotationWords.KNOWN.contains(head)) {
                            unknown.add(l.group(1) + " (" + p.getFileName() + ")");
                        }
                    }
                }
            }
        }
        assertTrue(read > 300, "the readers were found: " + read);
        assertEquals(Collections.emptySet(), unknown);
    }

    @Test
    public void whatAProjectMayWriteIsNeverSaid() {
        String[] lines = {
            // aliases and names in any case, the 2.x ones too
            "string(30)! @search(like) @s(eq) @srch(like) @filter(eq) @searchable",
            "string(10) @nn @notnull @notblank @required @len(10) @size(max=10) @col(\"x\") @db(x) @column(x)",
            "long @id @sequence @genid @autoincrement",
            "Long @Column(name = \"log_id\") @Id @OneToMany @ManyToOne(fetch=LAZY) @OneToOne @ManyToMany @Embedded",
            "string @label(en=\"Name\") @desc(x) @comment(x) @description(x) @example(A1) @json(user_name)",
            "string @jsonSerialize(using=com.example.MoneySerializer) @jsoninclude @includejson @jsonignore",
            "Date @CreatedDate @LastModifiedDate @CreatedBy @LastModifiedBy",
            "string @readonly @noinput @writeonly @nooutput @password @html @safe @plain @encrypt @sensitive",
            "string @min(1) @max(9) @minval(1) @maxvalue(9) @pattern('^[a-z]+@[a-z]+$') @email @past @future",
            "string @default('a @b') @format(yyyy) @transient @unique @updatable(false) @access(admin)",
            "Pet @ref @reference @fk(Pet) @foreignkey(Pet) @fetchjoin @cascade(ALL) @ondelete(cascade) @joinby(x)",
            "string @dtype(XDTO) @dto(XDTO) @dtotype(XDTO) @prim @primitive @view(summary) @jsonview",
            "money @snapshot(Product.price) @compute(a * b) @stamp(ship) @deleted @version @kind(x)",
            // passed through to the code, or read as a property: never a typo
            "string @jpa:Version @dto:io.elasticore.springboot3.mask.Mask(MaskType.PHONE) @entity:Convert(x)",
            "string @env:maskphone @env:stringarray @jpa:org.springframework.data.annotation.CreatedBy",
            "string @rollup.target(X) @embedded.prefix(a_)",
            // the "--" text, and an e-mail address
            "string(30) -- the owner, see @ownr or mail admin@example.com",
            "string(30) -- Name | @who knows",
            "--",
            "string user@example",
        };
        for (String line : lines) {
            assertEquals(Collections.emptyList(), AnnotationWords.warnings("d", "A.b", line, NONE), line);
        }
        String[] metas = {
            "entity @table(pet) @tbl(pet) @schema(x) @index(name) @idx(x) @expose(20) @expose(methods=\"read\")",
            "entity @root @aggregate @access(read=owner | MANAGER, *=admin) @owner(createdBy) @audited",
            "entity @abstract @extend(Base) @implements(X) @immutable @DynamicUpdate @DynamicInsert @Embeddable",
            "entity @rollup(target=X) @rolldown @discriminator(type) @discrim(x) @event(Paid(amount)) @behavior",
            "entity @invariant(qty >= 0) @count(Comment.post, status == PUBLISHED) @signin @login @service",
            "entity @specification(x) @deferred @disable @mapping(x) @pageable @jpa:Inheritance(strategy=JOINED)",
            "dto @template(Pet) @searchable(entity=Pet, pageSize=20) @searchResult(entity=Pet) @searchBypass",
            "dto @autogen @dtype(x) @jsoninclude @proto @grpc",
        };
        for (String meta : metas) {
            assertEquals(Collections.emptyList(), AnnotationWords.warnings("d", "A meta", meta, NONE), meta);
        }
    }

    @Test
    public void theNamesEnvYmlDeclaresAreKnownInItsDomain() {
        Map<String, Object> annotations = new LinkedHashMap<String, Object>();
        annotations.put("maskPhone", "@dto:io.elasticore.springboot3.mask.Mask(MaskType.PHONE)");
        annotations.put("stringarray", "@entity:Convert(converter = X.class)");
        Map<String, Object> config = new HashMap<String, Object>();
        config.put("annotations", annotations);
        Set<String> declared = AnnotationWords.declared(config);
        assertEquals(
                Collections.emptyList(),
                AnnotationWords.warnings("d", "A.b", "string @maskphone @stringArray", declared));
        assertEquals(
                1,
                AnnotationWords.warnings("d", "A.b", "string @maskphone", NONE).size());
    }

    @Test
    public void aProjectWithRulesOfItsOwnIsNotChecked() {
        Map<String, Object> config = new HashMap<String, Object>();
        assertFalse(AnnotationWords.teamRules(config));
        Map<String, Object> publisher = new HashMap<String, Object>();
        publisher.put("rules", Arrays.asList("jpa-springboot-v3", "ddd-domain-service"));
        config.put("publisher", publisher);
        assertFalse(AnnotationWords.teamRules(config), "the catalog's own sets");
        publisher.put("rules", Arrays.asList("jpa-springboot-v3", "com.acme.rules.SecretRules"));
        assertTrue(AnnotationWords.teamRules(config));
        Map<String, Object> perLanguage = new HashMap<String, Object>();
        perLanguage.put("kt", Collections.singletonList("com.acme.rules.SecretRules"));
        publisher.put("rules", perLanguage);
        assertTrue(AnnotationWords.teamRules(config));

        assertFalse(AnnotationWords.teamRules(null));
        System.setProperty(RulesConfig.PROP_RULES_ADD, "com.acme.probe.UiMarkerRules");
        assertTrue(AnnotationWords.teamRules(null));
        System.clearProperty(RulesConfig.PROP_RULES_ADD);
        System.setProperty(RulesConfig.PROP_RULES, "hexagonal-springboot");
        assertFalse(AnnotationWords.teamRules(null));
    }

    // ---- where it is said -------------------------------------------------------------

    /** The loader says it while the 3.0 rule engine loads, once per line; the 2.x generator not at all. */
    @Test
    public void theLoaderSaysItForTheRuleEngineOnlyAndOnce() {
        Map<String, String> fields = new LinkedHashMap<String, String>();
        fields.put("name", "string(30)! @serch(like)");
        fields.put("description", "string(3000) @requird -- see @nothing");

        new Probe().parse(fields);
        assertEquals(Collections.emptyList(), ConsoleLog.storedLogs("DSL_WARN"), "2.x: as before");

        BaseFieldType.ruleEngineTypes(true);
        new Probe().parse(fields);
        new Probe().parse(fields);
        assertEquals(
                Arrays.asList(
                        "[petstore] Category.name: @serch is not an annotation ElastiCORE reads - did you mean @search?",
                        "[petstore] Category.description: @requird is not an annotation ElastiCORE reads - did you mean"
                                + " @required?"),
                ConsoleLog.storedLogs("DSL_WARN"));
    }

    // ---- a bracket left open (issue 449) ------------------------------------------------

    @Test
    public void anAnnotationWhoseBracketIsNotClosedIsSaid() {
        assertEquals(
                Collections.singletonList("[shop] Product.name: @length( is not closed - its arguments are not read"),
                AnnotationWords.unclosedWarnings("shop", "Product.name", "string(50)! @length(min=2 -- name"));
        // The words around it are read: the one left open is said, wherever it is.
        assertEquals(
                Collections.singletonList("length"),
                AnnotationWords.unclosed("string(50)! @length(min=2 @search(like)"));
        assertEquals(
                Collections.singletonList("search"),
                AnnotationWords.unclosed("string(50)! @search(like @length(min=2)"));
        assertEquals(
                Collections.singletonList("jpa:Column"), AnnotationWords.unclosed("string @jpa:Column(name=\"x\""));
    }

    @Test
    public void aBracketInsideAQuotedValueOrTheTextIsNotSaid() {
        for (String line : new String[] {
            "string(20) @pattern(\"^(A|B)[0-9]+$\")",
            "string(20) @pattern(\"^((a|b)c)$\")",
            "string(20) @pattern(\"^[^(]*$\")",
            "string(20) @pattern(\"^[^)]*$\")",
            "string(20) @length(min=2) -- the code (A or B",
            "string(20) @search(like) @length(30)",
            "string(20) @Size(max=10) @notblank",
            "string(20) -- a label (open"
        }) {
            assertEquals(Collections.emptyList(), AnnotationWords.unclosed(line), line);
        }
    }

    /** The loader says it under the rule engine only, once - for a project with rule sets of its own too. */
    @Test
    public void theLoaderSaysAnOpenBracketForTheRuleEngineOnlyAndOnce() {
        Map<String, String> fields = new LinkedHashMap<String, String>();
        fields.put("name", "string(50)! @length(min=2 -- name");

        new Probe().parse(fields);
        assertEquals(Collections.emptyList(), ConsoleLog.storedLogs("DSL_WARN"), "2.x: as before");

        BaseFieldType.ruleEngineTypes(true);
        System.setProperty(RulesConfig.PROP_RULES_ADD, "com.acme.probe.UiMarkerRules");
        new Probe().parse(fields);
        new Probe().parse(fields);
        assertEquals(
                Collections.singletonList(
                        "[petstore] Category.name: @length( is not closed - its arguments are not read"),
                ConsoleLog.storedLogs("DSL_WARN"));
    }

    private static final class Probe extends AbstractModelLoader {
        void parse(Map<String, String> fields) {
            setModelLoaderContext(ModelLoaderContext.createForRuntime("petstore", "."));
            parseField(fields, "Category");
        }
    }
}
