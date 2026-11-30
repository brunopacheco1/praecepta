/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import java.math.BigDecimal;
import java.math.BigInteger;

/**
 * FEEL's division of a number of up to 18 digits by one of up to 9, as business rules divide by 12, 100 or 365,
 * worked out with longs: the JDK divides to 34 digits through {@code BigInteger}s, which is most of what such a
 * division allocates (#157). The quotient is the one {@code a.divide(b, MathContext.DECIMAL128)} gives, scale
 * included: rounded to 34 digits, ties to the even neighbour, or, if exact, with no trailing zeros below the
 * scale {@code a.scale() - b.scale()}.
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
    static BigDecimal divide(BigDecimal a, BigDecimal b) {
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
        // the quotient's leading 35 significant digits, N = high * 10^18 + low, of which `fraction` are after the point
        long high = whole / E18;
        long low = whole % E18;
        int count = whole == 0 ? 0 : digits(whole);
        int fraction = 0;
        boolean sticky = false;
        while (count < WITH_GUARD) {
            // the next nine digits: remainder < divisor < 10^9, so remainder * 10^9 fits
            long scaled = remainder * E9;
            long chunk = scaled / divisor;
            remainder = scaled % divisor;
            int take = Math.min(9, WITH_GUARD - count);
            if (count == 0) {
                // leading zeros after the point are not significant, and the first chunk is not zero, as the quotient is
                // more than 10^-9: its at most 9 digits are all taken
                count = digits(chunk);
                low = chunk;
                fraction += 9;
                continue;
            }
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
        sticky |= remainder != 0;
        // round away the guard digit, ties to even
        int guard = (int) (low % 10);
        low = (high % 10) * (E18 / 10) + low / 10;
        high /= 10;
        fraction--;
        if (guard > 5 || guard == 5 && (sticky || (low & 1) == 1)) {
            low++;
            if (low == E18) {
                low = 0;
                high++;
            }
            // N never becomes 10^34: a quotient of a divisor below 10^9 is at least 10^-9 of its size away from a
            // power of ten, not within the 10^-34 rounding would carry over
        }
        // an exact quotient loses its trailing zeros, down to the preferred scale; a rounded one keeps its 34 digits
        long scale = fraction + preferredScale;
        boolean exact = guard == 0 && !sticky;
        while (exact && scale > preferredScale && low % 10 == 0) {
            low = (high % 10) * (E18 / 10) + low / 10;
            high /= 10;
            scale--;
        }
        if (high == 0) {
            return BigDecimal.valueOf(negative ? -low : low, (int) scale);
        }
        var unscaled = BigInteger.valueOf(negative ? -high : high).multiply(BIG_E18).add(BigInteger.valueOf(negative ? -low : low));
        return new BigDecimal(unscaled, (int) scale);
    }

    /** The number of digits of a positive long. */
    private static int digits(long value) {
        int digits = 1;
        while (digits < POWERS.length && value >= POWERS[digits]) {
            digits++;
        }
        return digits;
    }
}
