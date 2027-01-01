/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;

/**
 * The work one conversion may do beyond reading and writing its file. It is spent where a small file can ask for much: on the
 * orders in which Camunda 7 evaluates decisions that require one another, and on text written more than once.
 */
final class Budget {

    /** A thousand times what the largest public files take, and a few seconds. */
    static final int STEPS = 50_000_000;

    private int left = STEPS;

    /** @throws InvalidDecisionTableException if the conversion has done all the work it may */
    void spend(int steps) {
        left -= steps;
        if (left < 0) {
            throw new InvalidDecisionTableException("Converting the model takes more than %,d steps: it has too many decisions that require "
                    .formatted(STEPS) + "one another, or too long expressions or names that many rules or decisions read");
        }
    }
}
