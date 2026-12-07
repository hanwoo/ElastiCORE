package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.verify.RuntimePackages;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A DTO field the response writes masked - the runtime's {@code @Mask}, named in env.yml as a {@code @dto:}
 * annotation - keeps its stored value on an update when the text sent is the stored value masked.
 *
 * <p>A client that reads a row and sends it back unchanged sends {@code 010-****-5678} for a phone it never saw.
 * Written as sent, that text replaced the number for good (issue 270). The update now compares the text with the
 * stored value masked by the runtime's own function - exactly what the response showed - and, when they are equal,
 * puts the stored value back on the DTO before the mapper writes it. Any other text is written as before; a create
 * has no stored value and writes what it is sent.
 *
 * <p>{@code @Mask(MaskType.X)} is compared with {@code MaskType.X.apply}, as it always was. An annotation with more
 * than the constant - the options of issue 355 ({@code head}, {@code tail}, {@code separator}, {@code keep},
 * {@code using}) or {@code scope} (issue 392) - is compared with {@code Masks.of(dto's class, "field")}, the
 * runtime's function of the DTO field's own annotation, so the generated code never repeats an option. The comparison
 * is made whatever the scope: a row of a list sent back carries masked text.
 *
 * <p>The stored value is the entity's, as read: an {@code @encrypt} field is decrypted by the persistence layer
 * (the JPA converter, the MyBatis type handler), so the comparison is with the plain value.
 *
 * <p>The mask is not a DSL word; the field is found by the annotation's class name -
 * {@code io.elasticore.springboot3.mask.Mask}, or the name {@code elasticore { runtimePackages }} renames it to when
 * the annotation is written with the project's package. The {@code MaskType} and {@code Masks} the code names are the
 * ones in the package of the annotation as written, so the generated comparison follows the annotation through the
 * rename.
 *
 * <p>An option the shape does not read ({@code head} on {@code PHONE}) or a negative number is a DSL warning, never
 * a failure of the build.
 *
 * <p>Every v3 update (PUT and PUT /batch, which calls it), over JPA, MyBatis and MongoDB, Java and Kotlin; the
 * 2.x-compatible service is not touched. A model without a masked field gets no line.
 */
public final class MaskedFields {

    /** The runtime's annotation. */
    public static final String MASK = "io.elasticore.springboot3.mask.Mask";

    /** {@code @a.b.Mask(...)}: the class name and what is in the parentheses. */
    private static final Pattern ANNOTATION =
            Pattern.compile("^@?\\s*([A-Za-z_$][A-Za-z0-9_$.]*)\\s*(?:\\((.*)\\))?\\s*$", Pattern.DOTALL);

    /** {@code [a.b.]MaskType.CONSTANT}. */
    private static final Pattern MASK_TYPE =
            Pattern.compile("^(?:[A-Za-z_$][A-Za-z0-9_$]*\\.)*MaskType\\.([A-Za-z_$][A-Za-z0-9_$]*)$");

    /** {@code [a.b.]MaskScope.CONSTANT}. */
    private static final Pattern MASK_SCOPE =
            Pattern.compile("^(?:[A-Za-z_$][A-Za-z0-9_$]*\\.)*MaskScope\\.([A-Za-z_$][A-Za-z0-9_$]*)$");

    /** {@code a.b.X.class} or {@code a.b.X::class}. */
    private static final Pattern CLASS_LITERAL = Pattern.compile("^[A-Za-z_$][A-Za-z0-9_$.]*(?:\\.class|::class)$");

    private static final Pattern INTEGER = Pattern.compile("^-?\\s*[0-9]+$");

    private static final Pattern NAME = Pattern.compile("^[A-Za-z_$][A-Za-z0-9_$]*$");

    /** The options of the annotation, as the runtime declares them. */
    private static final List<String> OPTIONS =
            Arrays.asList("value", "head", "tail", "separator", "keep", "using", "scope");

    private MaskedFields() {}

    /** A masked field: its name, and the function that masks it. */
    public static final class Masked {
        private final String field;
        private final String maskType;
        private final String masks;
        private final String shape;
        private final boolean inListOnly;
        private final String separator;

        Masked(String field, String maskType, String masks, String shape, boolean inListOnly, String separator) {
            this.field = field;
            this.maskType = maskType;
            this.masks = masks;
            this.shape = shape;
            this.inListOnly = inListOnly;
            this.separator = separator;
        }

        public String field() {
            return field;
        }

        /**
         * The qualified constant of {@code @Mask(MaskType.X)} - e.g. {@code io.elasticore.springboot3.mask.MaskType.PHONE}
         * - or null for an annotation with more than the constant.
         */
        public String maskType() {
            return maskType;
        }

        /** The MaskType constant the annotation shapes the value with (ALL when it names none); USING for a class. */
        public String shape() {
            return shape;
        }

        /** scope = MaskScope.LIST: masked only where many rows are written. */
        public boolean inListOnly() {
            return inListOnly;
        }

        /** PARTS: the separator as a string literal gives it, or null. */
        public String separator() {
            return separator;
        }

        /**
         * The expression of the function that masks the value: the MaskType constant, or the runtime's function of
         * the field's annotation on the class the expression names - {@code Masks.of(dto.getClass(), "phone")}.
         */
        public String function(String classExpression) {
            if (maskType != null) return maskType;
            return String.format("%s.of(%s, \"%s\")", masks, classExpression, field);
        }
    }

    /**
     * The fields of the entity's DTO that are written masked and stored as text in the entity under the same name.
     * A field the server sets (@readonly) is left out: the mapper never writes it from a DTO.
     */
    public static List<Masked> of(EntitySpec e) {
        List<Masked> out = new ArrayList<Masked>();
        List<String> names = maskClassNames();
        for (FieldSpec f : e.dtoFields()) {
            Masked found = null;
            for (String line : f.dtoNativeAnnotationLines()) {
                found = masked(line, names, e, f);
                if (found != null) break;
            }
            if (found == null) continue;
            FieldSpec stored = entityField(e, f.name());
            if (stored == null || !isText(stored) || !isText(f)) continue;
            if (WriteGuardRules.serverSet(f) || WriteGuardRules.serverSet(stored)) continue;
            out.add(found);
        }
        return out;
    }

    /**
     * The statements that keep the stored value, each on a line of its own after the line they follow - empty for
     * an entity without a masked field, so its update is what it was.
     */
    public static String keepStatements(Syntax syntax, EntitySpec e, String indent) {
        List<Masked> masked = of(e);
        if (masked.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        sb.append('\n')
                .append(indent)
                .append("// A masked field sent back as the response showed it keeps the stored value.");
        for (Masked m : masked) sb.append('\n').append(indent).append(keep(syntax, m));
        return sb.toString();
    }

    /** One field's statement. */
    static String keep(Syntax syntax, Masked m) {
        String stored = syntax.getter("entity", m.field());
        String sent = syntax.getter("dto", m.field());
        if (syntax == Syntax.KOTLIN) {
            // Every generated property is nullable: the stored value is taken once, and only when there is one.
            return String.format(
                    "%s?.let { if (%s.apply(it) == %s) %s }",
                    stored, m.function("dto.javaClass"), sent, syntax.setter("dto", m.field(), "it"));
        }
        return String.format(
                "if (%s != null && %s.apply(%s).equals(%s)) %s",
                stored,
                m.function("dto.getClass()"),
                stored,
                sent,
                syntax.statement(syntax.setter("dto", m.field(), stored)));
    }

    /** Whether an annotation line the DSL hands to the DTO is the runtime's mask - the response writes the field masked. */
    public static boolean namesMask(String line) {
        if (line == null) return false;
        Matcher a = ANNOTATION.matcher(line.trim());
        return a.matches() && maskClassNames().contains(a.group(1));
    }

    /** The runtime's class name, and the one the project's runtimePackages renames it to. */
    static List<String> maskClassNames() {
        List<String> names = new ArrayList<String>();
        names.add(MASK);
        RuntimePackages packages;
        try {
            packages = RuntimePackages.fromSystemProperties();
        } catch (IllegalArgumentException ex) {
            // The run itself refuses the mapping before it gets here.
            packages = null;
        }
        if (packages != null) {
            String renamed = packages.rewrite(MASK);
            if (!renamed.equals(MASK)) names.add(renamed);
        }
        return names;
    }

    /**
     * The mask an annotation line names, or null for any other annotation. A mask the generator cannot read - a
     * value that is not a MaskType constant, arguments it cannot split - is said: its field is written as sent.
     */
    static Masked masked(String line, List<String> maskNames, EntitySpec e, FieldSpec f) {
        Matcher a = ANNOTATION.matcher(line.trim());
        if (!a.matches()) return null;
        String name = a.group(1);
        if (!maskNames.contains(name)) return null;
        String pkg = name.substring(0, name.lastIndexOf('.'));
        Map<String, String> args = arguments(a.group(2) == null ? "" : a.group(2));
        String where = String.format("[%s] %s.%s: %s", e.getName(), e.getName(), f.name(), line.trim());
        if (args == null) {
            SourceCode.dslWarnOnce(where + " - its arguments are not read; an update writes the field as sent,"
                    + " masked text included");
            return null;
        }
        String value = args.get("value");
        String constant = null;
        if (value != null) {
            Matcher type = MASK_TYPE.matcher(value);
            if (!type.matches()) {
                SourceCode.dslWarnOnce(where + " names no MaskType constant - an update writes the"
                        + " field as sent, masked text included");
                return null;
            }
            constant = type.group(1);
        }
        if (args.size() == 1 && constant != null) {
            // @Mask(MaskType.X): today's comparison, unchanged.
            return new Masked(f.name(), pkg + ".MaskType." + constant, null, constant, false, null);
        }
        for (String option : args.keySet()) {
            if (!OPTIONS.contains(option)) {
                SourceCode.dslWarnOnce(
                        where + " - " + option + " is not an option of @Mask (" + String.join(", ", OPTIONS) + ")");
            }
        }
        boolean using = args.containsKey("using");
        if (using && !CLASS_LITERAL.matcher(args.get("using")).matches()) {
            SourceCode.dslWarnOnce(where + " - using names a class as X.class (Kotlin: X::class)");
        }
        String shape = using ? "USING" : constant == null ? "ALL" : constant;
        warnUnread(where, args, shape);
        for (String number : new String[] {"head", "tail", "keep"}) {
            String v = args.get(number);
            if (v != null && INTEGER.matcher(v).matches() && v.startsWith("-")) {
                SourceCode.dslWarnOnce(where + " - " + number + " = " + v + " is negative; the runtime reads it as 0");
            }
        }
        boolean list = false;
        String scope = args.get("scope");
        if (scope != null) {
            Matcher s = MASK_SCOPE.matcher(scope);
            if (s.matches() && ("LIST".equals(s.group(1)) || "ALWAYS".equals(s.group(1)))) {
                list = "LIST".equals(s.group(1));
            } else {
                SourceCode.dslWarnOnce(where + " - scope is MaskScope.ALWAYS or MaskScope.LIST");
            }
        }
        return new Masked(f.name(), null, pkg + ".Masks", shape, list, stringLiteral(args.get("separator")));
    }

    /** An option the shape does not read: said, since it changes nothing. */
    private static void warnUnread(String where, Map<String, String> args, String shape) {
        List<String> unread = new ArrayList<String>();
        for (String option : args.keySet()) {
            boolean read;
            switch (option) {
                case "head":
                case "tail":
                    read = "DIGITS".equals(shape);
                    break;
                case "separator":
                case "keep":
                    read = "PARTS".equals(shape);
                    break;
                case "value":
                    read = !"USING".equals(shape);
                    break;
                default:
                    read = true;
            }
            if (!read) unread.add(option);
        }
        if (unread.isEmpty()) return;
        String reader = "USING".equals(shape)
                ? "using names a class, which masks the value in place of the shape"
                : "MaskType." + shape + " does not read " + (unread.size() == 1 ? "it" : "them")
                        + " (head and tail are DIGITS', separator and keep PARTS')";
        SourceCode.dslWarnOnce(where + " - " + String.join(", ", unread) + " changes nothing: " + reader);
    }

    /**
     * The arguments of an annotation by their names - a lone value under "value" - or null where they cannot be
     * split: a bare value among named ones, a name that is not one.
     */
    static Map<String, String> arguments(String inside) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        List<String> pieces = split(inside);
        if (pieces == null) return null;
        if (pieces.size() == 1 && pieces.get(0).isEmpty()) return out;
        for (String piece : pieces) {
            int eq = topLevelEquals(piece);
            if (eq < 0) {
                if (pieces.size() != 1) return null;
                out.put("value", piece);
                continue;
            }
            String key = piece.substring(0, eq).trim();
            String value = piece.substring(eq + 1).trim();
            if (!NAME.matcher(key).matches() || value.isEmpty() || out.containsKey(key)) return null;
            out.put(key, value);
        }
        return out;
    }

    /** The text split at its commas outside brackets and literals, each piece trimmed; null when unbalanced. */
    private static List<String> split(String text) {
        List<String> out = new ArrayList<String>();
        int depth = 0;
        char quote = 0;
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == '\\') i++;
                else if (c == quote) quote = 0;
                continue;
            }
            if (c == '"' || c == '\'') quote = c;
            else if (c == '(' || c == '[' || c == '{') depth++;
            else if (c == ')' || c == ']' || c == '}') {
                if (--depth < 0) return null;
            } else if (c == ',' && depth == 0) {
                out.add(text.substring(start, i).trim());
                start = i + 1;
            }
        }
        if (quote != 0 || depth != 0) return null;
        out.add(text.substring(start).trim());
        return out;
    }

    /** The place of the '=' that names an argument: outside literals and brackets, not part of '=='; -1 for none. */
    private static int topLevelEquals(String piece) {
        int depth = 0;
        char quote = 0;
        for (int i = 0; i < piece.length(); i++) {
            char c = piece.charAt(i);
            if (quote != 0) {
                if (c == '\\') i++;
                else if (c == quote) quote = 0;
                continue;
            }
            if (c == '"' || c == '\'') quote = c;
            else if (c == '(' || c == '[' || c == '{') depth++;
            else if (c == ')' || c == ']' || c == '}') depth--;
            else if (c == '=' && depth == 0) {
                boolean twice = (i + 1 < piece.length() && piece.charAt(i + 1) == '=')
                        || (i > 0 && "=!<>".indexOf(piece.charAt(i - 1)) >= 0);
                if (!twice) return i;
            }
        }
        return -1;
    }

    /** The text of a plain string literal ("x", with \" and \\ read), or null for anything else. */
    private static String stringLiteral(String value) {
        if (value == null || value.length() < 2 || value.charAt(0) != '"' || value.charAt(value.length() - 1) != '"') {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < value.length() - 1; i++) {
            char c = value.charAt(i);
            if (c == '\\') {
                if (i + 1 >= value.length() - 1) return null;
                char next = value.charAt(++i);
                if (next != '"' && next != '\\') return null;
                sb.append(next);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static FieldSpec entityField(EntitySpec e, String name) {
        for (FieldSpec s : e.allFields()) {
            if (s.name().equals(name)) return s;
        }
        return null;
    }

    private static boolean isText(FieldSpec f) {
        String type = f.typeName();
        return type != null && "String".equals(RuleText.simpleName(type.trim()));
    }
}
