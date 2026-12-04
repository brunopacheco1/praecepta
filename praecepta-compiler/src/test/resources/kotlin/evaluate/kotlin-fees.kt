// SPDX-FileCopyrightText: Bruno Pacheco
//
// SPDX-License-Identifier: Apache-2.0
@file:JvmName("Check")

package com.acme.rules

/** Evaluates the generated Fees (COLLECT, SUM): the sum of the matching rules' fees. */
fun check(): String =
    "${Fees.evaluate(FeesInput(FeesInput.Zone.ISLANDS))}; ${Fees.evaluate(FeesInput(FeesInput.Zone.MAINLAND))?.fee}"
