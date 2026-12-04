// SPDX-FileCopyrightText: Bruno Pacheco
//
// SPDX-License-Identifier: Apache-2.0
@file:JvmName("Check")

package com.acme.credit

import java.math.BigDecimal

/** Evaluates the generated decisions of a chain of tables and a literal expression. */
fun check(): String {
    val category: String? = RiskCategory.evaluate(RiskCategoryInput(BigDecimal("20")))
    val limit: BigDecimal? = CreditLimit.evaluate(CreditLimitInput(BigDecimal("30"), BigDecimal("1200")))
    val monthly = MonthlyLimit.evaluate(MonthlyLimitInput(BigDecimal("30"), BigDecimal("1200")))
    return "$category; $limit; $monthly; " + CreditModel.validationReport().issues().size
}
