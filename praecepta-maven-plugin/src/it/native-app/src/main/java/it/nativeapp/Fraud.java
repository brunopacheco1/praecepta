/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package it.nativeapp;

import javax.xml.datatype.Duration;
import javax.xml.datatype.XMLGregorianCalendar;

/** The functions that the plugin's list lets models call, which the generated {@code PraeceptaFunctions} calls. */
public final class Fraud {

    private Fraud() {
    }

    public static int score(String country, int orders) {
        return "PT".equals(country) ? orders : orders * 10;
    }

    /** The day after every one of the durations. */
    public static XMLGregorianCalendar later(XMLGregorianCalendar day, Duration... durations) {
        for (var duration : durations) {
            day.add(duration);
        }
        return day;
    }
}
