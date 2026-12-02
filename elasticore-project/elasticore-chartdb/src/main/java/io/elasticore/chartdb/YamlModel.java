package io.elasticore.chartdb;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The model files of a blueprint as text that is changed a line at a time.
 *
 * A diagram that was edited is brought back into a blueprint someone wrote by hand, so nothing but
 * the line that declares the changed fact may change: the comments, the alignment, the line ends and
 * every annotation the diagram knows nothing of stay as they are. The files are therefore not parsed
 * into a model and written again; they are read as lines, the line of each entity and each field is
 * found, and an edit rewrites that one line.
 *
 * <pre>
 * entity:
 *   Product:                      header
 *     meta: entity @root ...      meta (and the lines it continues on)
 *     fields:
 *       code: string(40)! @unique -- 상품 코드     a field: its type word, then the rest
 * </pre>
 */
final class YamlModel {

    /** One model file. */
    static final class Source {
        final File file;
        final List<String> lines;
        final String eol;
        final boolean endsWithEol;
        boolean dirty;

        Source(File file) throws IOException {
            this.file = file;
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            this.eol = text.contains("\r\n") ? "\r\n" : "\n";
            this.endsWithEol = text.endsWith("\n");
            String[] split = text.split("\r?\n", -1);
            this.lines = new ArrayList<String>(Arrays.asList(split));
            if (endsWithEol) lines.remove(lines.size() - 1);
        }

        void write() throws IOException {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < lines.size(); i++) {
                b.append(lines.get(i));
                if (i < lines.size() - 1 || endsWithEol) b.append(eol);
            }
            Files.write(file.toPath(), b.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    /** An entity's lines in its file. Line numbers are indexes into the file's lines and move with an edit. */
    static final class EntityLines {
        Source source;
        String domain, name;
        int header, meta = -1, metaEnd = -1, fieldsKey = -1;
        String fieldIndent;
        final Map<String, Integer> fields = new LinkedHashMap<String, Integer>();
        int lastField = -1;
    }

    private static final Pattern KEY = Pattern.compile("^(\\s*)([A-Za-z_][A-Za-z0-9_]*):(\\s*)(.*)$");

    final List<Source> sources = new ArrayList<Source>();
    /** "domain/Entity" -> its lines */
    final Map<String, EntityLines> entities = new LinkedHashMap<String, EntityLines>();

    static YamlModel read(File blueprintRoot) throws IOException {
        YamlModel model = new YamlModel();
        File[] domains = blueprintRoot.listFiles();
        if (domains == null) return model;
        Arrays.sort(domains);
        for (File domain : domains) {
            if (!new File(domain, "env.yml").isFile()) continue;
            File[] files = new File(domain, "model").listFiles();
            if (files == null) continue;
            Arrays.sort(files);
            for (File f : files) {
                if (!f.isFile() || !(f.getName().endsWith(".yml") || f.getName().endsWith(".yaml"))) continue;
                Source source = new Source(f);
                model.sources.add(source);
                model.index(source, domain.getName());
            }
        }
        return model;
    }

    /** Finds the entities of a file again - after an edit that moved lines. */
    void reindex(Source source) {
        String domain = null;
        List<String> stale = new ArrayList<String>();
        for (Map.Entry<String, EntityLines> e : entities.entrySet()) {
            if (e.getValue().source == source) {
                stale.add(e.getKey());
                domain = e.getValue().domain;
            }
        }
        for (String key : stale) entities.remove(key);
        if (domain == null) domain = source.file.getParentFile().getParentFile().getName();
        index(source, domain);
    }

    private void index(Source source, String domain) {
        String section = null;
        int entityIndent = -1, innerIndent = -1, fieldIndent = -1;
        EntityLines current = null;
        boolean inFields = false;
        for (int i = 0; i < source.lines.size(); i++) {
            String line = source.lines.get(i);
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
            int indent = line.length() - line.replaceAll("^\\s+", "").length();
            Matcher key = KEY.matcher(line);
            if (indent == 0) {
                section = key.matches() ? key.group(2) : null;
                entityIndent = -1;
                current = null;
                continue;
            }
            if (!"entity".equals(section)) continue;
            if (entityIndent < 0) entityIndent = indent;
            if (indent == entityIndent && key.matches()) {
                current = new EntityLines();
                current.source = source;
                current.domain = domain;
                current.name = key.group(2);
                current.header = i;
                entities.put(domain + "/" + current.name, current);
                innerIndent = -1;
                fieldIndent = -1;
                inFields = false;
                continue;
            }
            if (current == null) continue;
            if (innerIndent < 0) innerIndent = indent;
            if (indent == innerIndent && key.matches()) {
                inFields = "fields".equals(key.group(2));
                if (inFields) current.fieldsKey = i;
                if ("meta".equals(key.group(2))) {
                    current.meta = i;
                    current.metaEnd = i;
                }
                continue;
            }
            if (indent > innerIndent && current.meta >= 0 && current.fieldsKey < 0 && !inFields && current.metaEnd == i - 1) {
                // A plain value goes on over the lines indented under it.
                current.metaEnd = i;
                continue;
            }
            if (inFields && indent > innerIndent && key.matches()) {
                if (fieldIndent < 0) fieldIndent = indent;
                if (indent == fieldIndent) {
                    current.fields.put(key.group(2), i);
                    current.lastField = i;
                    current.fieldIndent = key.group(1);
                }
            }
        }
    }

    EntityLines entity(String domain, String name) {
        return entities.get(domain + "/" + name);
    }

    // ---- one field line ---------------------------------------------------------------------

    /** A field line taken apart: what is before the type word, the word, and what follows it. */
    static final class FieldLine {
        String head, type, tail;
        /** Whether the value can be edited as text: not one quoted scalar, whose inside is another syntax. */
        boolean plain;

        String text() {
            return head + type + tail;
        }
    }

    private static final Pattern TYPE = Pattern.compile("^([A-Za-z_][A-Za-z0-9_<>,\\[\\] ]*?)(\\([^)]*\\))?(!)?$");

    static FieldLine field(String line) {
        FieldLine f = new FieldLine();
        Matcher key = KEY.matcher(line);
        if (!key.matches()) return null;
        String value = key.group(4);
        f.head = line.substring(0, line.length() - value.length());
        f.plain = !value.startsWith("\"") && !value.startsWith("'") && !value.isEmpty();
        int space = 0;
        // The type word ends at the first blank outside <...>: List<Tag> is one word.
        int depth = 0;
        for (; space < value.length(); space++) {
            char c = value.charAt(space);
            if (c == '<' || c == '(') depth++;
            if (c == '>' || c == ')') depth--;
            if (Character.isWhitespace(c) && depth <= 0) break;
        }
        f.type = value.substring(0, space);
        f.tail = value.substring(space);
        return f;
    }

    /** {@code string(40)!} with or without its {@code !}. */
    static String required(String type, boolean required) {
        boolean has = type.endsWith("!");
        if (has == required) return type;
        return required ? type + "!" : type.substring(0, type.length() - 1);
    }

    /** The type word with another size - {@code (60)}, {@code (12.2)} - or none. */
    static String sized(String type, String size) {
        Matcher m = TYPE.matcher(type);
        if (!m.matches()) return type;
        return m.group(1) + (size == null ? "" : "(" + size + ")") + (m.group(3) == null ? "" : "!");
    }

    /** The type word with another name, its {@code !} kept and its size given. */
    static String named(String type, String name, String size) {
        Matcher m = TYPE.matcher(type);
        boolean required = m.matches() ? m.group(3) != null : type.endsWith("!");
        return name + (size == null ? "" : "(" + size + ")") + (required ? "!" : "");
    }

    /** The rest of the line with {@code @word} right after the type, unless it is there. */
    static String with(String tail, String annotation) {
        if (has(tail, annotation)) return tail;
        return " @" + annotation + tail;
    }

    static String without(String tail, String annotation) {
        return tail.replaceAll("(?i)\\s+@" + Pattern.quote(annotation) + "(\\([^)]*\\))?(?![A-Za-z0-9_:(])", "");
    }

    static boolean has(String tail, String annotation) {
        return Pattern.compile("(?i)(^|\\s)@" + Pattern.quote(annotation) + "(?![A-Za-z0-9_:])").matcher(tail).find();
    }
}
