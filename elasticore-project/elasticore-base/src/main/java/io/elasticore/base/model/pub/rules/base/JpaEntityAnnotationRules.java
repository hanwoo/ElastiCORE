package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.util.StringUtils;

import java.util.List;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * The class-level persistence annotations of an entity: what makes it a
 * table, how it inherits, whether it is audited, which listener it carries.
 *
 * These say nothing about the language the class is written in - an
 * annotation reads the same in Java and Kotlin - so they are a set of their
 * own, composed by whichever file rule renders the shell around them. The
 * Java-only parts, Lombok accessors and the Java class declaration, stay
 * with that file rule.
 */
public class JpaEntityAnnotationRules implements CodeRules {

    /**
     * What belongs to the class JPA maps to a table and not to a mapped
     * superclass - moved to the concrete class when an entity is split
     * (ddd-behavior). @Audited is not here: envers wants it on both.
     */
    public static final java.util.List<String> TABLE_LEVEL =
            java.util.Collections.unmodifiableList(java.util.Arrays.asList(
                    "jakarta.persistence.Entity", "jakarta.persistence.Table",
                    "jakarta.persistence.Inheritance", "jakarta.persistence.DiscriminatorColumn",
                    "jakarta.persistence.DiscriminatorValue", "jakarta.persistence.IdClass",
                    "org.hibernate.annotations.Immutable", "org.hibernate.annotations.DynamicUpdate",
                    "org.hibernate.annotations.DynamicInsert", "org.hibernate.annotations.SQLDelete"));

    /** The class annotations of an entity, into the current artifact - for a rule writing that class elsewhere. */
    public static void persistenceAnnotations(EntitySpec e) {
        new JpaEntityAnnotationRules().classAnnotations(e);
    }

    /** Persistence class annotations by entity kind (entity/abstract/embeddable). */
    @Rule(value = "v3-class-annotations", order = 5)
    void classAnnotations(EntitySpec e) {
        SourceCode c = ctx(e);

        if (e.hasMeta("embeddable")) {
            c.ensureClassAnnotation(AnnoCode.of("jakarta.persistence.Embeddable"));
            SoftDelete.check(e);
            return;
        }
        if (e.isMappedSuperclass()) {
            c.ensureClassAnnotation(AnnoCode.of("jakarta.persistence.MappedSuperclass"));
            return;
        }

        // A @discriminator field turns the entity into a single-table hierarchy.
        for (FieldSpec f : e.fields()) {
            if (!f.hasDsl("discriminator")) continue;
            c.ensureClassAnnotation(AnnoCode.raw("jakarta.persistence.Inheritance",
                    "@Inheritance(strategy = InheritanceType.SINGLE_TABLE)"));
            c.ensureClassAnnotation(AnnoCode.of("jakarta.persistence.DiscriminatorColumn")
                    .val("name", f.dbColumnName())
                    .valRaw("discriminatorType", "DiscriminatorType.%s",
                            f.typeName().toUpperCase(java.util.Locale.ROOT)));
            String value = f.dslValue("discriminator");
            if (value != null) {
                c.ensureClassAnnotation(AnnoCode.of("jakarta.persistence.DiscriminatorValue")
                        .value(value));
            }
            break;
        }

        if (e.hasMeta("audited")) {
            c.ensureClassAnnotation(AnnoCode.of("org.hibernate.envers.Audited"));
        }

        c.ensureClassAnnotation(AnnoCode.of("jakarta.persistence.Entity"));

        // @rollup: the subclass's columns are in its parent's table (single
        // table, JPA's default), told apart by the discriminator value - as
        // the 2.x output does it. It has no table of its own. The value is
        // 2.x's too: the discriminator, else the target, else the entity's
        // name - never @rollup(X)'s own value, which is no discriminator.
        if (e.hasMeta("rollup")) {
            String value = e.metaValue("rollup.discriminator");
            if (value == null) value = e.metaValue("rolluptarget");
            if (value == null || value.trim().isEmpty()) value = e.getName();
            c.ensureClassAnnotation(AnnoCode.of("jakarta.persistence.DiscriminatorValue").value(value.trim()));
        } else {
            classTable(c, e);
        }

        if (e.hasMeta("immutable")) {
            c.ensureClassAnnotation(AnnoCode.of("org.hibernate.annotations.Immutable"));
        } else if (!"false".equals(e.metaValue("dynamicupdate"))) {
            c.ensureClassAnnotation(AnnoCode.of("org.hibernate.annotations.DynamicUpdate"));
        }
        if (e.hasMeta("dynamicinsert")) {
            c.ensureClassAnnotation(AnnoCode.of("org.hibernate.annotations.DynamicInsert"));
        }
        if (e.pkCount() > 1) {
            c.ensureClassAnnotation(AnnoCode.raw("jakarta.persistence.IdClass",
                    "@IdClass(%s)", c.syntax().classLiteral(e.getName() + "Identity")));
        }
        softDelete(c, e);
    }

    /**
     * With {@code @deleted}, JPA's remove writes the time instead of deleting the row -
     * every listener that guards a delete still runs. The reads that leave
     * the row out are the repository's and the mapper's (not Hibernate's
     * {@code @SQLRestriction}, which would also hide it from every row that names
     * it). Not for MyBatis, whose mapper says it in its own statements.
     */
    private static void softDelete(SourceCode c, EntitySpec e) {
        SoftDelete.check(e);
        if (!SoftDelete.applies(e) || io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e)) return;
        String sql = SoftDelete.jpaDelete(e);
        if (sql != null) c.ensureClassAnnotation(AnnoCode.of(SQL_DELETE).val("sql", sql));
    }

    /** Hibernate's annotation for @deleted, on the class that has the table. */
    public static final String SQL_DELETE = "org.hibernate.annotations.SQLDelete";

    /**
     * The packages 2.x's entity template imports on demand. A line the DSL
     * hands to the class as written - "@jpa:Where(clause = ...)",
     * "@jpa:Inheritance(strategy = InheritanceType.JOINED)" - is opaque text
     * written against them, with no telling which of their names it uses.
     */
    public static final java.util.List<String> NATIVE_LINE_PACKAGES = java.util.Collections.unmodifiableList(
            java.util.Arrays.asList("jakarta.persistence", "org.hibernate.annotations"));

    /**
     * Annotations the DSL hands to the class as written - "@jpa:..." and the
     * env.yml "@entity:..." mappings - after the rule-made ones, as the
     * compatibility shell writes them too (JpaEntityClassRules). Left out,
     * a soft-delete filter went away without a word.
     */
    @Rule(value = "v3-class-native-annotations", order = 7)
    void nativeAnnotations(EntitySpec e) {
        for (String line : e.nativeEntityAnnotationLines()) {
            ctx(e).ensureClassAnnotation(AnnoCode.raw(String.format("native:%s", line), "%s", line));
        }
    }

    /**
     * The import lines a class carrying native annotation lines needs: the
     * packages they are written against, on demand. Empty for any other
     * class, whose import block stays the types it uses.
     */
    public static String nativeLineImports(EntitySpec e, Syntax syntax) {
        if (e.nativeEntityAnnotationLines().isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String pkg : NATIVE_LINE_PACKAGES) {
            sb.append(syntax.importLine(pkg + ".*")).append('\n');
        }
        return sb.toString();
    }

    private void classTable(SourceCode c, EntitySpec e) {
        AnnoCode table = AnnoCode.of("jakarta.persistence.Table").val("name", tableName(e));
        if (e.schema() != null && !e.schema().isEmpty()) {
            table.val("schema", e.schema());
        }
        if (!e.indexes().isEmpty()) {
            // A named array parameter: braced in Java, bracketed in Kotlin.
            boolean kt = ctx(e).syntax() == Syntax.KOTLIN;
            table.valRaw("indexes", kt ? "[%s]" : "{%s}", renderIndexes(e));
            c.addImport("jakarta.persistence.Index");
        }
        c.ensureClassAnnotation(table);
    }

    /** Index list for the clean mode: simple names, one entry per line. */
    private String renderIndexes(EntitySpec e) {
        StringBuilder sb = new StringBuilder();
        List<EntitySpec.IndexSpec> list = e.indexes();
        for (int i = 0; i < list.size(); i++) {
            EntitySpec.IndexSpec idx = list.get(i);
            StringBuilder attrs = new StringBuilder();
            if (idx.name() != null && !idx.name().isEmpty()) {
                attrs.append(String.format("name = %s", RuleText.quote(idx.name())));
            }
            if (idx.columnList() != null && !idx.columnList().isEmpty()) {
                if (attrs.length() > 0) attrs.append(", ");
                attrs.append(String.format("columnList = %s", RuleText.quote(idx.columnList())));
            }
            if (idx.unique() != null && !idx.unique().isEmpty()) {
                if (attrs.length() > 0) attrs.append(", ");
                attrs.append(String.format("unique = %s", idx.unique()));
            }
            if (i > 0) sb.append(", ");
            // Nested inside another annotation's argument, Kotlin names the
            // annotation as a constructor call and drops the @.
            String at = ctx(e).syntax() == Syntax.KOTLIN ? "" : "@";
            sb.append(String.format("%sIndex(%s)", at, attrs));
        }
        return sb.toString();
    }

    /** Lombok accessors - suppress("v3-lombok") drops annotations AND imports. */

    /** Spring auditing listener for persistent classes. */
    @Rule(value = "v3-auditing-listener", order = 7)
    void auditingListener(EntitySpec e) {
        if (e.hasMeta("embeddable")) return;
        ctx(e).addEntityListener("AuditingEntityListener")
              .addImport("org.springframework.data.jpa.domain.support.AuditingEntityListener");
    }

    /** The table an entity maps to: the prefix, then what @table names or its snake-cased name. */
    private String tableName(EntitySpec e) {
        return e.tableName();
    }

    // ---- the inverse side of a one-to-one (@OneToOne(mappedBy="...")) ----

    /**
     * The side of a one-to-one that the other side holds: mapped by it, with
     * no column of its own - as MyBatis, MongoDB and schema.yml read the
     * line. After the relation (20), its join column (25) and @join (50),
     * which the shared field rules write for every to-one, the 2.x way. A
     * mappedBy that names no to-one of the other entity back to this one is
     * said, and the field stays as it was.
     */
    @Rule(value = "v3-onetoone-mapped-by", order = 51)
    void oneToOneMappedBy(EntitySpec e, FieldSpec f) {
        String written = writtenMappedBy(f);
        if (written == null) return;
        String problem = backReferenceProblem(e.getName(), f.coreItemType(), written);
        if (problem != null) {
            warnMappedBy(e, f, written, problem);
            return;
        }
        if (f.required() && WARNED_MAPPED_BY.add(e.domainClassName() + "." + e.getName() + "." + f.name() + "!")) {
            io.elasticore.base.util.ConsoleLog.storeLog(
                    "DSL_WARN",
                    String.format(
                            "[%s] %s.%s: a required (!) @OneToOne(mappedBy=\"%s\") is not enforced - this side has no"
                                    + " column, the key is %s.%s's. Drop the !, or make %s.%s required.",
                            e.domainClassName(),
                            e.getName(),
                            f.name(),
                            written,
                            f.coreItemType(),
                            written,
                            f.coreItemType(),
                            written));
        }
        ctx(e).field(f)
                .merge(AnnoCode.of("jakarta.persistence.OneToOne").val("mappedBy", written))
                .removeAnnotation("jakarta.persistence.JoinColumn");
    }

    /**
     * The mappedBy of a to-one this entity does not hold, when it names a
     * to-one of the other entity that points back here and holds the key;
     * null for any other field, and for a mappedBy that names none (the
     * entity rule says that one, once).
     */
    public static String inverseOneToOne(EntitySpec e, FieldSpec f) {
        String written = writtenMappedBy(f);
        if (written == null) return null;
        return backReferenceProblem(e.getName(), f.coreItemType(), written) == null ? written : null;
    }

    /** The mappedBy written on a to-one @OneToOne, trimmed; null when there is none. */
    private static String writtenMappedBy(FieldSpec f) {
        if (!f.isEntityRef() || f.isList() || !f.hasDsl("onetoone") || f.hasDsl("embedded")) return null;
        String mappedBy = f.dslProperty("onetoone", "mappedBy");
        if (mappedBy == null || mappedBy.trim().isEmpty()) return null;
        return mappedBy.trim();
    }

    private static void warnMappedBy(EntitySpec e, FieldSpec f, String mappedBy, String problem) {
        if (WARNED_MAPPED_BY.add(e.domainClassName() + "." + e.getName() + "." + f.name() + "=" + mappedBy)) {
            io.elasticore.base.util.ConsoleLog.storeLog(
                    "DSL_WARN",
                    String.format(
                            "[%s] %s.%s: @OneToOne(mappedBy=\"%s\") %s; the field keeps a column of its own. Name the"
                                    + " %s field that holds the key (%s: %s @OneToOne).",
                            e.domainClassName(),
                            e.getName(),
                            f.name(),
                            mappedBy,
                            problem,
                            f.coreItemType(),
                            mappedBy,
                            e.getName()));
        }
    }

    private static final java.util.Set<String> WARNED_MAPPED_BY =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /** Why mappedBy names no to-one of the target back to the entity, or null when it does. */
    private static String backReferenceProblem(String entityName, String targetName, String mappedBy) {
        io.elasticore.base.model.entity.Entity target;
        try {
            io.elasticore.base.ECoreModelContext mc = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            target = mc == null || targetName == null
                    ? null
                    : mc.findModelComponent(targetName, io.elasticore.base.model.entity.Entity.class);
        } catch (RuntimeException ex) {
            target = null;
        }
        if (target == null) return "points at " + targetName + ", which is not an entity of the model";
        Object found = target.getAllFieldListMap().get(mappedBy);
        io.elasticore.base.model.entity.Field back = found instanceof io.elasticore.base.model.entity.Field
                ? (io.elasticore.base.model.entity.Field) found
                : null;
        if (back == null) return "names no field of " + targetName;
        io.elasticore.base.model.core.Annotation o2o = back.getAnnotation("onetoone");
        if (back.getTypeInfo() == null
                || back.getTypeInfo().isList()
                || !entityName.equals(back.getTypeInfo().getBaseTypeName())) {
            return "names " + targetName + "." + mappedBy + ", which is no to-one relation to " + entityName;
        }
        if ((o2o != null && o2o.getProperties() != null && o2o.getProperties().getProperty("mappedBy") != null)
                || back.hasAnnotation("joinby")
                || back.hasAnnotation("joinfield")
                || back.hasAnnotation("embedded")) {
            return "names " + targetName + "." + mappedBy + ", which holds no key column either";
        }
        return null;
    }
}
