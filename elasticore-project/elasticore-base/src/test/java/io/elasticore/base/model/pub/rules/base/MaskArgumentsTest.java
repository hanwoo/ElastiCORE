package io.elasticore.base.model.pub.rules.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Issue 355: the generator reads the arguments of the runtime's {@code @Mask} as env.yml writes them, and a Kotlin
 * DTO names a class the Kotlin way.
 */
public class MaskArgumentsTest {

    private static Map<String, String> map(String... kv) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    @Test
    public void theArgumentsAreReadByTheirNames() {
        assertEquals(map("value", "a.MaskType.PHONE"), MaskedFields.arguments("a.MaskType.PHONE"));
        assertEquals(map("value", "MaskType.PHONE"), MaskedFields.arguments(" value = MaskType.PHONE "));
        assertEquals(map(), MaskedFields.arguments(""));
        assertEquals(
                map("value", "MaskType.DIGITS", "tail", "4"),
                MaskedFields.arguments("value = MaskType.DIGITS, tail = 4"));
        // A comma or an '=' inside a string literal is the literal's.
        assertEquals(
                map("value", "MaskType.PARTS", "separator", "\", =\"", "keep", "1"),
                MaskedFields.arguments("value = MaskType.PARTS, separator = \", =\", keep = 1"));
        assertEquals(map("using", "a.b.AddressMask.class"), MaskedFields.arguments("using = a.b.AddressMask.class"));
        // A bare value among named ones, a name twice, an unclosed literal: not read.
        assertNull(MaskedFields.arguments("MaskType.DIGITS, tail = 4"));
        assertNull(MaskedFields.arguments("tail = 4, tail = 5"));
        assertNull(MaskedFields.arguments("separator = \", keep = 1"));
        assertNull(MaskedFields.arguments("value = (MaskType.PHONE"));
    }

    @Test
    public void kotlinNamesAClassWithDoubleColons() {
        assertEquals(
                "@a.Mask(using = com.acme.AddressMask::class)",
                DtoBaseRules.kotlinClassLiterals("@a.Mask(using = com.acme.AddressMask.class)"));
        assertEquals(
                "@a.Mask(using = AddressMask::class, separator = \"x.class\")",
                DtoBaseRules.kotlinClassLiterals("@a.Mask(using = AddressMask.class, separator = \"x.class\")"));
        // Already Kotlin's, or no class literal: as written.
        assertEquals("@a.Mask(using = A::class)", DtoBaseRules.kotlinClassLiterals("@a.Mask(using = A::class)"));
        assertEquals("@a.Mask(a.MaskType.PHONE)", DtoBaseRules.kotlinClassLiterals("@a.Mask(a.MaskType.PHONE)"));
        assertEquals("@X(y = a.classic)", DtoBaseRules.kotlinClassLiterals("@X(y = a.classic)"));
        assertEquals("@X(y = 'c', z = B::class)", DtoBaseRules.kotlinClassLiterals("@X(y = 'c', z = B.class)"));
    }
}
