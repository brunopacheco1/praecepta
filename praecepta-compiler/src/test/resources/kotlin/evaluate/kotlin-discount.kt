// SPDX-FileCopyrightText: Bruno Pacheco
//
// SPDX-License-Identifier: Apache-2.0
@file:JvmName("Check")

import java.math.BigDecimal
import java.time.LocalDate

/** Evaluates the generated Discount (a single-hit table with an enum): an output, and null when no rule matches. */
fun check(): String {
    val gold = Discount.evaluate(DiscountInput(DiscountInput.Country.PT, BigDecimal("30"), LocalDate.of(2019, 1, 1)))
    val none: DiscountOutput? = Discount.evaluate(DiscountInput(DiscountInput.Country.FR, null, null))
    return "$gold; $none; " + gold?.discount?.add(BigDecimal.ONE)
}
