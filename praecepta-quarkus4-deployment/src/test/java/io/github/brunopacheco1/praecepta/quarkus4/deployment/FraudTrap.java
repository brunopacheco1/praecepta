/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

/** A class that leaves a trace when it is initialised, and when its function is called. */
public class FraudTrap {

    static {
        System.setProperty("praecepta.trap", "initialised");
    }

    /** A function that no build may call. */
    public static int spring(int value) {
        System.setProperty("praecepta.trap", "called");
        return value;
    }
}
