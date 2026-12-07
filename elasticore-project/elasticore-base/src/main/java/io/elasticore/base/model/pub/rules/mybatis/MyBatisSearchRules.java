package io.elasticore.base.model.pub.rules.mybatis;

import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.base.EncryptRules;
import io.elasticore.base.model.pub.rules.base.SearchDtoBaseRules;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * The conditions of a search DTO, for the MyBatis mapper's WHERE clause.
 *
 * Read from the same search DTO the JPA mapper's toSpec reads, the same way
 * (MapperSpecRules): which fields search, by what, under which property. One
 * line each in the "search" block, as tab-separated words - the operator, the
 * entity path, the search DTO property and the value's type - which
 * MyBatisMapperRules turns into SQL once it knows the entity's columns. A
 * condition the search DTO derived (no @search of the field's own) has a
 * fifth word, "derived" (isDerived); a reader drops it with words().
 *
 * Operators: eq, ne, gt, ge, lt, le; like (contains), ilike (contains,
 * ignoring case), ieq (equal ignoring case); prefix, iprefix, suffix,
 * isuffix; in; between (a From/To pair); isnull (an xEmpty yes or no); auto
 * (like when the value carries a %, equal otherwise); words (WORDS).
 */
public class MyBatisSearchRules implements CodeRules {

    public static final String TARGET = "mybatisSearch";
    public static final String BLOCK = "search";

    @Rule(value = "mybatis-search-field", target = TARGET, order = 10)
    void field(EntitySpec e, FieldSpec f) {
        // A condition the search DTO rule derived counts as declared, as in the mapper.
        String derived = f.derivedSearch();
        boolean searched = f.hasDsl("search") || f.hasDslAny("searchable", "s", "srch", "filter");
        if (!searched && derived == null) return;
        // A relation's id the search DTO flattened carries an @searchable(eq) of the generator's: written only
        // when the relation carries a @search of its own.
        boolean written = searched && !f.flattenedUnsearched();
        // As in the mapper: the search DTO dropped it for its flattened id.
        if (SearchDtoBaseRules.searchedByItsFlattenedId(f)) return;
        if (SearchDtoBaseRules.flattensAReferenceById(e, f)) return;
        SourceCode c = ctx(e);
        // A @formula is JPA's SELECT expression, not a column of the table:
        // MyBatis cannot search by it. Left out of the conditions, it also
        // does not count as one, so an update by condition naming only it is
        // refused rather than run on every row. Said only for a @search the
        // developer wrote: a condition @expose derived asks nothing of them
        // (issue 408).
        if (f.hasDsl("formula")) {
            if (written) {
                SourceCode.dslWarnOnce(String.format(
                        "[%s] %s.%s: a @formula field is not searched under mode: %s" + " - it is not a %s.",
                        e.domainClassName(),
                        e.getName(),
                        f.name(),
                        mode(e),
                        MONGO.equals(mode(e)) ? "value of the document" : "column of the table"));
            }
            return;
        }
        // "@search(words: a, b.c)": one line, its paths joined by commas; the mapper XML
        // (MyBatisMapperRules) and the MongoDB Criteria (MongoRepositoryRules) resolve each (issue 410).
        java.util.List<String> words = SearchDtoBaseRules.wordsOf(f);
        if (words != null) {
            if (!words.isEmpty()) {
                c.line(BLOCK, "%s\t%s\t%s\t%s", WORDS, String.join(",", words), f.name(), "String");
                // 3.0 left it out under MyBatis and MongoDB: elcoreMigrationCheck names it (issue 406).
                io.elasticore.base.model.pub.rules.UpgradeNotes.record(
                        io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.WORDS_SEARCH,
                        "[" + e.domainClassName() + "] " + e.getName() + "." + f.name(),
                        mode(e) + "\t" + String.join(", ", words));
            }
            return;
        }

        String raw = f.dslValueAny("searchable", "search", "s", "srch", "filter");
        if (raw == null && derived != null) raw = derived;
        String condition = "auto";
        String prop = f.name();
        if (raw != null) {
            String[] items = raw.split(",");
            condition = items[0].trim();
            if (items.length > 1 && !items[1].trim().isEmpty()) prop = items[1].trim();
            if (condition.isEmpty()) condition = "auto";
        }
        condition = SearchDtoBaseRules.effectiveCondition(c, f, condition);

        String path = f.name();
        String ref = f.dslValue("ref");
        if (ref != null && !ref.isEmpty()) path = ref;

        // An encrypted column is compared by its blind index (EncryptRules): "bidx", the index field, the value.
        FieldSpec encrypted = path.indexOf('.') >= 0 ? null : EncryptRules.encryptedTarget(e, f, path);
        if (encrypted != null) {
            boolean own = f.hasDsl(EncryptRules.ENCRYPT);
            FieldSpec index = EncryptRules.indexOf(e, encrypted.name());
            if (EncryptRules.equality(condition) && index != null) {
                c.line(
                        BLOCK,
                        "%s\t%s\t%s\t%s",
                        index.hasDsl(EncryptRules.INDEX_DIGITS) ? "bidxdigits" : "bidx",
                        index.name(),
                        prop,
                        "String");
            } else if (!own) {
                // The entity's own @search was checked with the model (SpecFactory.prepareEncrypt).
                io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                        "[%s] %s.%s: %s is encrypted, and an encrypted column is searched by equality only, by the"
                                + " blind index @search(eq) on the entity gives it",
                        e.domainClassName(), e.searchDtoClassName(), f.name(), encrypted.name()));
            }
            return;
        }

        String op = operator(condition);
        if (op == null) {
            // MapperSpecRules says why in its own warning; the search is by equality.
            op = "eq";
        }
        // On a single value the search DTO carries one value too, and JPA's
        // in() over it is an equality - so is this.
        if ("in".equals(op) && !f.isList()) op = "eq";
        if (f.isList()) {
            if (!"in".equals(op)) {
                if (written) {
                    SourceCode.dslWarnOnce(String.format(
                            "[%s] %s.%s: a search on one element of a collection is not"
                                    + " written for %s; the condition is left out.",
                            e.domainClassName(), e.getName(), f.name(), MONGO.equals(mode(e)) ? "MongoDB" : "MyBatis"));
                }
                return;
            }
        }
        String type = f.isList() ? f.coreItemType() : f.typeName();
        if (written) {
            c.line(BLOCK, "%s\t%s\t%s\t%s", op, path, prop, type);
        } else {
            // Marked, so that a mapper which cannot apply it leaves it out without a word (isDerived).
            c.line(BLOCK, "%s\t%s\t%s\t%s\t%s", op, path, prop, type, DERIVED);
        }
    }

    /**
     * The setting of a search DTO's spec that names the mode its conditions are read for - "mybatis" or "mongo" -
     * which the warnings name. Set by the generator; MyBatis when it is not set.
     */
    public static final String MODE = "elasticore.searchMode";

    static final String MONGO = "mongo";

    /** The mode the conditions are read for: "mongo", or "mybatis". */
    static String mode(EntitySpec e) {
        return MONGO.equals(e.config(MODE)) ? MONGO : "mybatis";
    }

    /**
     * The operator of {@code @search(words: ...)}: its path is the fields, joined by commas, each word of the text
     * is looked for in - an AND over the words of an OR over the fields, as the JPA code's Words.match.
     */
    public static final String WORDS = "words";

    /** The fifth word of a condition @expose derived, not the developer's @search (issue 408). */
    public static final String DERIVED = "derived";

    /**
     * Whether a condition of the "search" block was derived (@expose) rather than written: a mapper that cannot apply
     * a derived one leaves it out without a warning - the developer wrote nothing to change.
     */
    public static boolean isDerived(String[] condition) {
        return condition.length > 4 && DERIVED.equals(condition[4]);
    }

    /** A condition as its four words - operator, path, property, type - without the derived mark. */
    public static String[] words(String[] condition) {
        return condition.length == 4 ? condition : java.util.Arrays.copyOf(condition, 4);
    }

    /**
     * The condition as one of the operators MyBatisMapperRules writes, or null for an unknown one. GET /schema/info
     * reads JPA's conditions through it too (SchemaSearch), whose mapper writes the same ones.
     */
    public static String operator(String condition) {
        if (condition == null || condition.isEmpty() || "auto".equals(condition)) return "auto";
        if (SearchDtoBaseRules.isNullCheck(condition)) return "isnull";
        switch (condition) {
            case "eq": case "=": return "eq";
            case "!=": return "ne";
            case ">": return "gt";
            case ">=": return "ge";
            case "<": return "lt";
            case "<=": return "le";
            case "like": case "%_%": case "%%": return "like";
            case "%__%": return "ilike";
            case "__=": case "=__": return "ieq";
            case "in": return "in";
            case "between": case "~": return "between";
            default: break;
        }
        if (condition.length() > 1 && condition.startsWith("%")) return condition.endsWith("__") ? "isuffix" : "suffix";
        if (condition.length() > 1 && condition.endsWith("%")) return condition.startsWith("__") ? "iprefix" : "prefix";
        return null;
    }
}
