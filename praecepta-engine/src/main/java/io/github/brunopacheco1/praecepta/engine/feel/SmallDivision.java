/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.math.BigDecimal;
import java.math.BigInteger;

import org.jspecify.annotations.Nullable;

/**
 * FEEL's division of a number of up to 18 digits by one of up to 9, as business rules divide by 12, 100 or 365,
 * worked out with longs: the JDK divides to 34 digits through {@code BigInteger}s, which is most of what such a
 * division allocates (#157). Reading each operand's digits ({@link BigDecimal#unscaledValue()}) still makes a small
 * {@code BigInteger}, and so does a quotient of more than 18 digits, which most are. The quotient is the one
 * {@code a.divide(b, MathContext.DECIMAL128)} gives, scale included: rounded to 34 digits, ties to the even
 * neighbour, or, if exact, with no trailing zeros below the scale {@code a.scale() - b.scale()}.
 */
final class SmallDivision {

    /** FEEL's precision, and one more digit to round with. */
    private static final int DIGITS = 34;
    private static final int WITH_GUARD = DIGITS + 1;
    private static final long E9 = 1_000_000_000L;
    private static final long E18 = 1_000_000_000_000_000_000L;
    private static final BigInteger BIG_E18 = BigInteger.valueOf(E18);
    private static final long[] POWERS = new long[19];
    /** Beyond this, the scale is left to the JDK, whose result FEEL takes as out of range anyway. */
    private static final int MAX_SCALE = 100_000;

    static {
        POWERS[0] = 1;
        for (int i = 1; i < POWERS.length; i++) {
            POWERS[i] = POWERS[i - 1] * 10;
        }
    }

    private SmallDivision() {
    }

    /**
     * {@code a / b} as {@code a.divide(b, MathContext.DECIMAL128)} gives it, or null if the operands are too long to
     * divide here: {@code a} of more than 18 digits, {@code b} of more than 9, or a scale far out of FEEL's range.
     * {@code b} is not zero.
     */
    static @Nullable BigDecimal divide(BigDecimal a, BigDecimal b) {
        long preferredScale = (long) a.scale() - b.scale();
        if (a.precision() > 18 || b.precision() > 9 || Math.abs(preferredScale) > MAX_SCALE) {
            return null;
        }
        long dividend = a.unscaledValue().longValue();
        long divisor = b.unscaledValue().longValue();
        boolean negative = (dividend < 0) != (divisor < 0);
        dividend = Math.abs(dividend);
        divisor = Math.abs(divisor);
        long whole = dividend / divisor;
        long remainder = dividend % divisor;
        if (remainder == 0) {
            // exact, in at most 19 digits: the quotient at the preferred scale
            return BigDecimal.valueOf(negative ? -whole : whole, (int) preferredScale);
        }
        var quotient = new Digits(whole);
        quotient.fill(remainder, divisor);
        quotient.round();
        long scale = quotient.fraction + preferredScale;
        if (quotient.exact) {
            scale = quotient.strip(scale, preferredScale);
        }
        return quotient.value(negative, (int) scale);
    }

    /**
     * The quotient's leading significant digits, N = high * 10^18 + low, of which {@code fraction} are after the point:
     * 35 as {@link #fill} gives them, 34 once {@link #round}ed. Never leaves {@link #divide}, so the JIT's escape analysis may keep it off the heap.
     */
    private static final class Digits {
        private long high;
        private long low;
        private int count;
        private int fraction;
        /** Whether a digit past those kept is not zero. */
        private boolean sticky;
        /** Whether the quotient has no digit beyond the 34 kept, as {@link #round} finds. */
        private boolean exact;

        Digits(long whole) {
            high = whole / E18;
            low = whole % E18;
            count = whole == 0 ? 0 : digits(whole);
        }

        /** Appends the fraction's digits, nine at a time, up to 35 significant ones. */
        void fill(long remainder, long divisor) {
            while (count < WITH_GUARD) {
                // the next nine digits: remainder < divisor < 10^9, so remainder * 10^9 fits
                long scaled = remainder * E9;
                long chunk = scaled / divisor;
                remainder = scaled % divisor;
                if (count == 0) {
                    // leading zeros after the point are not significant, and the first chunk is not zero, as the
                    // quotient is more than 10^-9: its at most 9 digits are all taken
                    count = digits(chunk);
                    low = chunk;
                    fraction += 9;
                } else {
                    append(chunk, Math.min(9, WITH_GUARD - count));
                }
            }
            sticky |= remainder != 0;
        }

        /** Appends the first {@code take} of a chunk's nine digits; the others only count as dropped digits. */
        private void append(long chunk, int take) {
            long head = chunk / POWERS[9 - take];
            sticky |= chunk % POWERS[9 - take] != 0;
            // N * 10^take + head, with low split in two halves of nine digits so that nothing overflows
            long x = (low % E9) * POWERS[take] + head;
            long y = (low / E9) * POWERS[take] + x / E9;
            low = (y % E9) * E9 + x % E9;
            high = high * POWERS[take] + y / E9;
            count += take;
            fraction += take;
        }

        /** Rounds away the guard digit, ties to even. */
        void round() {
            int guard = (int) (low % 10);
            dropDigit();
            fraction--;
            exact = guard == 0 && !sticky;
            if (guard > 5 || guard == 5 && (sticky || (low & 1) == 1)) {
                // N never becomes 10^34: a quotient of a divisor below 10^9 is at least 10^-9 of its size away from
                // a power of ten, not within the 10^-34 rounding would carry over
                low++;
                if (low == E18) {
                    low = 0;
                    high++;
                }
            }
        }

        /** Drops an exact quotient's trailing zeros, down to the preferred scale; gives the scale left. */
        long strip(long scale, long preferredScale) {
            while (scale > preferredScale && low % 10 == 0) {
                dropDigit();
                scale--;
            }
            return scale;
        }

        private void dropDigit() {
            low = (high % 10) * (E18 / 10) + low / 10;
            high /= 10;
        }

        /** The number of digits of a positive long. */
        private static int digits(long value) {
            int digits = 1;
            while (digits < POWERS.length && value >= POWERS[digits]) {
                digits++;
            }
            return digits;
        }

        BigDecimal value(boolean negative, int scale) {
            if (high == 0) {
                return BigDecimal.valueOf(negative ? -low : low, scale);
            }
            var unscaled = BigInteger.valueOf(negative ? -high : high).multiply(BIG_E18).add(BigInteger.valueOf(negative ? -low : low));
            return new BigDecimal(unscaled, scale);
        }
    }
}
