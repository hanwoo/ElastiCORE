package io.elasticore.springboot3.mask;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.function.UnaryOperator;

/**
 * A response field shown masked: a String the application's JSON writes through {@link MaskType#apply}. Reading a
 * request is not changed. It names no Jackson type, so the same DTO works on Spring Boot 3 (Jackson 2) and 4
 * (Jackson 3); the runtime's auto-configuration registers the module that reads it.
 *
 * <p>In the DSL, through an env.yml annotation:
 *
 * <pre>
 * config:
 *   annotations:
 *     maskphone: "@dto:io.elasticore.springboot3.mask.Mask(io.elasticore.springboot3.mask.MaskType.PHONE)"
 * ...
 *     phone: string(20) @env:maskphone
 * </pre>
 *
 * <p>The options shape the mask further; each has a default that keeps {@code @Mask(MaskType.X)} what it was:
 *
 * <ul>
 *   <li>{@link #head()} and {@link #tail()}: the digits {@link MaskType#DIGITS} keeps at the start and at the end;
 *   <li>{@link #separator()} and {@link #keep()}: the parts {@link MaskType#PARTS} splits the value into, and how many
 *       of the first it keeps;
 *   <li>{@link #using()}: a class of the project's own that masks the value, in place of {@link #value()};
 *   <li>{@link #scope()}: where the value is masked - in every answer, or only where it is written inside a list.
 * </ul>
 *
 * <p>{@link Masks#of(Mask)} is the function an annotation names: the JSON, the export and the generated update all
 * mask with it.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD})
public @interface Mask {

    /** The shape of the mask; {@link MaskType#ALL} where only {@link #using()} is given. */
    MaskType value() default MaskType.ALL;

    /** {@link MaskType#DIGITS}: how many of the first digits are kept. */
    int head() default 0;

    /** {@link MaskType#DIGITS}: how many of the last digits are kept. */
    int tail() default 0;

    /** {@link MaskType#PARTS}: the text between two parts, kept where it stands. */
    String separator() default " ";

    /** {@link MaskType#PARTS}: how many of the first parts are kept; 0 masks every part. */
    int keep() default 0;

    /**
     * A shape of the project's own: a class implementing the JDK's {@code UnaryOperator<String>}, with a constructor
     * without arguments and no state - the runtime makes one and shares it. It replaces {@link #value()}. Kotlin
     * writes {@code using = AddressMask::class}.
     */
    Class<? extends UnaryOperator<String>> using() default ByType.class;

    /** Where the value is masked: in every answer (the default), or only inside a list. */
    MaskScope scope() default MaskScope.ALWAYS;

    /** The default of {@link #using()}: no class of the project's, the mask is {@link #value()}'s. */
    final class ByType implements UnaryOperator<String> {

        private ByType() {}

        @Override
        public String apply(String value) {
            throw new UnsupportedOperationException("Mask.ByType only marks that no class is given");
        }
    }
}
