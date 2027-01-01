/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package it.functions;

import java.util.List;

/** A function of the project that its models call, in a nested class. */
public final class Fraud {

    private Fraud() {
    }

    /** What the models may call. */
    public static final class Rules {

        private Rules() {
        }

        public static int score(String account, List<?> blocked) {
            return blocked.contains(account) ? 100 : 0;
        }
    }
}
