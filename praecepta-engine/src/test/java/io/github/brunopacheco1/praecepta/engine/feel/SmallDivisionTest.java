/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.MathContext;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * The division of short numbers with longs gives what the JDK's division to 34 digits gives, scale included (#157).
 */
class SmallDivisionTest {

    @ParameterizedTest
    @CsvSource({
        "5000, 12", "1, 3", "2, 3", "-2, 3", "2, -3", "1, 8", "10, 4", "6, 2", "100, 1", "1.00, 1", "1E+5, 1",
        "0, 7", "0.00, -7", "1, 999999999", "999999999999999999, 7", "123456789012345678, 999999937",
        "1, 7", "1, 17", "1, 81", "41, 333", "1E-30, 3", "7E+40, 3", "0.5, 0.25", "2.5, 1E+3"
    })
    void divides_as_the_jdk_does(BigDecimal a, BigDecimal b) {
        assertThat(SmallDivision.divide(a, b)).isEqualTo(a.divide(b, MathContext.DECIMAL128));
    }

    @ParameterizedTest
    @CsvSource({"1234567890123456789, 3", "1, 1234567890", "1E+200000, 3"})
    void leaves_longer_operands_to_the_jdk(BigDecimal a, BigDecimal b) {
        assertThat(SmallDivision.divide(a, b)).isNull();
    }

    @Property(tries = 20_000)
    void any_short_division_is_the_jdks(@ForAll("dividends") BigDecimal a, @ForAll("divisors") BigDecimal b) {
        assertThat(SmallDivision.divide(a, b)).isEqualTo(a.divide(b, MathContext.DECIMAL128));
    }

    @Provide
    Arbitrary<BigDecimal> dividends() {
        var unscaled = Arbitraries.oneOf(Arbitraries.longs().between(-999_999_999_999_999_999L, 999_999_999_999_999_999L),
                Arbitraries.longs().between(-10_000, 10_000));
        return decimals(unscaled);
    }

    @Provide
    Arbitrary<BigDecimal> divisors() {
        var unscaled = Arbitraries.oneOf(Arbitraries.longs().between(-999_999_999, 999_999_999),
                Arbitraries.longs().between(-400, 400)).filter(n -> n != 0);
        return decimals(unscaled);
    }

    private static Arbitrary<BigDecimal> decimals(Arbitrary<Long> unscaled) {
        var scale = Arbitraries.oneOf(Arbitraries.integers().between(-3, 3), Arbitraries.integers().between(-60, 60));
        return unscaled.flatMap(n -> scale.map(s -> BigDecimal.valueOf(n, s)));
    }
}
