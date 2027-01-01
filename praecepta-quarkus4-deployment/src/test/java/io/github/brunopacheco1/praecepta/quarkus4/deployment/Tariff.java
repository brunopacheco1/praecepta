/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

/** The class of a Java function that the dev-mode test changes. */
public class Tariff {

    public static int discount(int amount) {
        return amount / 10;
    }
}
