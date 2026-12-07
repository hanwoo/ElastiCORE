package io.elasticore.springboot3.mask;

/**
 * Where a {@link Mask} field is written masked.
 *
 * <p>{@code LIST} is presentation, not access control: whoever may read the row on its own sees the value plain.
 */
public enum MaskScope {

    /** In every answer: the default, and what {@code @Mask} always did. */
    ALWAYS,

    /**
     * Only inside a list: where the value is written inside a JSON array at any depth (a list or a page answer, a list
     * held by a single answer) and in the export of a search. A single row's answer shows it plain.
     */
    LIST
}
