/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import java.util.ArrayList;
import java.util.List;
import java.util.NavigableSet;
import java.util.TreeSet;

/**
 * The lines that say what a conversion changed, and what it could not. They hold names and expressions of the file, which
 * may come from anyone: a line is always one line of printable text, whatever the file holds.
 */
final class Changes {

    /** How a line starts that says what was not converted. */
    static final String NOT_CONVERTED = "NOT CONVERTED: ";
    /** What a line names that is about no one element. */
    static final String THE_FILE = "the file";

    private static final int LONGEST_QUOTE = 120;
    private static final int LONGEST_LINE = 2_000;

    private final List<String> lines = new ArrayList<>();
    private final NavigableSet<String> incomplete = new TreeSet<>();

    /** @param where the element changed, such as {@code decision 'Fee', rule 2} */
    void changed(String where, String what) {
        lines.add(printable(where + ": " + what));
    }

    /** Says what the file needs that the converter does not do, and a person has to look at. */
    void notConverted(String where, String what) {
        var line = printable(NOT_CONVERTED + where + ": " + what);
        lines.add(line);
        incomplete.add(line);
    }

    /** Whether a line says that something of an element was not converted. */
    boolean isIncomplete(String where) {
        var start = printable(NOT_CONVERTED + where);
        var line = incomplete.ceiling(start);
        return line != null && line.startsWith(start);
    }

    List<String> lines() {
        return List.copyOf(lines);
    }

    /** A name or an expression of the file, in quotes, cut if it is long. */
    static String quoted(String text) {
        return "'" + cut(text.strip(), LONGEST_QUOTE) + "'";
    }

    private static String cut(String text, int longest) {
        int looked = Math.min(text.length(), 2 * longest + 1); // not all of a long name for each line that has it
        return text.codePointCount(0, looked) <= longest ? text : text.substring(0, text.offsetByCodePoints(0, longest)) + "...";
    }

    static String printable(String text) {
        var line = new StringBuilder();
        cut(text, LONGEST_LINE).codePoints().forEach(c -> {
            if (c == '\n' || c == '\t') {
                line.append(' ');
            } else if (isPrintable(c)) {
                line.appendCodePoint(c);
            } else {
                line.append("\\u{%X}".formatted(c));
            }
        });
        return line.toString();
    }

    /** Not a control character, one that reorders or hides the text around it, nor one without a meaning of its own. */
    private static boolean isPrintable(int c) {
        return switch (Character.getType(c)) {
            case Character.CONTROL, Character.FORMAT, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.SURROGATE,
                    Character.PRIVATE_USE, Character.UNASSIGNED -> false;
            default -> true;
        };
    }
}
