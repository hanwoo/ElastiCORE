package io.elasticore.base.model.pub.rules;

import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.enums.EnumConstant;
import io.elasticore.base.model.loader.module.AbstractModelLoader;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An enumeration's other columns in the TypeScript client (issue 397):
 * {@code XxxColumns} holds, by value, every column that is not the code the
 * wire or the database carries, the label column or its translations - with
 * the values the Java enum's constructor receives. An enumeration without
 * such a column gets nothing new.
 */
public class EnumColumnsTypeScriptTest {

    private static class TestLoader extends AbstractModelLoader {
        Field parse(String name, String fieldLine) {
            return super.parseFieldLine(name, fieldLine, null);
        }
    }

    private final TestLoader loader = new TestLoader();

    /** A value as the loader hands it to the rules: a cell of the enum line, read by ConstructParam. */
    private static String cell(String written) {
        return String.valueOf(EnumConstant.ConstructParam.create(written));
    }

    private static String[] cells(String... written) {
        String[] out = new String[written.length];
        for (int i = 0; i < written.length; i++) out[i] = cell(written[i]);
        return out;
    }

    private EnumSpec spec(String name, String... nameAndLine) {
        EnumSpec e = new EnumSpec(name);
        for (int i = 0; i < nameAndLine.length; i += 2) e.addField(loader.parse(nameAndLine[i], nameAndLine[i + 1]));
        return e;
    }

    private static String typescript(EnumSpec e) {
        return RuleCatalog.standard()
                .engineFor("ts-model")
                .templateSet(SourceCode.TemplateSet.TYPESCRIPT)
                .run(e, "enum")
                .render()
                .replace("\r\n", "\n");
    }

    @Test
    public void theIssuesExample() {
        EnumSpec e = spec(
                        "NotificationKind",
                        "code",
                        "string(3) @code",
                        "label",
                        "string(30)",
                        "label_en",
                        "string(40)",
                        "mutable",
                        "boolean")
                .constant("COMMENT", cells("CMT", "내 글에 댓글", "Comments on my posts", "true"))
                .constant("VERIFIED", cells("VOK", "인증 승인", "Verification approved", "false"))
                .jsonField("code")
                .dbField("code");
        String ts = typescript(e);
        assertTrue(
                ts.contains("\n\n/** The enumeration's other columns, by value. */\n"
                        + "export const NotificationKindColumns: Record<NotificationKind, { mutable: boolean }> = {\n"
                        + "    [NotificationKind.COMMENT]: { mutable: true },\n"
                        + "    [NotificationKind.VERIFIED]: { mutable: false },\n"
                        + "};"),
                ts);
        assertTrue(ts.contains("    [NotificationKind.COMMENT]: \"내 글에 댓글\",\n"), "XxxLabel is as it was:\n" + ts);
        assertTrue(ts.trim().endsWith("};"), ts);
    }

    @Test
    public void eachColumnHasTheTypeItsDslTypeGives() {
        EnumSpec e = spec(
                        "Plan",
                        "code",
                        "string(1) @code",
                        "name",
                        "string(20)",
                        "seats",
                        "int",
                        "quota",
                        "long",
                        "ratio",
                        "double",
                        "price",
                        "decimal(10.2)",
                        "trial",
                        "boolean",
                        "note",
                        "string(40)",
                        "since",
                        "date")
                .constant("BASIC", cells("B", "Basic", "1", "10L", "0.5", "9.90", "true", "for one", "'2020-01-01'"))
                .constant("TEAM", cells("T", "Team", "0x10", "1_000", "null", "-1.5e2", "false", "null", "null"))
                .jsonField("code")
                .dbField("code");
        String ts = typescript(e);
        assertTrue(
                ts.contains(
                        "export const PlanColumns: Record<Plan, { seats: number; quota: number; ratio: number | null;"
                                + " price: number; trial: boolean; note: string; since: string | null }> = {\n"
                                + "    [Plan.BASIC]: { seats: 1, quota: 10, ratio: 0.5, price: 9.90, trial: true,"
                                + " note: \"for one\", since: \"2020-01-01\" },\n"
                                + "    [Plan.TEAM]: { seats: 16, quota: 1000, ratio: null, price: -150, trial: false,"
                                + " note: \"null\", since: null },\n"
                                + "};"),
                "a text column takes null as the Java enum does - as the text \"null\":\n" + ts);
    }

    @Test
    public void anEnumerationWithOnlyCodeAndLabelsGetsNothingNew() {
        EnumSpec e = spec(
                        "Status",
                        "code",
                        "string(1) @code",
                        "label",
                        "string(20)",
                        "label_en",
                        "string(20)",
                        "label_zh_TW",
                        "string(20)")
                .constant("ACTIVE", cells("A", "사용", "Active", "使用"))
                .jsonField("code")
                .dbField("code");
        String ts = typescript(e);
        assertFalse(ts.contains("Columns"), ts);
        assertFalse(ts.contains("other columns"), ts);
        assertTrue(ts.trim().endsWith("[Status.ACTIVE]: \"사용\",\n};"), ts);
    }

    @Test
    public void theDbCodeAndTheLabelMarkedLabelAreNotColumns() {
        EnumSpec e = spec(
                        "Grade",
                        "code",
                        "string(1)",
                        "dbCode",
                        "int",
                        "title",
                        "string(20) @label",
                        "title_ja",
                        "string(20)",
                        "labels",
                        "string(20)",
                        "of",
                        "int")
                .constant("GOLD", cells("G", "1", "Gold", "ゴールド", "x", "3"))
                .jsonField("code")
                .dbField("dbCode");
        String ts = typescript(e);
        assertTrue(
                ts.contains("export const GradeColumns: Record<Grade, { labels: string; of: number }> = {\n"
                        + "    [Grade.GOLD]: { labels: \"x\", of: 3 },\n"
                        + "};"),
                "a column named labels or of is a key of the record, not a name of its own:\n" + ts);
    }

    @Test
    public void textIsWhatJavaReceivesEscapedForTypeScript() {
        EnumSpec e = spec("Sign", "code", "string(1) @code", "label", "string(20)", "text", "string(60)")
                .constant("QUOTED", "\"Q\"", "\"Quoted\"", "\"say \\\"hi\\\" \\\\ there\"")
                .constant("SINGLE", cells("S", "Single", "'it''s, so'"))
                .constant("BARE", cells("B", "Bare", "C:\\temp \u00e9"))
                .constant("UNICODE", cells("U", "Unicode", "\"caf\\u00e9\\tbar\""))
                .jsonField("code")
                .dbField("code");
        String ts = typescript(e);
        assertTrue(ts.contains("    [Sign.QUOTED]: { text: \"say \\\"hi\\\" \\\\ there\" },\n"), ts);
        assertTrue(ts.contains("    [Sign.SINGLE]: { text: \"it''s, so\" },\n"), ts);
        // Java writes a bare value between quotes as it stands, so its backslashes are escapes there too.
        assertTrue(ts.contains("    [Sign.BARE]: { text: \"C:\\temp \u00e9\" },\n"), ts);
        assertTrue(ts.contains("    [Sign.UNICODE]: { text: \"caf\u00e9\\tbar\" },\n"), ts);
    }

    @Test
    public void aValueThatIsNotOfItsTypeIsNullAndSaidOnce() {
        EnumSpec e = spec(
                        "Limit",
                        "code",
                        "string(1) @code",
                        "label",
                        "string(20)",
                        "max",
                        "int",
                        "on",
                        "boolean",
                        "since",
                        "date")
                .constant("HIGH", cells("H", "High", "Integer.MAX_VALUE", "TRUE", "LocalDate.MIN"))
                // A line that leaves the columns out: the loader puts the constant's name there.
                .constant("LOW", cells("L", "Low", "LOW", "LOW", "LOW"))
                .jsonField("code")
                .dbField("code");
        String ts = typescript(e);
        typescript(e);
        assertTrue(
                ts.contains("export const LimitColumns: Record<Limit, { max: number | null; on: boolean | null;"
                        + " since: string | null }> = {\n"
                        + "    [Limit.HIGH]: { max: null, on: null, since: null },\n"
                        + "    [Limit.LOW]: { max: null, on: null, since: null },\n"),
                "a value the line leaves out is the constant's name, which is no number:\n" + ts);
        java.util.List<String> warned = io.elasticore.base.util.ConsoleLog.storedLogs("DSL_WARN");
        String said = "enum Limit: column 'max' of HIGH is MAX_VALUE, which is not a number - a screen reads null"
                + " (the TypeScript client's LimitColumns)";
        assertEquals(1, java.util.Collections.frequency(warned, said), String.valueOf(warned));
        assertTrue(
                warned.contains("enum Limit: column 'since' of HIGH is LocalDate.MIN, which is not a quoted text"
                        + " - a screen reads null (the TypeScript client's LimitColumns)"),
                String.valueOf(warned));
        assertTrue(
                warned.contains("enum Limit: column 'on' of LOW is LOW, which is not a boolean - a screen reads null"
                        + " (the TypeScript client's LimitColumns)"),
                String.valueOf(warned));
    }

    @Test
    public void aJavaTextIsReadAsJavaReadsIt() {
        String[][] cases = {
            {"\"plain\"", "plain"},
            {"bare", "bare"},
            {"\"a\\b\\t\\n\\f\\r\\s\\\"\\'\\\\z\"", "a\b\t\n\f\r \"'\\z"},
            {"\"\\101\\7\\0end\"", "A\u0007\u0000end"},
            {"\"\\uuu0041\"", "A"},
            {"\"\\q\"", "\\q"},
            {"\"ends\\\"", "ends\\"},
            {"\"", "\""},
        };
        for (String[] c : cases) assertEquals(c[1], FieldFacts.javaText(c[0]), c[0]);
    }

    @Test
    public void aJavaNumberIsReadAsJavaReadsIt() {
        String[][] cases = {
            {"7", "7"}, {"+5", "5"}, {"-0x10", "-16"}, {"0X1fL", "31"}, {"010", "8"}, {"0b11", "3"},
            {"1_000L", "1000"}, {"1.", "1"}, {".5", "0.5"}, {"2.5f", "2.5"}, {"3d", "3"}, {"1.5e2", "150"},
            {"-2E-1", "-0.2"}, {"08", "8"},
        };
        for (String[] c : cases) {
            assertEquals(new java.math.BigDecimal(c[1]).compareTo(FieldFacts.javaNumber(c[0])), 0, c[0]);
        }
        for (String no : new String[] {"", "-", "x", "1e9999", "0x", "1.2.3", "Integer.MAX_VALUE"}) {
            assertNull(FieldFacts.javaNumber(no), no);
        }
    }

    @Test
    public void controlCharactersAreEscapedForTypeScript() {
        EnumSpec e = spec("Mark", "code", "string(1) @code", "label", "string(20)", "text", "string(20)")
                .constant("ONE", "\"O\"", "\"One\"", "\"a\\u0001b\\u2028c\\rd\\ne\"")
                .jsonField("code")
                .dbField("code");
        assertTrue(typescript(e).contains("    [Mark.ONE]: { text: \"a\\u0001b\\u2028c\\rd\\ne\" },\n"), typescript(e));
    }

    @Test
    public void withoutAJsonCodeEveryColumnButTheLabelIsOne() {
        EnumSpec e = spec("Kind", "code", "string(1)", "label", "string(20)").constant("A", cells("a", "Ay"));
        String ts = typescript(e);
        assertTrue(
                ts.contains("export const Kind = {\n    A: \"A\"\n} as const;"), "the wire value is the name:\n" + ts);
        assertTrue(
                ts.contains("export const KindColumns: Record<Kind, { code: string }> = {\n"
                        + "    [Kind.A]: { code: \"a\" },\n"
                        + "};"),
                ts);
    }
}
