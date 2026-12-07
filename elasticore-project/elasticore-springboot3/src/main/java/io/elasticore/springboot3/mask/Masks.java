package io.elasticore.springboot3.mask;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/**
 * The function a {@link Mask} names: its shape with its options, or the project's own class. The JSON (both Jackson
 * generations), the export and the generated update (issue 270) all mask with it, so what the answer shows, what the
 * file holds and what the update compares a value sent back with are one by construction.
 */
public final class Masks {

    /**
     * A serialization attribute: {@code Boolean.TRUE} writes every {@link MaskScope#LIST} field masked, as inside a
     * list. The export sets it, since it writes its rows one at a time.
     */
    public static final String LIST = "io.elasticore.springboot3.mask.list";

    /** The one instance of each class {@link Mask#using()} names. */
    private static final ClassValue<UnaryOperator<String>> INSTANCES = new ClassValue<UnaryOperator<String>>() {
        @Override
        protected UnaryOperator<String> computeValue(Class<?> type) {
            return instance(type);
        }
    };

    /** The function of each property of a class, by its name. */
    private static final ClassValue<Map<String, UnaryOperator<String>>> BY_PROPERTY =
            new ClassValue<Map<String, UnaryOperator<String>>>() {
                @Override
                protected Map<String, UnaryOperator<String>> computeValue(Class<?> type) {
                    return new ConcurrentHashMap<String, UnaryOperator<String>>();
                }
            };

    private Masks() {}

    /**
     * The function the annotation names; null stays null. Its callers keep it - the serializer once per property, the
     * update through {@link #of(Class, String)} once per class and property - and the class {@link Mask#using()} names
     * is made once, so no map holds an annotation (and with it a restarted application's classes).
     */
    public static UnaryOperator<String> of(Mask mask) {
        return build(mask);
    }

    /**
     * The function of the {@link Mask} on a property of the class - its field, else its getter - for the generated
     * update, which compares a value sent back with the stored value masked. A property without one is a fault of
     * the caller.
     */
    public static UnaryOperator<String> of(Class<?> type, String property) {
        Map<String, UnaryOperator<String>> byName = BY_PROPERTY.get(type);
        UnaryOperator<String> found = byName.get(property);
        if (found == null) {
            Mask mask = find(type, property);
            if (mask == null) {
                throw new IllegalArgumentException(type.getName() + "." + property + " has no @Mask");
            }
            found = of(mask);
            byName.put(property, found);
        }
        return found;
    }

    private static UnaryOperator<String> build(Mask mask) {
        if (mask.using() != Mask.ByType.class) return nullSafe(INSTANCES.get(mask.using()));
        MaskType type = mask.value();
        if (type == MaskType.DIGITS) {
            int head = Math.max(0, mask.head());
            int tail = Math.max(0, mask.tail());
            return nullSafe(value -> MaskType.maskDigits(value, head, tail));
        }
        if (type == MaskType.PARTS) {
            String separator = mask.separator();
            int keep = Math.max(0, mask.keep());
            return nullSafe(value -> MaskType.maskParts(value, separator, keep));
        }
        return nullSafe(type::apply);
    }

    private static UnaryOperator<String> nullSafe(UnaryOperator<String> mask) {
        return value -> value == null ? null : mask.apply(value);
    }

    @SuppressWarnings("unchecked")
    private static UnaryOperator<String> instance(Class<?> type) {
        try {
            Constructor<?> constructor = type.getDeclaredConstructor();
            if (!constructor.canAccess(null)) constructor.setAccessible(true);
            return (UnaryOperator<String>) constructor.newInstance();
        } catch (ReflectiveOperationException | RuntimeException ex) {
            throw new IllegalStateException(
                    "@Mask(using = " + type.getName() + "): the class needs a constructor without arguments", ex);
        }
    }

    private static Mask find(Class<?> type, String property) {
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field field = c.getDeclaredField(property);
                Mask mask = field.getAnnotation(Mask.class);
                if (mask != null) return mask;
            } catch (NoSuchFieldException notHere) {
                // the class above may declare it
            }
        }
        if (property.isEmpty()) return null;
        String name = property.substring(0, 1).toUpperCase(Locale.ROOT) + property.substring(1);
        for (String getter : new String[] {"get" + name, "is" + name}) {
            try {
                Method method = type.getMethod(getter);
                Mask mask = method.getAnnotation(Mask.class);
                if (mask != null) return mask;
            } catch (NoSuchMethodException notThis) {
                // the other form
            }
        }
        return null;
    }
}
