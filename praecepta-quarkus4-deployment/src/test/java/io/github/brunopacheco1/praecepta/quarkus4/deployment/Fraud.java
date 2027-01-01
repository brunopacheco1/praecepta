/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

/** An application's functions for its models, and methods that are none. */
public class Fraud {

    /** One that no model defines, and other methods of its name. */
    public static BigDecimal score(String account, int attempts) {
        return BigDecimal.valueOf(account.length()).multiply(BigDecimal.valueOf(attempts));
    }

    static BigDecimal score(String account) {
        return score(account, 1);
    }

    public BigDecimal score(int attempts) {
        return BigDecimal.valueOf(attempts);
    }

    public static void score(long attempts) {
        // gives no result
    }

    /** Takes a value of every primitive type, and variable arguments. */
    public static String show(boolean a, byte b, short c, char d, int e, long f, float g, double h, List<?> list, Object... rest) {
        return "%s %d %d %s %d %d %s %s %s %s".formatted(a, b, c, d, e, f, g, h, list, Arrays.toString(rest));
    }

    /** A nested class, which inherits the function that {@code fraud.dmn} calls. */
    public static class Rules extends Inherited {
    }

    /** A class that is not public, whose public methods {@link Rules} has. */
    static class Inherited {
        public static <T extends Number> int score(BigDecimal amount) {
            return amount.intValue() / 10;
        }

        /** A class in one that is not public. */
        public static class Hidden {
            public static int score() {
                return 1;
            }
        }
    }

    /** An interface with a function. */
    public interface Limits {
        static double limit(double amount) {
            return amount;
        }
    }
}
