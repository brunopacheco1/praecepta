// SPDX-FileCopyrightText: Bruno Pacheco
//
// SPDX-License-Identifier: Apache-2.0
@file:JvmName("Check")

import java.math.BigDecimal

/** Evaluates the generated decisions of a model whose table gives a context. */
fun check(): String {
    val pricing: PricingOutput? = Pricing.evaluate(PricingInput("Gold"))
    return "$pricing; ${Shipping.evaluate(ShippingInput("Silver"))}; ${Total.evaluate(TotalInput(BigDecimal("100"), "Gold"))}"
}
