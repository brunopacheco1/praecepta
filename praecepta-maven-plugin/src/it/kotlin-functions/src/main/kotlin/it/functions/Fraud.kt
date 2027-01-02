// SPDX-FileCopyrightText: Bruno Pacheco
//
// SPDX-License-Identifier: Apache-2.0
package it.functions

/** A function of the project that its models call: a static method of the class FraudKt. */
fun score(account: String?, blocked: List<*>?): Int = if (blocked.orEmpty().contains(account)) 100 else 0
