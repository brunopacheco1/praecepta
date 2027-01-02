/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.spring.scanned;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.brunopacheco1.praecepta.engine.feel.ExternalFunctions;
import io.github.brunopacheco1.praecepta.spring.PraeceptaFunctions;

/** Found by scanning, so that Spring reads its class file rather than the class. */
@Configuration(proxyBeanMethods = false)
public class ScannedFunctions {

    @Bean
    static ExternalFunctions scanned(@Value("${factor:3}") String factor) {
        return PraeceptaFunctions.functions();
    }
}
