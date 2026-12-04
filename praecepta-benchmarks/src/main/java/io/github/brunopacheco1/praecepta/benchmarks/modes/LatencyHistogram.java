/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.benchmarks.modes;

/**
 * Latencies in nanoseconds, counted in buckets whose width is under 2% of their value (exact below 128 ns), so that
 * percentiles of millions of decisions take a few kilobytes instead of a sorted array. The maximum is exact.
 */
final class LatencyHistogram {

    /** Values below this are counted exactly; above it, 64 buckets per power of two. */
    private static final int EXACT = 128;
    private static final int SUB_BUCKETS = 64;

    private final long[] counts = new long[EXACT + 64 * SUB_BUCKETS];
    private long total;
    private long max;

    void record(long nanos) {
        long value = Math.max(0, nanos);
        counts[index(value)]++;
        total++;
        max = Math.max(max, value);
    }

    long count() {
        return total;
    }

    long max() {
        return max;
    }

    /**
     * @param percentile from 0 to 100
     * @return the middle of the bucket that holds it (the value itself below 128 ns), never above the maximum; the
     *         maximum for 100
     */
    double percentile(double percentile) {
        if (total == 0) {
            return Double.NaN;
        }
        long rank = (long) Math.ceil(percentile / 100 * total);
        if (rank >= total) {
            return max;
        }
        long seen = 0;
        for (int i = 0; i < counts.length; i++) {
            seen += counts[i];
            if (seen >= Math.max(rank, 1)) {
                return Math.min(middle(i), max);
            }
        }
        return max;
    }

    static int index(long value) {
        if (value < EXACT) {
            return (int) value;
        }
        int shift = 63 - Long.numberOfLeadingZeros(value) - 6;
        return EXACT + (shift - 1) * SUB_BUCKETS + (int) ((value >> shift) - SUB_BUCKETS);
    }

    /** The lowest value of a bucket. */
    static long lowest(int index) {
        if (index < EXACT) {
            return index;
        }
        int shift = (index - EXACT) / SUB_BUCKETS + 1;
        return (SUB_BUCKETS + (long) ((index - EXACT) % SUB_BUCKETS)) << shift;
    }

    private static double middle(int index) {
        if (index < EXACT) {
            return index;
        }
        return (lowest(index) + lowest(index + 1)) / 2.0;
    }
}
