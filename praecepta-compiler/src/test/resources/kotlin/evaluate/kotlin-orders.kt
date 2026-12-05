// SPDX-FileCopyrightText: Bruno Pacheco
//
// SPDX-License-Identifier: Apache-2.0
@file:JvmName("Check")

package com.acme.orders

import java.math.BigDecimal
import java.time.LocalDate
import java.time.Period

/** Evaluates the generated decisions of a model with structured input data, lists of contexts and a duration. */
fun check(): String {
    val order = OrdersModel.Order(
        listOf(OrdersModel.Order.Items(BigDecimal("150"), BigDecimal("2")), OrdersModel.Order.Items(BigDecimal("20"), BigDecimal("1"))),
        LocalDate.of(2024, 3, 1),
    )
    val lines: List<BigDecimal?>? = LineTotals.evaluate(LineTotalsInput(order))
    val summary: SummaryOutput? = Summary.evaluate(SummaryInput(order))
    val big: List<BigItemsOutput?>? = BigItems.evaluate(BigItemsInput(order))
    val renewal: Period? = Renewal.evaluate(RenewalInput(Period.ofYears(1)))
    val label = Label.evaluate(LabelInput(order, when_ = "rush"))
    // a context without components: a class with no properties
    val extras: ExtrasOutput? = Extras.evaluate(ExtrasInput())
    return "$lines; $summary; $big; $renewal; $label; ${Label.evaluate(LabelInput(order, "later"))}; ${extras?.toMap()}"
}
