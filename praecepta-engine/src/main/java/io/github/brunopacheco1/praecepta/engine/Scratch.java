/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine;

import java.util.Arrays;

import org.jspecify.annotations.Nullable;

/**
 * The scratch space of the evaluations on one platform thread, reused from one evaluation to the next so that they
 * allocate less (#208): a decision table's matching rules ({@link BitsetIndex#match}) and a graph's slots
 * ({@link DecisionGraph}). Engines and graphs stay immutable: this belongs to the thread, never to them.
 *
 * <p>An evaluation takes an array and gives it back when it is done, in a {@code finally}. While it holds it, an
 * evaluation it starts on the same thread (a business knowledge model whose decision table invokes the model again, a
 * decision service) finds none and allocates its own, so no two evaluations share one. One that fails halfway gives its
 * array back as it is; the next fills it before reading it.
 *
 * <p>A virtual thread has none ({@link #current()} is null): it would be made again for each, as a server that starts
 * one per request does, and cost more than it saves.
 */
final class Scratch {

    /** The largest match, in words of 64 rules, kept: a larger one is allocated each time. */
    static final int MAX_WORDS = 1024;

    private static final ThreadLocal<Scratch> PER_THREAD = ThreadLocal.withInitial(Scratch::new);

    /** A free match of each length, in words; null where it is taken, or none was made yet. */
    private long[] @Nullable [] matches = new long[4][];
    /** The free slots of a graph's evaluation, all null; null while taken. */
    private @Nullable Object @Nullable [] slots;

    private Scratch() {
    }

    /** The current thread's scratch space; null on a virtual thread. */
    static @Nullable Scratch current() {
        return Thread.currentThread().isVirtual() ? null : PER_THREAD.get();
    }

    /** A match of {@code words} words, of any content, which the caller gives back with {@link #giveBack(long[])}. */
    long[] match(int words) {
        if (words < matches.length) {
            var free = matches[words];
            if (free != null) {
                matches[words] = null;
                return free;
            }
        }
        return new long[words];
    }

    /** Gives back a match taken with {@link #match(int)}, for the next evaluation. */
    void giveBack(long[] match) {
        int words = match.length;
        if (words > MAX_WORDS) {
            return;
        }
        if (words >= matches.length) {
            matches = Arrays.copyOf(matches, Math.max(words + 1, 2 * matches.length));
        }
        matches[words] = match;
    }

    /**
     * The slots of a graph's evaluation, at least {@code count} of them, all null, which the caller gives back with
     * {@link #giveBack(Object[], int)}.
     */
    @Nullable Object[] slots(int count) {
        var free = slots;
        if (free != null && free.length >= count) {
            slots = null;
            return free;
        }
        return new @Nullable Object[count];
    }

    /**
     * Gives back slots taken with {@link #slots(int)}, of which the first {@code count} were used: they are cleared, so
     * that the thread keeps no value of the evaluation.
     */
    void giveBack(@Nullable Object[] used, int count) {
        Arrays.fill(used, 0, count, null);
        var free = slots;
        if (free == null || free.length < used.length) {
            slots = used;
        }
    }
}
