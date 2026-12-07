package io.elasticore.springboot3.mask;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Issue 355: the shapes with options (DIGITS, PARTS, ALL) and a class of the project's own (using), as the function
 * {@link Masks#of(Mask)} returns for the JSON, the export and the generated update alike.
 */
class MasksTest {

    /**
     * The guide's example: a Korean base (road-name) address keeps its leading parts up to the city, county or
     * district (시, 도, 군, 구) - at most three - and masks the rest, character by character, the spaces kept.
     */
    public static class BaseAddressMask implements UnaryOperator<String> {
        private static final Pattern REGION = Pattern.compile(".+[시도군구]");

        @Override
        public String apply(String address) {
            String[] parts = address.split(" ", -1);
            StringBuilder out = new StringBuilder();
            boolean region = true;
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) out.append(' ');
                region = region && i < 3 && REGION.matcher(parts[i]).matches();
                out.append(region ? parts[i] : "*".repeat(parts[i].codePointCount(0, parts[i].length())));
            }
            return out.toString();
        }
    }

    /** A class without a constructor without arguments. */
    public static class NeedsAnArgument implements UnaryOperator<String> {
        public NeedsAnArgument(String unused) {}

        @Override
        public String apply(String value) {
            return value;
        }
    }

    static class Dto {
        @Mask(value = MaskType.DIGITS, tail = 4)
        private String account;

        @Mask(value = MaskType.PARTS, keep = 1)
        private String name;

        @Mask(using = BaseAddressMask.class, scope = MaskScope.LIST)
        private String address;

        @Mask(MaskType.PHONE)
        private String phone;

        @Mask(value = MaskType.DIGITS, head = 6)
        private String rrn;

        @Mask(using = NeedsAnArgument.class)
        private String broken;

        private String plain;

        private String card;

        @Mask(MaskType.CARD)
        public String getCard() {
            return card;
        }
    }

    static class Child extends Dto {}

    private static Mask on(String field) throws Exception {
        return Dto.class.getDeclaredField(field).getAnnotation(Mask.class);
    }

    @Test
    void digitsKeepTheirHeadAndTailAndTheSeparators() throws Exception {
        UnaryOperator<String> account = Masks.of(on("account"));
        assertEquals("***-***-**6789", account.apply("110-123-456789"));
        assertEquals("****-****-****-3456", account.apply("1234-5678-9012-3456"));
        assertEquals("****1234", account.apply("98761234"));
        // No more digits than head and tail together: masked whole, as CARD and RRN are.
        assertEquals("***", account.apply("123"));
        assertEquals("900101-*******", Masks.of(on("rrn")).apply("900101-1234567"));
        // Without options, every digit.
        assertEquals("***-****", MaskType.DIGITS.apply("123-4567"));
    }

    @Test
    void partsKeepTheFirstPartsAndMaskTheRestButTheSeparators() throws Exception {
        assertEquals("Kim *****", Masks.of(on("name")).apply("Kim Minsu"));
        assertEquals("山田 **", Masks.of(on("name")).apply("山田 太郎"));
        // keep = 0 (the default): every part masked, the separators kept - a detail address.
        assertEquals("**** ****", MaskType.PARTS.apply("101동 202호"));
        assertEquals("a,*,*", MaskType.maskParts("a,b,c", ",", 1));
        assertEquals("a,b,c", MaskType.maskParts("a,b,c", ",", 5));
        assertEquals("**,***", MaskType.maskParts("ab,cde", ",", 0));
        assertEquals("abc", MaskType.maskParts("abc", "", 1));
        assertEquals("***", MaskType.maskParts("abc", "", 0));
    }

    @Test
    void allMasksEveryCharacterButWhiteSpace() {
        assertEquals("**** ****", MaskType.ALL.apply("101동 202호"));
    }

    @Test
    void usingNamesAClassOfTheProjectsOwn() throws Exception {
        UnaryOperator<String> address = Masks.of(on("address"));
        assertEquals("서울특별시 강남구 **** ***", address.apply("서울특별시 강남구 테헤란로 123"));
        assertEquals("경기도 성남시 분당구 **** ***", address.apply("경기도 성남시 분당구 판교역로 166"));
        assertEquals("경기도 화성시 **** *", address.apply("경기도 화성시 동탄대로 1"));
        assertEquals("세종특별자치시 ***** ****", address.apply("세종특별자치시 한누리대로 2130"));
    }

    @Test
    void theOptionsDefaultToTodaysShape() throws Exception {
        Mask phone = on("phone");
        assertEquals(MaskScope.ALWAYS, phone.scope());
        assertSame(Mask.ByType.class, phone.using());
        assertEquals("010-****-5678", Masks.of(phone).apply("010-1234-5678"));
        assertNull(Masks.of(phone).apply(null));
    }

    @Test
    void theFunctionOfAPropertyIsReadFromItsFieldOrGetterAndItsParents() {
        assertEquals("***-***-**6789", Masks.of(Dto.class, "account").apply("110-123-456789"));
        assertEquals("***-***-**6789", Masks.of(Child.class, "account").apply("110-123-456789"));
        assertEquals("1234-****-****-3456", Masks.of(Dto.class, "card").apply("1234-5678-9012-3456"));
        assertSame(Masks.of(Dto.class, "account"), Masks.of(Dto.class, "account"));
        IllegalArgumentException none =
                assertThrows(IllegalArgumentException.class, () -> Masks.of(Dto.class, "plain"));
        assertTrue(none.getMessage().contains("plain has no @Mask"), none.getMessage());
    }

    @Test
    void aClassWithoutAConstructorWithoutArgumentsIsSaid() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> Masks.of(on("broken")));
        assertTrue(e.getMessage().contains("NeedsAnArgument"), e.getMessage());
    }
}
