package io.elasticore.base.model.pub.rules;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What a generation run found that 3.1 writes differently from 3.0 in this
 * project (issue 406): the rules that write it say so here as they run, and
 * elcoreMigrationCheck lists it in its report. Facts only - recording changes
 * nothing that is generated. Cleared at the start of each run.
 */
public final class UpgradeNotes {

    /** The kinds of change a rule records. */
    public enum Kind {
        /** A DTO field that carries a whole row for the holder's readers (issue 321): key Holder.field. */
        CARRIED_ROW,
        /** A CoreService method an owned service may clash with (issue 217): key Entity#method, value the row type. */
        CLEAN_PAIR,
        /** An @OneToOne(mappedBy) side the v3 JPA code maps without a column (issue 407). */
        INVERSE_ONE_TO_ONE,
        /** A layered entity whose states: are written in its CoreService (issue 320). */
        LAYERED_LIFECYCLE,
        /** A search DTO field whose @search(words: ...) MyBatis or MongoDB now applies (issue 410): value mode TAB paths. */
        WORDS_SEARCH
    }

    private static final Map<Kind, Map<String, String>> NOTES = new EnumMap<Kind, Map<String, String>>(Kind.class);

    private UpgradeNotes() {}

    /** Records one finding; the first value said for a key is kept. */
    public static synchronized void record(Kind kind, String key, String value) {
        Map<String, String> notes = NOTES.get(kind);
        if (notes == null) {
            notes = new LinkedHashMap<String, String>();
            NOTES.put(kind, notes);
        }
        if (!notes.containsKey(key)) notes.put(key, value == null ? "" : value);
    }

    /** The findings of a kind, by key, in the order they were recorded. */
    public static synchronized Map<String, String> of(Kind kind) {
        Map<String, String> notes = NOTES.get(kind);
        return notes == null ? new LinkedHashMap<String, String>() : new LinkedHashMap<String, String>(notes);
    }

    /** Forgets every finding: a run starts with none. */
    public static synchronized void reset() {
        NOTES.clear();
    }
}
