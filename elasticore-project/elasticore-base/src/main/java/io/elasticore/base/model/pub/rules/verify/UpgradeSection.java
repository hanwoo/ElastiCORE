package io.elasticore.base.model.pub.rules.verify;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The section "Changes 3.1 makes in this project" of elcoreMigrationCheck's
 * report (issue 406), for a project 3.0 generated: what this run writes
 * differently from 3.0, each item with the subsection of the migration
 * guide's "3.0 -> 3.1" that says what to do. Built from facts the run has -
 * what the rules recorded (UpgradeNotes), the merge base, the project's
 * sources, the stored warnings and notices. What it cannot compute cheaply is
 * listed as a reminder, never guessed. Nothing here fails the check.
 */
final class UpgradeSection {

    /** Where each item is explained: the guide and its chapter. */
    static final String GUIDE = "elasticore-migration-guide.md, \"3.0 \u2192 3.1\"";

    // The guide's subsections, as titled there (English).
    static final String HTML = "html fields: the clean and plain methods";
    static final String ONE_TO_ONE = "@OneToOne(mappedBy) under JPA: the inverse column";
    static final String LIFECYCLE = "Layered states: commands and read-only fields";
    static final String NESTED = "Nested rows for the holder's readers";
    static final String SEARCH = "Search DTO properties";
    static final String WORDS = "Words search under MyBatis and MongoDB";
    static final String WARNINGS = "Misspelled annotations and @relation";
    static final String REMOVED = "Removed DSL: domainService, processManager, @specification";
    static final String ROOT_ENV = "The root blueprint/env.yml";
    static final String FIELD_ERRORS = "fieldErrors: values and labels";
    static final String TYPESCRIPT = "TypeScript client: XxxColumns";
    static final String SMALLER = "Smaller changes";

    /** The section's heading in the report. */
    static final String HEADING = "Changes 3.1 makes in this project";

    final Map<String, String> carriedRows = new LinkedHashMap<String, String>();
    final Map<String, String> searchDtos = new TreeMap<String, String>();

    /** Whether the search DTOs could be compared: the project has a merge base. */
    boolean searchCompared = true;

    final List<String> cleanClashes = new ArrayList<String>();
    final List<String> rootEnvs = new ArrayList<String>();
    final List<String> notices = new ArrayList<String>();
    final Map<String, String> inverseOneToOnes = new LinkedHashMap<String, String>();
    final Map<String, String> lifecycles = new LinkedHashMap<String, String>();
    final Map<String, String> wordsSearches = new LinkedHashMap<String, String>();
    final List<String> unknownAnnotations = new ArrayList<String>();
    final List<String> apiErrorsKept = new ArrayList<String>();

    /** The DSL warning a word after @ that nothing reads gets (issues 399, 403). */
    static final String UNKNOWN_ANNOTATION = "is not an annotation ElastiCORE reads";

    /** Whether any item was found - the reminders aside. */
    boolean found() {
        return !carriedRows.isEmpty()
                || !searchDtos.isEmpty()
                || !cleanClashes.isEmpty()
                || !rootEnvs.isEmpty()
                || !notices.isEmpty()
                || !inverseOneToOnes.isEmpty()
                || !lifecycles.isEmpty()
                || !wordsSearches.isEmpty()
                || !unknownAnnotations.isEmpty()
                || !apiErrorsKept.isEmpty();
    }

    /** The section, as markdown. */
    String render() {
        StringBuilder b = new StringBuilder();
        b.append("\n## ").append(HEADING).append("\n\n");
        b.append("What 3.1 generates differently from 3.0, found in this project's model and in what this run would\n")
                .append("write. Each item names the subsection of ")
                .append(GUIDE)
                .append(
                        " that says what to do and how to keep the 3.0\nbehaviour where there is a way. The items come from"
                                + " the model, so a project already built with 3.1 sees them again:\nonce done, they need nothing"
                                + " more. None of it fails the check.\n");

        item(
                b,
                HTML,
                "Owned services that declare a method of a name the CoreService now has - make yours the"
                        + " override (same parameters, protected or public; Kotlin: `override`), or rename it:",
                cleanClashes);

        List<String> inverse = new ArrayList<String>();
        for (Map.Entry<String, String> en : inverseOneToOnes.entrySet()) {
            String[] v = en.getValue().split("\t", -1);
            inverse.add("`" + en.getKey() + "`: no column of its own in `" + v[0] + "` any more; the relation is the"
                    + " key column of `" + (v.length > 1 ? v[1] : "") + "`");
        }
        item(b, ONE_TO_ONE, "Copy the data to the owning side before you drop the old column:", inverse);

        List<String> moves = new ArrayList<String>();
        for (Map.Entry<String, String> en : lifecycles.entrySet()) {
            String[] v = en.getValue().split("\t", -1);
            moves.add("`" + en.getKey() + "`: commands " + backquoted(v[0])
                    + (v.length > 1 && !v[1].isEmpty() ? "; no longer written by a request: " + backquoted(v[1]) : ""));
        }
        item(b, LIFECYCLE, "A client that changed the state with an update calls the command instead:", moves);

        List<String> rows = new ArrayList<String>();
        for (Map.Entry<String, String> en : carriedRows.entrySet()) {
            String[] v = en.getValue().split(", ", 2);
            rows.add("`" + en.getKey() + "` now carries `" + v[0] + "`" + (v.length > 1 ? " (" + v[1] + ")" : ""));
        }
        item(b, NESTED, "Responses gain these rows; `config: nestedRows: public` keeps them out as 3.0 did:", rows);

        List<String> search = new ArrayList<String>();
        for (Map.Entry<String, String> en : searchDtos.entrySet()) {
            search.add("`" + en.getKey() + "`: " + en.getValue());
        }
        if (searchCompared) {
            item(
                    b,
                    SEARCH,
                    "Search DTOs whose properties differ from the last build (`.elasticore/generated-base.zip`)"
                            + " - from 3.1, or from a DSL change since; the TypeScript `XxxSrchDTO.ts` changes the same way:",
                    search);
        } else {
            b.append("\n### ")
                    .append(SEARCH)
                    .append("\n\n")
                    .append("Not compared: the project has no `.elasticore/generated-base.zip` (merge = false). After"
                            + " the build, read the diff of the `*SrchDTO` files.\n");
        }

        List<String> words = new ArrayList<String>();
        for (Map.Entry<String, String> en : wordsSearches.entrySet()) {
            String[] v = en.getValue().split("\t", -1);
            int dot = en.getKey().lastIndexOf('.');
            String entity = dot > 0 ? en.getKey().substring(0, dot) : en.getKey();
            String property = dot > 0 ? en.getKey().substring(dot + 1) : "";
            words.add("the search of `" + entity + "` by `" + property + "` (mode: " + v[0] + "): now looks in "
                    + backquoted(v.length > 1 ? v[1] : ""));
        }
        item(
                b,
                WORDS,
                "A search that sends these now narrows; 3.0 left the condition out and matched every row:",
                words);

        item(
                b,
                WARNINGS,
                "DSL warnings `-Pstrict` now fails on - fix the spelling, or write what `@relation` meant:",
                unknownAnnotations);

        item(b, REMOVED, "Notices - the build passes; write the replacement, then delete the declaration:", notices);

        item(
                b,
                ROOT_ENV,
                "Read from 3.1 and inherited by every domain of its folder (the build prints the count) - a"
                        + " `config: nestedRows` written only there was not read by 3.0 either:",
                rootEnvs);

        item(
                b,
                FIELD_ERRORS,
                "Edited `ApiErrors` files the build leaves as they are - they answer without `values`"
                        + " until you take over the change:",
                apiErrorsKept);

        b.append("\n### Not computed here\n\n");
        b.append("- ")
                .append(FIELD_ERRORS)
                .append(": every `fieldErrors` entry gains `values`, and a message"
                        + " written with `{0}` says the field's label.\n");
        b.append("- ")
                .append(TYPESCRIPT)
                .append(
                        ": the check does not run the TypeScript client (`elcore3ts`); an"
                                + " enumeration with other columns gains `XxxColumns`, and `apiSupport.ts` gains `fieldValues`.\n");
        b.append("- ")
                .append(SMALLER)
                .append(": contract tests (`testCode: contract`) gain cases; fewer search"
                        + " warnings under MyBatis and MongoDB.\n");
        return b.toString();
    }

    private static void item(StringBuilder b, String title, String what, List<String> items) {
        b.append("\n### ").append(title).append("\n\n");
        if (items.isEmpty()) {
            b.append("None found.\n");
            return;
        }
        b.append(what).append("\n\n");
        for (String i : items) b.append("- ").append(i).append('\n');
    }

    private static String backquoted(String list) {
        if (list == null || list.trim().isEmpty()) return "(none)";
        List<String> out = new ArrayList<String>();
        for (String s : list.split(",", -1)) {
            if (!s.trim().isEmpty()) out.add("`" + s.trim() + "`");
        }
        return String.join(", ", out);
    }

    // ---- search DTOs

    private static final Pattern JAVA_FIELD = Pattern.compile(
            "(?m)^\\s*(?:@[\\w.]+(?:\\([^)]*\\))?\\s+)*(?:private|protected|public)\\s+(?!static\\b)(?:final\\s+)?"
                    + "[\\w.<>\\[\\], ?]+?\\s+(\\w+)\\s*(?:=[^;]*)?;");
    private static final Pattern KOTLIN_FIELD = Pattern.compile("(?m)^\\s*(?:\\w+\\s+)*va[rl]\\s+`?(\\w+)`?\\s*:");

    /** The properties a search DTO source declares, in order: its fields (Java) or properties (Kotlin). */
    static Set<String> properties(String source, boolean kotlin) {
        Set<String> out = new LinkedHashSet<String>();
        Matcher m = (kotlin ? KOTLIN_FIELD : JAVA_FIELD).matcher(source);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    /** Whether a cache key names a search DTO source. */
    static boolean isSearchDto(String key) {
        return key.endsWith("SrchDTO.java") || key.endsWith("SrchDTO.kt");
    }

    /**
     * What a search DTO gains and loses against the base 3.0 wrote, or null when its properties are the same - or
     * there is no base, or it is no search DTO.
     */
    static String searchDtoChange(String key, String base, String generated) {
        if (base == null || generated == null || !isSearchDto(key)) return null;
        boolean kotlin = key.endsWith(".kt");
        Set<String> before = properties(base, kotlin);
        Set<String> after = properties(generated, kotlin);
        List<String> gained = new ArrayList<String>();
        for (String p : after) if (!before.contains(p)) gained.add("`" + p + "`");
        List<String> lost = new ArrayList<String>();
        for (String p : before) if (!after.contains(p)) lost.add("`" + p + "`");
        if (gained.isEmpty() && lost.isEmpty()) return null;
        StringBuilder b = new StringBuilder();
        if (!gained.isEmpty()) b.append("gains ").append(String.join(", ", gained));
        if (!lost.isEmpty()) {
            if (b.length() > 0) b.append("; ");
            b.append("loses ")
                    .append(String.join(", ", lost))
                    .append(" (a request that still sends it is not refused:" + " the property is ignored)");
        }
        return b.toString();
    }

    // ---- the clean and plain methods

    /**
     * The owned services that declare a method named as one of the CoreService's new pair. pairs: Entity#method ->
     * the row type, as HtmlRules records them; sources: the project's sources by path. An owned service is a class
     * that extends EntityCoreService (Java) or : EntityCoreService (Kotlin).
     */
    static List<String> cleanClashes(Map<String, String> pairs, Map<String, String> sources) {
        Map<String, List<String[]>> byEntity = new LinkedHashMap<String, List<String[]>>();
        for (Map.Entry<String, String> en : pairs.entrySet()) {
            int hash = en.getKey().indexOf('#');
            if (hash <= 0) continue;
            String entity = en.getKey().substring(0, hash);
            List<String[]> methods = byEntity.get(entity);
            if (methods == null) {
                methods = new ArrayList<String[]>();
                byEntity.put(entity, methods);
            }
            methods.add(new String[] {en.getKey().substring(hash + 1), en.getValue()});
        }
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, List<String[]>> en : byEntity.entrySet()) {
            String core = Pattern.quote(en.getKey() + "CoreService");
            Pattern extendsCore = Pattern.compile(
                    "(?:\\bextends\\s+(?:[\\w.]+\\.)?" + core + "\\b)|(?::\\s*(?:[\\w.]+\\.)?" + core + "\\s*\\()");
            for (Map.Entry<String, String> src : new TreeMap<String, String>(sources).entrySet()) {
                String text = src.getValue();
                if (text == null || !extendsCore.matcher(text).find()) continue;
                boolean kotlin = src.getKey().endsWith(".kt");
                for (String[] method : en.getValue()) {
                    if (!declares(text, method[0], kotlin)) continue;
                    out.add("`" + src.getKey() + "`: `" + method[0] + "` - the generated one is "
                            + (kotlin
                                    ? "`protected open fun " + method[0] + "(row: " + method[1]
                                            + ", html: String?): String?`"
                                    : "`protected String " + method[0] + "(" + method[1] + " row, String html)`"));
                }
            }
        }
        return out;
    }

    private static final Set<String> NOT_A_TYPE = new java.util.HashSet<String>(
            java.util.Arrays.asList("return", "else", "new", "throw", "case", "yield", "await"));

    /** Whether the source declares a method of that name - not only calls it. */
    static boolean declares(String text, String method, boolean kotlin) {
        String name = Pattern.quote(method);
        // A comment that names the method is no declaration: block comments and line comments go first.
        String source = text.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\n]*", "");
        if (kotlin)
            return Pattern.compile("\\bfun\\s+" + name + "\\s*\\(")
                    .matcher(source)
                    .find();
        Matcher m = Pattern.compile("(?m)^\\s*(?:@\\w+(?:\\([^)]*\\))?\\s+)*(?:(?:public|protected|private|static|final"
                        + "|synchronized|abstract)\\s+)*([A-Za-z_][\\w.<>\\[\\]?, ]*?)\\s+" + name + "\\s*\\(")
                .matcher(source);
        while (m.find()) {
            String type = m.group(1).trim();
            if (!NOT_A_TYPE.contains(type)) return true;
        }
        return false;
    }
}
