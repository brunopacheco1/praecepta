/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import java.util.Arrays;

import org.jspecify.annotations.Nullable;

/**
 * The scratch space of a decision graph's evaluations on one platform thread, reused from one evaluation to the next so
 * that they allocate less (#208): the graph's slots, and its decision tables' matching rules
 * ({@link BitsetIndex#match}). Graphs and engines stay immutable: this belongs to the thread, never to them.
 *
 * <p>An evaluation takes an array and gives it back when it is done, in a {@code finally}. While it holds it, an
 * evaluation it starts on the same thread (a decision service, a business knowledge model whose decision table invokes
 * the model again) finds it taken and allocates its own, so no two evaluations share one. One that fails halfway gives
 * its array back as it is; the next fills it before reading it. Taking and giving back only set a flag: storing an array
 * in a field of an object that has lived long costs the garbage collector more than allocating it anew.
 *
 * <p>A virtual thread has none ({@link #current()} is null): it would be made again for each, as a server that starts
 * one per request does, and cost more than it saves. A decision table evaluated alone has none either
 * ({@link PraeceptaEngine#evaluate(Object)}): looking it up costs more than its few words of matching rules.
 */
final class Scratch {

    /** The longest match kept, in words of 64 rules; a longer one is allocated each time. */
    static final int MAX_WORDS = 64;

    // kept for the thread's life on purpose: reusing it is the point, and it holds no value of an evaluation once given back
    @SuppressWarnings("java:S5164")
    private static final ThreadLocal<Scratch> PER_THREAD = ThreadLocal.withInitial(Scratch::new);

    /** A match of each length, in words, made the first time one of that length was asked for. */
    private final long[][] matches = new long[MAX_WORDS + 1][];
    /** Whether the match of each length is taken. */
    private final boolean[] taken = new boolean[MAX_WORDS + 1];
    /** The slots, all null while they are free; made, or made larger, when asked for more than they hold. */
    private @Nullable Object[] slots = new @Nullable Object[0];
    private boolean slotsTaken;

    private Scratch() {
    }

    /** The current thread's scratch space; null on a virtual thread. */
    static @Nullable Scratch current() {
        return Thread.currentThread().isVirtual() ? null : PER_THREAD.get();
    }

    /**
     * A match of {@code words} words, of any content, which the caller gives back with {@link #giveBack(long[])}; a new
     * one if this one is taken, or longer than those kept.
     */
    long[] match(int words) {
        if (words > MAX_WORDS || taken[words]) {
            return new long[words];
        }
        var match = matches[words];
        if (match == null) {
            match = new long[words];
            matches[words] = match;
        }
        taken[words] = true;
        return match;
    }

    /** Gives back a match {@link #match(int)} gave: frees it if it is this thread's. */
    void giveBack(long[] match) {
        int words = match.length;
        if (words <= MAX_WORDS && matches[words] == match) {
            taken[words] = false;
        }
    }

    /**
     * Slots for a graph's evaluation, at least {@code count} of them, all null, which the caller gives back with
     * {@link #giveBack(Object[], int)}; new ones if these are taken.
     */
    @Nullable Object[] slots(int count) {
        if (slotsTaken) {
            return new @Nullable Object[count];
        }
        if (slots.length < count) {
            slots = new @Nullable Object[count];
        }
        slotsTaken = true;
        return slots;
    }

    /**
     * Gives back slots {@link #slots(int)} gave, of which the first {@code count} were used: if they are this thread's,
     * they are cleared, so that the thread keeps no value of the evaluation, and freed.
     */
    void giveBack(@Nullable Object[] used, int count) {
        if (used == slots) {
            Arrays.fill(used, 0, count, null);
            slotsTaken = false;
        }
    }

    /**
     * Keeps slots {@link #slots(int)} gave from being reused, as a value of the evaluation may read them: the thread's
     * are replaced by new ones.
     */
    void keep(@Nullable Object[] used) {
        if (used == slots) {
            slots = new @Nullable Object[used.length];
            slotsTaken = false;
        }
    }
}
