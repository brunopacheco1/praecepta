/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.kotlin

/**
 * Marks the scopes of the DSL ([EngineScope], [RuleScope]), so that a block reaches only its own scope's functions:
 * inside a `rule { }`, `input(...)` and `output { }` of the engine around it do not compile.
 */
@DslMarker
@Target(AnnotationTarget.CLASS)
public annotation class PraeceptaDsl
