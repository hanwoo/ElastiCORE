package io.elasticore.base.model.loader.module;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The words after '@' that ElastiCORE reads on an entity or DTO line, and the
 * warning for one it does not (issue 399): "@serch(like)" or "@requird" used
 * to be dropped without a word, and validation passed.
 *
 * Known is what the loaders, the 2.x publishers and the rule engine read -
 * names and aliases alike, since a project may write any of them - and, for
 * one domain, the names its env.yml annotations: setting declares. Never
 * warned about: a name with ':' or '.', which is written through to the code
 * or reads a property ({@code @jpa:Version}, {@code @dto:a.b.Mask(...)}, {@code @entity:Convert},
 * {@code @env:maskphone}, {@code @rollup.target}); a word in the "--" text; an '@' inside a
 * word (an e-mail address). A project that adds rule sets of its own reads
 * words ElastiCORE cannot know (a team marker such as @secret), so its words
 * are not checked at all.
 */
public final class AnnotationWords {

    private AnnotationWords() {}

    /**
     * Every annotation name ElastiCORE reads on an entity, DTO or meta: line,
     * lowercased as the loader stores it. A word added to a hasDsl / hasAnnotation /
     * getMetaAnnotationValue (or any other reader) must be added here too;
     * AnnotationWordsTest checks the main sources for it.
     */
    static final Set<String> KNOWN = Collections.unmodifiableSet(new TreeSet<String>(Arrays.asList(
            "abstract",
            "access",
            "aggregate",
            "api",
            "audited",
            "auth",
            "authorization",
            "autogen",
            "autoincrement",
            "autorelation",
            "autosearch",
            "behavior",
            "bidxdigits",
            "bidxof",
            "calcrequired",
            "cascade",
            "cascade_field",
            "chkdelete",
            "client",
            "code",
            "col",
            "column",
            "columndef",
            "columndefinition",
            "comment",
            "compute",
            "contenttype",
            "count",
            "createdby",
            "createddate",
            "datasource",
            "db",
            "def",
            "default",
            "deferred",
            "delete",
            "deleted",
            "deletemapping",
            "desc",
            "description",
            "disable",
            "discrim",
            "discriminator",
            "dto",
            "dtotype",
            "dtype",
            "dynamicinsert",
            "dynamicupdate",
            "editable",
            "email",
            "embeddable",
            "embedded",
            "encrypt",
            "event",
            "example",
            "expose",
            "extend",
            "factory",
            "fetch",
            "fetchjoin",
            "filter",
            "fk",
            "fn",
            "forceupdate",
            "foreignkey",
            "format",
            "formula",
            "function",
            "future",
            "futureorpresent",
            "generated",
            "genid",
            "get",
            "getmapping",
            "grpc",
            "html",
            "httpendpoint",
            "id",
            "identity",
            "idof",
            "idref",
            "idx",
            "ignore",
            "immutable",
            "implements",
            "includejson",
            "includenull",
            "index",
            "invariant",
            "jdbctype",
            "join",
            "joinby",
            "joinfield",
            "json",
            "jsondeserialize",
            "jsonignore",
            "jsoninclude",
            "jsonproperty",
            "jsonserialize",
            "jsonview",
            "kind",
            "label",
            "lastmodifiedby",
            "lastmodifieddate",
            "len",
            "length",
            "lob",
            "login",
            "longtext",
            "manytomany",
            "manytoone",
            "mapped",
            "mappedby",
            "mapping",
            "max",
            "maxsize",
            "maxval",
            "maxvalue",
            "min",
            "minsize",
            "minval",
            "minvalue",
            "name",
            "nn",
            "noinput",
            "nooutput",
            "notaudited",
            "notblank",
            "notnull",
            "objectref",
            "ondelete",
            "onetomany",
            "onetoone",
            "orphanremoval",
            "owner",
            "pageable",
            "password",
            "past",
            "pastorpresent",
            "pattern",
            "pk",
            "plain",
            "post",
            "postmapping",
            "prim",
            "primitive",
            "proto",
            "protobug",
            "put",
            "putmapping",
            "readonly",
            "ref",
            "reference",
            "refresh",
            "repository",
            "required",
            "restexclude",
            "role",
            "rolldown",
            "rollup",
            "rolluptarget",
            "root",
            "runtime",
            "s",
            "safe",
            "schema",
            "search",
            "searchable",
            "searchbypass",
            "searchresult",
            "sensitive",
            "sequence",
            "server",
            "service",
            "signin",
            "size",
            "snapshot",
            "sort",
            "specification",
            "sqlsource",
            "srch",
            "stamp",
            "statefield",
            "staticvalues",
            "table",
            "target",
            "tbl",
            "template",
            "terms",
            "text",
            "transient",
            "type",
            "unique",
            "updatable",
            "url",
            "version",
            "view",
            "writeonly",
            "writeonlyshadow")));

    /**
     * What to write instead of @relation(mappedBy=...), named in place of a guess.
     * It is how schema.yml describes a relation, and the annotation and DSL guides
     * used to show it as a DSL annotation: a project that copied it believes it set
     * mappedBy, while the field stayed what it is without it. mappedBy is written on
     * the relation itself - @OneToMany for a collection, @OneToOne for one entity.
     */
    static String relationInstead(String line) {
        // As the loader reads a type name: List in any case.
        String type = line == null ? "" : line.trim().toLowerCase(Locale.ROOT);
        return type.startsWith("list<") || type.startsWith("set<")
                ? "OneToMany(mappedBy=...)"
                : "OneToOne(mappedBy=...)";
    }

    /** An annotation and its brackets, as the loader reads them (AbstractModelLoader.loadAnnotationMap). */
    static final Pattern ANNOTATION = Pattern.compile(
            "@([\\w:.]+(?:[:]\\w+)?)(?:\\((([^()]*|\\((?:[^()]|\\([^()]*\\))*\\)|\"[^\"]*\")*?)\\))?", Pattern.DOTALL);

    /** A class name: a word with a dot in it, which is how a project names a rule set of its own. */
    private static final Pattern CLASS_NAME = Pattern.compile("[A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)+");

    /**
     * The words after '@' written on a line, as written, that are to be checked:
     * before the "--" text, at the start or after a non-word character, without
     * ':' or '.'.
     */
    static List<String> written(String line) {
        List<String> out = new ArrayList<String>();
        if (line == null) return out;
        String text = line;
        int comment = text.indexOf(" --");
        if (comment < 0 && text.startsWith("--")) comment = 0;
        if (comment >= 0) text = text.substring(0, comment);
        Matcher m = ANNOTATION.matcher(text);
        while (m.find()) {
            String name = m.group(1);
            if (m.start() > 0) {
                char before = text.charAt(m.start() - 1);
                if (Character.isLetterOrDigit(before) || before == '_') continue;
            }
            if (name.indexOf(':') >= 0 || name.indexOf('.') >= 0) continue;
            out.add(name);
        }
        return out;
    }

    /**
     * The annotations written on a line, before the "--" text, whose '(' is not closed (issue 449). The
     * brackets are optional to {@link #ANNOTATION}: with no ')' that closes them the bare name matches,
     * and the arguments after its '(' are not read. A '(' or ')' inside a quoted value the loader reads
     * (issue 267) closes nothing early and is not one.
     */
    static List<String> unclosed(String line) {
        List<String> out = new ArrayList<String>();
        if (line == null) return out;
        String text = line;
        int comment = text.indexOf(" --");
        if (comment < 0 && text.startsWith("--")) comment = 0;
        if (comment >= 0) text = text.substring(0, comment);
        Matcher m = ANNOTATION.matcher(text);
        while (m.find()) {
            if (m.end() == m.end(1) && m.end() < text.length() && text.charAt(m.end()) == '(') out.add(m.group(1));
        }
        return out;
    }

    /** The warnings for the annotations of a line whose '(' is not closed; empty when there are none. */
    static List<String> unclosedWarnings(String domain, String where, String line) {
        List<String> out = new ArrayList<String>();
        for (String name : unclosed(line)) {
            out.add(String.format("[%s] %s: @%s( is not closed - its arguments are not read", domain, where, name));
        }
        return out;
    }

    /** The names a domain's env.yml annotations: setting declares, lowercased. */
    static Set<String> declared(Map<String, Object> config) {
        Set<String> out = new HashSet<String>();
        Object annotations = config == null ? null : config.get("annotations");
        if (annotations instanceof Map) {
            for (Object key : ((Map<?, ?>) annotations).keySet()) {
                if (key != null) out.add(String.valueOf(key).toLowerCase(Locale.ROOT));
            }
        }
        return out;
    }

    /**
     * Whether the project adds rule sets of its own - a class name in the
     * domain's publisher.rules or in the build's rule properties. Its rules may
     * read any word, so none is checked.
     */
    static boolean teamRules(Map<String, Object> config) {
        Object publisher = config == null ? null : config.get("publisher");
        Object rules = publisher instanceof Map ? ((Map<?, ?>) publisher).get("rules") : null;
        if (rules != null && CLASS_NAME.matcher(String.valueOf(rules)).find()) return true;
        for (String key : new String[] {
            io.elasticore.base.model.pub.rules.RulesConfig.PROP_RULES,
            io.elasticore.base.model.pub.rules.RulesConfig.PROP_RULES_ADD
        }) {
            String value = System.getProperty(key);
            if (value != null && CLASS_NAME.matcher(value).find()) return true;
        }
        return false;
    }

    /**
     * The warnings for the words of a line ElastiCORE does not read; empty when
     * there are none.
     *
     * @param domain   the domain, as the warning names it
     * @param where    the entity or DTO and the field ("Category.name"), or the meta line ("Category meta")
     * @param line     the line as written
     * @param declared the names env.yml declares for the domain
     */
    static List<String> warnings(String domain, String where, String line, Set<String> declared) {
        List<String> out = new ArrayList<String>();
        for (String word : written(line)) {
            String key = word.toLowerCase(Locale.ROOT);
            if (KNOWN.contains(key) || (declared != null && declared.contains(key))) continue;
            String close = "relation".equals(key) ? relationInstead(line) : suggestion(key);
            out.add(String.format(
                    "[%s] %s: @%s is not an annotation ElastiCORE reads%s",
                    domain, where, word, close == null ? "; it is ignored" : " - did you mean @" + close + "?"));
        }
        return out;
    }

    /**
     * The one known name close to a word, or null: the smallest edit distance
     * (a letter added, left out, changed or two swapped), at most 1 for a word of
     * four letters or less and 2 for a longer one, held by exactly one name. A
     * longer word is not matched with an abbreviation (srch, len): "serch" means search.
     */
    static String suggestion(String word) {
        String w = word.toLowerCase(Locale.ROOT);
        int limit = w.length() <= 4 ? 1 : 2;
        int best = limit + 1;
        List<String> at = new ArrayList<String>();
        for (String known : KNOWN) {
            // Nor with a name of one or two letters (s, nn, db): a short word near it is no evidence.
            if (known.length() <= 2 || (w.length() >= 5 && known.length() < 5)) continue;
            if (Math.abs(known.length() - w.length()) > limit) continue;
            int d = distance(w, known);
            if (d < best) {
                best = d;
                at.clear();
                at.add(known);
            } else if (d == best) {
                at.add(known);
            }
        }
        return best <= limit && at.size() == 1 ? at.get(0) : null;
    }

    /** The optimal string alignment distance: insertions, deletions, substitutions and adjacent swaps. */
    static int distance(String a, String b) {
        int[][] d = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) d[i][0] = i;
        for (int j = 0; j <= b.length(); j++) d[0][j] = j;
        for (int i = 1; i <= a.length(); i++) {
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
                }
            }
        }
        return d[a.length()][b.length()];
    }
}
