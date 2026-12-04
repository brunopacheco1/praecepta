/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.benchmarks.modes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Percentage.withPercentage;

import org.junit.jupiter.api.Test;

class LatencyHistogramTest {

    @Test
    void percentiles_are_within_two_percent() {
        var histogram = new LatencyHistogram();
        for (long value = 1; value <= 100_000; value++) {
            histogram.record(value);
        }

        assertThat(histogram.count()).isEqualTo(100_000);
        assertThat(histogram.percentile(50)).isCloseTo(50_000, withPercentage(2));
        assertThat(histogram.percentile(99)).isCloseTo(99_000, withPercentage(2));
        assertThat(histogram.percentile(100)).isEqualTo(100_000.0);
        assertThat(histogram.max()).isEqualTo(100_000);
    }

    @Test
    void small_values_are_exact() {
        var histogram = new LatencyHistogram();
        histogram.record(40);
        histogram.record(41);
        histogram.record(42);

        assertThat(histogram.percentile(50)).isEqualTo(41.0);
        assertThat(histogram.percentile(0)).isEqualTo(40.0);
    }

    @Test
    void every_bucket_starts_where_its_values_do() {
        for (long value = 0; value < 1_000_000; value += 7) {
            int index = LatencyHistogram.index(value);

            assertThat(LatencyHistogram.lowest(index)).isLessThanOrEqualTo(value);
            assertThat(LatencyHistogram.lowest(index + 1)).isGreaterThan(value);
        }
    }

    @Test
    void an_empty_histogram_has_no_percentiles() {
        assertThat(new LatencyHistogram().percentile(50)).isNaN();
    }
}
