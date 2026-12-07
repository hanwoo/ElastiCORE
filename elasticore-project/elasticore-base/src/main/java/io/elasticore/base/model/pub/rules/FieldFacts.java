package io.elasticore.base.model.pub.rules;

import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.core.LabelTranslations;
import io.elasticore.base.model.pub.ossie.OssieSemanticModelExporter;
import io.elasticore.base.model.pub.rules.base.HtmlRules;
import io.elasticore.base.model.pub.rules.ddd.DddBehaviorRules;
import io.elasticore.base.model.pub.rules.ddd.DddStateRules;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What the model says about a field, for a screen: its label, its limits,
 * whether a request may write it, what an enumeration's value is called.
 *
 * One function per fact, so that everything that tells a screen about a
 * field - the TypeScript client's XxxFields, XxxMeta and XxxLabel, and an
 * answer over HTTP (issue 373) - says the same thing. The facts are stated
 * as the TypeScript client states them: a field no request writes is
 * read-only, and is asked for nothing else (not required, no lengths, no
 * bounds).
 */
public final class FieldFacts {

    private FieldFacts() {}

    // ---- label ------------------------------------------------------------------

    /** What a screen calls the field: the "--" text (or @label), trimmed, or else the field's name. */
    public static String label(FieldSpec f) {
        String label = f.label();
        return label == null || label.trim().isEmpty() ? f.name() : label.trim();
    }

    /** The label in other languages, @label(en="Unit cost"): language -> text; empty when none. */
    public static Map<String, String> labels(FieldSpec f) {
        return f.labelTranslations();
    }

    /** Markup the server cleans before saving (@html): a screen may render it as HTML. */
    public static boolean html(FieldSpec f) {
        return f.hasDsl(HtmlRules.HTML);
    }

    // ---- what a request may write -----------------------------------------------

    /** What a request may write: not shown-only, not derived, not the persistence layer's. */
    public static boolean writable(FieldSpec f) {
        if (f.hasDslAny("readonly", "noinput", "behavior", "statefield", "snapshot", "compute", "formula"))
            return false;
        if (f.dslValue("ref") != null || f.systemManaged()) return false;
        // The state and a stamp of a lifecycle a layered CoreService writes (issue 320).
        if (io.elasticore.base.model.pub.rules.base.ServiceStateRules.lifecycleField(f.entity(), f)) return false;
        // A stamp is the lifecycle's to write - where there is one to write it (a split root).
        return !(f.hasDsl(DddStateRules.STAMP) && DddBehaviorRules.splits(f.entity()));
    }

    /** What no request writes: the opposite of {@link #writable}. */
    public static boolean readOnly(FieldSpec f) {
        return !writable(f);
    }

    /** Whether a request must carry the field: a writable field the DSL marks required ("!"). */
    public static boolean required(FieldSpec f) {
        return writable(f) && f.required();
    }

    /** The most characters a writable text may hold, or null: string(30), @length(max=30). */
    public static Integer maxLength(FieldSpec f) {
        if (!writable(f) || !f.isStringType() || f.validationMaxLength() < 0) return null;
        return f.validationMaxLength();
    }

    /** The fewest characters a writable text must hold, or null: @length(min=2). */
    public static Integer minLength(FieldSpec f) {
        if (!writable(f) || !f.isStringType() || f.minLength() <= 0) return null;
        return f.minLength();
    }

    /** The least number a writable field may hold, as written (@min(0.01)), or null. */
    public static String min(FieldSpec f) {
        return writable(f) ? bound(f.dslValueAny("min", "minval", "minvalue")) : null;
    }

    /** The greatest number a writable field may hold, as written (@max(999)), or null. */
    public static String max(FieldSpec f) {
        return writable(f) ? bound(f.dslValueAny("max", "maxval", "maxvalue")) : null;
    }

    /**
     * The number of @min(1) or @min(0.01, 'message'): the text before the first comma; null when
     * none, or not a number - @min(,) too, which has no text there.
     */
    public static String bound(String declared) {
        if (declared == null) return null;
        int comma = declared.indexOf(',');
        String v = (comma < 0 ? declared : declared.substring(0, comma)).trim();
        return v.matches("-?\\d+(\\.\\d+)?") ? v : null;
    }

    // ---- what a field refers to ---------------------------------------------------

    /**
     * The relation a DTO field reads, as relation.field: its @ref (customerCustomerId @ref(customer.customerId)
     * holds the key, customerName @ref(customer.name) shows the row) - or, for a reference by id (the DDD
     * rule sets), its @idof as relation. with nothing after the dot (customerId @idof(customer)). Null when it
     * reads none.
     */
    public static String reference(FieldSpec f) {
        String ref = f.dslValue("ref");
        if (ref != null) return ref;
        String of = f.dslValue("idof");
        return of == null || of.trim().isEmpty() ? null : of.trim() + ".";
    }

    // ---- the type's label --------------------------------------------------------

    /** A label and the same label in other languages (language -> text). */
    public static final class Label {
        private final String text;
        private final Map<String, String> translations;

        Label(String text, Map<String, String> translations) {
            this.text = text;
            this.translations = translations;
        }

        /** The label in the model's own language, trimmed; never blank. */
        public String text() {
            return text;
        }

        /** The label in other languages, by language in name order; empty when none is written. */
        public Map<String, String> translations() {
            return translations;
        }
    }

    /**
     * What a screen calls the type a DTO stands for: its own meta label with
     * its translations, or else its entity's; null when neither gives one.
     * The entity is looked up only when the type has no label of its own.
     */
    public static Label entityLabel(EntitySpec e) {
        String own = e.metaValue("label");
        if (!blank(own)) return new Label(own.trim(), e.labelTranslations());
        return entityLabel(modelLabel(e));
    }

    /** The label an entity's meta annotation declares, or null when it is absent or blank. */
    static Label entityLabel(Annotation modelLabel) {
        String text = modelLabel == null ? null : modelLabel.getValue();
        return blank(text) ? null : new Label(text.trim(), LabelTranslations.of(modelLabel));
    }

    /**
     * The meta label of the entity a DTO stands for, or null: a DTO without a
     * label of its own is shown by its entity's.
     */
    private static Annotation modelLabel(EntitySpec e) {
        io.elasticore.base.model.DataModelComponent named;
        try {
            io.elasticore.base.ECoreModelContext ctx = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            named = ctx == null ? null : ctx.findModelComponent(e.getName());
        } catch (RuntimeException notInTheModel) {
            return null;
        }
        if (!(named instanceof io.elasticore.base.model.entity.Entity)) return null;
        io.elasticore.base.model.MetaInfo meta = ((io.elasticore.base.model.entity.Entity) named).getMetaInfo();
        Map<String, Annotation> map = meta == null ? null : meta.getMetaAnnotationMap();
        return map == null ? null : map.get("label");
    }

    private static boolean blank(String s) {
        return s == null || s.trim().isEmpty();
    }

    // ---- enumerations ------------------------------------------------------------

    /**
     * What the server sends for a constant: the @json field's value where the
     * DSL named one, and the constant's own name where it did not - which is
     * what Jackson writes for a plain enum.
     */
    public static String enumWireValue(EnumSpec e, EnumSpec.Constant c) {
        FieldSpec wire = e.field(e.jsonFieldName());
        if (wire != null) {
            int i = e.fields().indexOf(wire);
            if (i >= 0 && i < c.values().size()) return unquoted(c.values().get(i));
        }
        return c.name();
    }

    /**
     * What a screen shows for a constant: the field the DSL names @label - or
     * one called label, name, desc or description - trimmed, and the
     * constant's name in words where there is none (MASTER_CARD -> Master card).
     */
    public static String enumLabel(EnumSpec e, EnumSpec.Constant c) {
        FieldSpec label = labelField(e);
        int at = label == null ? -1 : e.fields().indexOf(label);
        String text = at >= 0 && at < c.values().size() ? unquoted(c.values().get(at)) : words(c.name());
        return text == null ? c.name() : text.trim();
    }

    /**
     * A constant's label in other languages, from the enumeration's label_en,
     * label_ja columns: language -> text; empty when it has none.
     */
    public static Map<String, String> enumLabels(EnumSpec e, EnumSpec.Constant c) {
        Map<String, String> texts = e.labelTranslations().get(c.name());
        return texts == null ? Collections.<String, String>emptyMap() : texts;
    }

    /**
     * The columns of an enumeration a screen has no other name for (issue 397):
     * every declared column but the code the wire carries (@json), the code
     * the database stores (@db), the label column and its label_&lt;language&gt;
     * translations - in the order they are declared. Empty when there is none.
     *
     * The @db code is left out where it differs from @json: it is how the
     * database stores the value, which the browser never sends or receives.
     */
    public static List<FieldSpec> enumColumns(EnumSpec e) {
        List<io.elasticore.base.model.entity.Field> raw = new ArrayList<io.elasticore.base.model.entity.Field>();
        for (FieldSpec f : e.fields()) raw.add(f.raw());
        FieldSpec wire = e.field(e.jsonFieldName());
        io.elasticore.base.model.entity.Field label =
                EnumLabelColumns.labelColumn(raw, wire == null ? null : wire.name());
        java.util.Collection<Integer> translations = EnumLabelColumns.columns(
                        raw, label, e.jsonFieldName(), e.dbFieldName())
                .values();
        int wireAt = wire == null ? -1 : e.fields().indexOf(wire);
        int labelAt = label == null ? -1 : raw.indexOf(label);
        List<FieldSpec> out = new ArrayList<FieldSpec>();
        for (int i = 0; i < e.fields().size(); i++) {
            FieldSpec f = e.fields().get(i);
            boolean code = i == wireAt || f.name().equals(e.dbFieldName());
            if (code || i == labelAt || translations.contains(i)) continue;
            out.add(f);
        }
        return out;
    }

    /**
     * What kind of value an enumeration's column holds, as a screen reads it:
     * "boolean", "number" (the integer types, the floating ones, decimal) or
     * "string" (text, dates and every other type).
     */
    public static String enumColumnKind(FieldSpec f) {
        if (f.isStringType()) return "string";
        String t = Syntax.TYPESCRIPT.typeName(f.typeName());
        return "boolean".equals(t) || "number".equals(t) ? t : "string";
    }

    /**
     * A constant's value in one column, as the Java enum's constructor receives
     * it: a Boolean, a BigDecimal, a String, or null. A text column's value is
     * read as the Java literal it becomes - a bare value is put between quotes
     * as it stands, so its backslashes are escapes too, and null is the text
     * "null". A value of another column that is null, or not of the column's
     * kind (TRUE, Integer.MAX_VALUE for a number; for a date or another
     * enumeration anything but a quoted text, as LocalDate.MIN or
     * PetStatus.SOLD), is null; the latter is said once (DSL_WARN).
     */
    public static Object enumColumnValue(EnumSpec e, EnumSpec.Constant c, FieldSpec f) {
        int at = e.fields().indexOf(f);
        String v = at >= 0 && at < c.values().size() ? c.values().get(at) : null;
        if (v == null) return null;
        String kind = enumColumnKind(f);
        if (f.isStringType()) return javaText(v);
        if ("null".equals(v)) return null;
        Object value;
        if ("boolean".equals(kind)) {
            value = "true".equals(v) ? Boolean.TRUE : "false".equals(v) ? Boolean.FALSE : null;
        } else if ("number".equals(kind)) {
            value = javaNumber(v);
        } else {
            // A date or another enumeration is Java code here (PetStatus.SOLD); only a quoted text is read.
            value = v.length() > 1 && v.charAt(0) == '"' && v.charAt(v.length() - 1) == '"' ? javaText(v) : null;
        }
        if (value == null) {
            SourceCode.dslWarnOnce(String.format(
                    "enum %s: column '%s' of %s is %s, which is not a %s - a screen reads null"
                            + " (the TypeScript client's %sColumns)",
                    e.getName(), f.name(), c.name(), v, "string".equals(kind) ? "quoted text" : kind, e.getName()));
        }
        return value;
    }

    /** What a Java string literal holds: its quotes taken off, its escapes read. */
    static String javaText(String literal) {
        String s = literal;
        if (s.length() > 1 && s.charAt(0) == '"' && s.charAt(s.length() - 1) == '"') s = s.substring(1, s.length() - 1);
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            char ch = s.charAt(i);
            if (ch != '\\' || i + 1 >= s.length()) {
                out.append(ch);
                i++;
                continue;
            }
            char next = s.charAt(i + 1);
            int u = i + 1;
            while (u < s.length() && s.charAt(u) == 'u') u++;
            if (u > i + 1 && u + 4 <= s.length() && isHex(s.substring(u, u + 4))) {
                out.append((char) Integer.parseInt(s.substring(u, u + 4), 16));
                i = u + 4;
                continue;
            }
            int octal = i + 1;
            int limit = next <= '3' ? 3 : 2;
            while (octal < s.length() && octal - i - 1 < limit && s.charAt(octal) >= '0' && s.charAt(octal) <= '7') {
                octal++;
            }
            if (octal > i + 1) {
                out.append((char) Integer.parseInt(s.substring(i + 1, octal), 8));
                i = octal;
                continue;
            }
            String escapes = "btnfrs\"'\\";
            String values = "\b\t\n\f\r \"'\\";
            int k = escapes.indexOf(next);
            out.append(k < 0 ? "\\" + next : String.valueOf(values.charAt(k)));
            i += 2;
        }
        return out.toString();
    }

    private static boolean isHex(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.digit(s.charAt(i), 16) < 0) return false;
        }
        return true;
    }

    /** A Java number literal's value (10L, 1_000, 0x10, 010, 0b11, 1.5e2, 2.5f), or null when it is none. */
    static java.math.BigDecimal javaNumber(String literal) {
        String s = literal.replace("_", "");
        String sign = "";
        if (s.startsWith("-") || s.startsWith("+")) {
            sign = s.startsWith("-") ? "-" : "";
            s = s.substring(1);
        }
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.matches("0x[0-9a-f]+l?"))
            return whole(sign, lower.substring(2).replace("l", ""), 16);
        if (lower.matches("0b[01]+l?")) return whole(sign, lower.substring(2).replace("l", ""), 2);
        if (lower.matches("0[0-7]+l?")) return whole(sign, lower.substring(1).replace("l", ""), 8);
        if (lower.matches("[0-9]+l?")) return whole(sign, lower.replace("l", ""), 10);
        // The exponent stays within what a double holds, so the plain form stays short.
        if (lower.matches("([0-9]+\\.?[0-9]*|\\.[0-9]+)(e[+-]?[0-9]{1,3})?[fd]?")) {
            String digits = lower.endsWith("f") || lower.endsWith("d") ? lower.substring(0, lower.length() - 1) : lower;
            return new java.math.BigDecimal(sign + digits);
        }
        return null;
    }

    private static java.math.BigDecimal whole(String sign, String digits, int radix) {
        return new java.math.BigDecimal(new java.math.BigInteger(sign + digits, radix));
    }

    private static FieldSpec labelField(EnumSpec e) {
        FieldSpec wire = e.field(e.jsonFieldName());
        List<io.elasticore.base.model.entity.Field> fields = new ArrayList<io.elasticore.base.model.entity.Field>();
        for (FieldSpec f : e.fields()) fields.add(f.raw());
        io.elasticore.base.model.entity.Field label =
                EnumLabelColumns.labelColumn(fields, wire == null ? null : wire.name());
        int at = fields.indexOf(label);
        return at < 0 ? null : e.fields().get(at);
    }

    private static String unquoted(String v) {
        if (v != null && v.length() > 1 && v.charAt(0) == '"' && v.endsWith("\"")) {
            return v.substring(1, v.length() - 1);
        }
        return v;
    }

    /** MASTER_CARD -> Master card. */
    private static String words(String constant) {
        String lower = constant.replace('_', ' ').toLowerCase(Locale.ROOT);
        return lower.isEmpty() ? lower : Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    // ---- kind --------------------------------------------------------------------

    /**
     * What kind of value the field holds, in the words the Ossie export uses
     * for a value (String, Integer, Decimal, Float, Boolean, Date, Time,
     * DateTime, DateTimeTz, Opaque), and where the model knows more than that:
     * List (any collection), Ref (another entity), Enum (an enumeration of
     * the model), Object (a DTO or value object carried inline), Money (the
     * runtime's amount) and Html (markup the server cleans).
     *
     * The kind GET /schema/info answers with (config: schemaInfo: model,
     * issue 373). A field that holds a reference's key - customerId, the
     * {@code @idof(customer)} of a reference by id - is a value here;
     * SchemaCatalog says it as a Ref, since only the model around the field
     * tells a key from a shown value.
     */
    public static String kind(FieldSpec f) {
        if (f.isList()) return "List";
        if (!f.isBaseType()) {
            // A value object is declared as an entity (@embeddable) but carried inline: no row to point at.
            if (isValueObject(f)) return "Object";
            if (f.isEntityRef()) return "Ref";
            if (isEnum(f)) return "Enum";
            return "Object";
        }
        if (f.isMoney()) return "Money";
        if (html(f)) return "Html";
        return OssieSemanticModelExporter.ossieType(f.raw());
    }

    /** Whether the field's type is a value object (@embeddable) of its domain, or of another the model knows. */
    private static boolean isValueObject(FieldSpec f) {
        String type = f.coreItemType();
        if (f.entity() != null && f.entity().isEmbeddableType(type)) return true;
        try {
            io.elasticore.base.ECoreModelContext ctx = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            io.elasticore.base.model.entity.Entity named =
                    ctx == null ? null : ctx.findModelComponent(type, io.elasticore.base.model.entity.Entity.class);
            return named != null && named.getMetaInfo().hasMetaAnnotation("embeddable");
        } catch (RuntimeException notInTheModel) {
            return false;
        }
    }

    /** Whether the field's type is an enumeration of its domain, or of another the model knows. */
    private static boolean isEnum(FieldSpec f) {
        String type = f.typeName();
        if (f.entity() != null && f.entity().isKnownEnum(type)) return true;
        try {
            io.elasticore.base.ECoreModelContext ctx = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            return ctx != null && ctx.findModelComponent(type, io.elasticore.base.model.enums.EnumModel.class) != null;
        } catch (RuntimeException notInTheModel) {
            return false;
        }
    }
}
