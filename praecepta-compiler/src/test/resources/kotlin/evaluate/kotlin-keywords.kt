// SPDX-FileCopyrightText: Bruno Pacheco
//
// SPDX-License-Identifier: Apache-2.0
@file:JvmName("Check")

package com.acme.`in`

import java.time.Duration
import java.time.OffsetTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** Evaluates the generated Keywords (RULE_ORDER, columns named by Kotlin keywords): every matching rule's output. */
fun check(): String {
    val input = KeywordsInput(
        when_ = KeywordsInput.When.ON,
        in_ = listOf(),
        fun_ = null,
        is_ = Duration.ofMinutes(30),
        at = OffsetTime.of(11, 0, 0, 0, ZoneOffset.ofHours(1)),
        val_ = ZonedDateTime.of(2024, 6, 1, 9, 0, 0, 0, ZoneId.of("Europe/Paris")),
    )
    val outputs: List<KeywordsOutput> = Keywords.evaluate(input)
    val none = Keywords.evaluate(input.copy(when_ = KeywordsInput.When.OFF))
    return outputs.joinToString { "${it.object_} ${it.typealias_} ${it.as_} ${it.until != null}" } + "; " + none.map { it.object_ }
}
