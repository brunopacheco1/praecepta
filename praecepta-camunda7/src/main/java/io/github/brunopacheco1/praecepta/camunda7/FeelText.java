/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.feel.FeelExpression;

/**
 * FEEL as text: its string literals, comments and words, told apart, so that a change touches only what it is meant to.
 * It never fails: what FEEL's parser makes of a text is the engine's to say.
 */
final class FeelText {

    private static final String SATISFIES = "satisfies";

    private enum Kind {
        STRING,
        COMMENT,
        SPACE,
        WORD,
        SYMBOL,
    }

    private record Token(Kind kind, String text) {

        boolean is(String expected) {
            return text.equals(expected);
        }

        /** Whether it is neither white space nor a comment. */
        boolean isCode() {
            return kind != Kind.SPACE && kind != Kind.COMMENT;
        }
    }

    /**
     * An input entry's unary tests.
     *
     * @param negated whether they are within {@code not(...)}
     */
    record Tests(boolean negated, List<String> tests) {
    }

    private FeelText() {
    }

    private static List<Token> tokens(String text) {
        var tokens = new ArrayList<Token>();
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            int end = i + Character.charCount(text.codePointAt(i));
            var kind = Kind.SYMBOL;
            if (c == '"') {
                kind = Kind.STRING;
                end = afterString(text, i);
            } else if (text.startsWith("//", i) || text.startsWith("/*", i)) {
                kind = Kind.COMMENT;
                end = afterComment(text, i);
            } else if (isSpace(c)) {
                kind = Kind.SPACE;
            } else if (isWordPart(text.codePointAt(i))) {
                kind = Kind.WORD;
                while (end < text.length() && isWordPart(text.codePointAt(end))) {
                    end += Character.charCount(text.codePointAt(end));
                }
            }
            tokens.add(new Token(kind, text.substring(i, end)));
            i = end;
        }
        return tokens;
    }

    private static int afterString(String text, int open) {
        int i = open + 1;
        while (i < text.length() && text.charAt(i) != '"') {
            i += text.charAt(i) == '\\' ? 2 : 1;
        }
        return Math.min(i + 1, text.length());
    }

    private static int afterComment(String text, int start) {
        var close = text.charAt(start + 1) == '/' ? "\n" : "*/";
        int at = text.indexOf(close, start + 2);
        return at < 0 ? text.length() : at + close.length();
    }

    private static boolean isSpace(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }

    private static boolean isWordPart(int c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '?';
    }

    private static String mapped(String text, Function<Token, String> change) {
        var result = new StringBuilder(text.length());
        tokens(text).forEach(token -> result.append(change.apply(token)));
        return result.toString();
    }

    /** The text with the line breaks inside its string literals written as FEEL has them, {@code \n} and {@code \r}. */
    static String withoutLineBreaks(String text) {
        return mapped(text, token -> token.kind() == Kind.STRING ? escapedLineBreaks(token.text()) : token.text());
    }

    private static String escapedLineBreaks(String literal) {
        var escaped = new StringBuilder(literal.length());
        boolean escape = false;
        for (int i = 0; i < literal.length(); i++) {
            char c = literal.charAt(i);
            boolean lineBreak = c >= '\n' && c <= '\r';
            if (lineBreak && escape) {
                escaped.append('\\'); // a backslash before a line break is a character of the string
            }
            escape = c == '\\' && !escape;
            if (c == '\n') {
                escaped.append("\\n");
            } else if (c == '\r') {
                escaped.append("\\r");
            } else if (lineBreak) {
                escaped.append("\\u%04X".formatted((int) c));
            } else {
                escaped.append(c);
            }
        }
        return escaped.toString();
    }

    /** The text without its comments and the white space around it. */
    static String withoutComments(String text) {
        return mapped(text, token -> token.kind() == Kind.COMMENT ? " " : token.text()).strip();
    }

    /** The text to put within another, each comment to the end of its line closed. */
    static String embedded(String text) {
        return mapped(text, FeelText::closed).strip();
    }

    private static String closed(Token token) {
        var text = token.text();
        if (token.kind() != Kind.COMMENT || !text.startsWith("//")) {
            return text;
        }
        var comment = "/*" + text.substring(2).stripTrailing().replace("*/", "* /") + " */";
        return text.endsWith("\n") ? comment + "\n" : comment;
    }

    /** Whether the text holds a word, outside strings and comments. */
    static boolean holdsWord(String text, String word) {
        return tokens(text).stream().anyMatch(token -> token.kind() == Kind.WORD && token.is(word));
    }

    /** Whether the text holds {@code ?} after {@code satisfies}, where FEEL evaluates it only for a list with an element. */
    static boolean readsInputWithinQuantifier(String text) {
        return text.contains(SATISFIES) && tokens(text).stream().dropWhile(token -> !token.is(SATISFIES)).anyMatch(token -> token.is("?"));
    }

    /**
     * Whether {@code and}, {@code or} or a comparison follows a list after {@code in}, as in {@code a in list or b}: Camunda 7
     * reads it as part of what {@code in} tests, unless that is in brackets of its own or an interval.
     */
    @SuppressWarnings("java:S6916") // Java has guards after patterns only, not after constants
    static boolean readsOnAfterIn(String text) {
        var code = code(text);
        var afterIn = new BitSet(); // whether what is read at each depth of brackets comes after "in"
        int depth = 0;
        for (int i = 0; i < code.size(); i++) {
            var next = i + 1 < code.size() ? code.get(i + 1).text() : "";
            switch (code.get(i).text()) {
                case "in" -> afterIn.set(depth, !Set.of("(", "]", "<", ">", "=", "!").contains(next));
                case ",", "then", "else", SATISFIES, "return" -> afterIn.clear(depth);
                case "(", "[", "{" -> afterIn.clear(++depth);
                case ")", "]", "}" -> depth = Math.max(0, depth - 1);
                case "." -> {
                    if (next.equals(".")) {
                        afterIn.clear(Math.max(0, depth - 1)); // the brackets are an interval's
                    }
                }
                case "and", "or", "=", "!", "<", ">" -> {
                    if (afterIn.get(depth)) {
                        return true;
                    }
                }
                default -> {
                    // an operand
                }
            }
        }
        return false;
    }

    /** The text with every occurrence of a word, outside strings and comments, replaced. */
    static String withWord(String text, String word, String replacement) {
        return mapped(text, token -> token.kind() == Kind.WORD && token.is(word) ? replacement : token.text());
    }

    /** Whether the text is one word that may name something in FEEL, and so no keyword, nor {@code null}. */
    static boolean isName(String text) {
        var tokens = tokens(text);
        return tokens.size() == 1 && tokens.getFirst().kind() == Kind.WORD && !Character.isDigit(text.codePointAt(0)) && !text.contains("?")
                && FeelExpression.keywordStart(text) == null;
    }

    /** Whether the text is a name, or a path of names ({@code caseData.status}), and nothing else. */
    static boolean isPath(String text) {
        return isName(firstPart(text)) && pathAt(tokens(text), 0).equals(text);
    }

    /** Of a path, its first name. */
    static String firstPart(String path) {
        return path.contains(".") ? path.substring(0, path.indexOf('.')) : path;
    }

    /** The paths the text reads, as {@code caseData.status}; a name alone is none. */
    static List<String> paths(String text) {
        var code = code(text);
        var paths = new ArrayList<String>();
        for (int i = 0; i < code.size(); i++) {
            var path = isPart(code, i) ? "" : pathAt(code, i);
            if (path.contains(".")) {
                paths.add(path);
            }
        }
        return paths;
    }

    /** Whether a token is a part of a path after its dot, not the end of an interval after its two. */
    private static boolean isPart(List<Token> code, int i) {
        return i > 0 && code.get(i - 1).is(".") && !(i > 1 && code.get(i - 2).is("."));
    }

    /** The path of names that starts at a token, of one name or more; empty if none does. */
    private static String pathAt(List<Token> code, int start) {
        if (start >= code.size() || code.get(start).kind() != Kind.WORD || Character.isDigit(code.get(start).text().codePointAt(0))) {
            return "";
        }
        var path = new StringBuilder(code.get(start).text());
        for (int i = start + 1; i + 1 < code.size() && code.get(i).is(".") && code.get(i + 1).kind() == Kind.WORD; i += 2) {
            path.append('.').append(code.get(i + 1).text());
        }
        return path.toString();
    }

    /**
     * What the text gives as it is, as far as its words tell: itself, or a branch of an {@code if}, where that is a path
     * ({@code caseData.status}), or a list or a context written out ({@code [} or an opening brace).
     */
    static List<String> results(String text) {
        var code = code(text);
        var results = new ArrayList<String>();
        for (int i = 0; i < code.size(); i++) {
            if (i == 0 || code.get(i - 1).is("then") || code.get(i - 1).is("else")) {
                var result = resultAt(code, i);
                if (!result.isEmpty()) {
                    results.add(result);
                }
            }
        }
        return results;
    }

    /** What the value that starts at a token is, a path or the bracket of a list or a context; empty if it is neither. */
    private static String resultAt(List<Token> code, int start) {
        if (code.get(start).is("[") || code.get(start).is("{")) {
            return code.get(start).text();
        }
        var path = pathAt(code, start);
        int after = start + 2 * (int) path.chars().filter(c -> c == '.').count() + 1;
        return after == code.size() || code.get(after).is("else") || code.get(after).is(")") ? path : "";
    }

    /** The words that may name what the text reads: not a part of a path after its dot, a function called, or a context's key. */
    static List<String> names(String text) {
        var code = code(text);
        var names = new ArrayList<String>();
        for (int i = 0; i < code.size(); i++) {
            var next = i + 1 < code.size() ? code.get(i + 1).text() : "";
            if (!isPart(code, i) && !next.equals("(") && !next.equals(":") && isName(code.get(i).text())) {
                names.add(code.get(i).text());
            }
        }
        return names;
    }

    /** The functions the text calls that have a name of one word. */
    static List<String> calls(String text) {
        var code = code(text);
        return IntStream.range(0, code.size() - 1).filter(i -> code.get(i).kind() == Kind.WORD && code.get(i + 1).is("("))
                .mapToObj(i -> code.get(i).text()).toList();
    }

    private static List<Token> code(String text) {
        return tokens(text).stream().filter(Token::isCode).toList();
    }

    /**
     * An input entry's unary tests, split at the commas between them; null if its brackets do not pair, in which case
     * FEEL does not read it either.
     */
    static @Nullable Tests unaryTests(String entry) {
        var tokens = tokens(embedded(entry));
        var code = tokens.stream().filter(Token::isCode).toList();
        if (code.size() > 2 && code.get(0).is("not") && code.get(1).is("(") && code.getLast().is(")") && closesLast(code)) {
            var body = new ArrayList<>(tokens.stream().dropWhile(token -> token != code.get(1)).skip(1).toList());
            while (!body.isEmpty() && !body.getLast().is(")")) {
                body.removeLast();
            }
            body.removeLast();
            var tests = split(body);
            return tests == null ? null : new Tests(true, tests);
        }
        var tests = split(tokens);
        return tests == null ? null : new Tests(false, tests);
    }

    /** Whether the bracket after the first word closes at the end, so that {@code not(a) or b} is no negation. */
    private static boolean closesLast(List<Token> code) {
        var brackets = new Brackets();
        for (int i = 1; i < code.size(); i++) {
            brackets.read(code.get(i));
            if (brackets.depth() == 0) {
                return i == code.size() - 1;
            }
        }
        return false;
    }

    private static @Nullable List<String> split(List<Token> tokens) {
        var tests = new ArrayList<String>();
        var brackets = new Brackets();
        var test = new StringBuilder();
        for (var token : tokens) {
            boolean between = token.is(",") && brackets.depth() == 0;
            brackets.read(token);
            if (between) {
                tests.add(test.toString().strip());
                test.setLength(0);
            } else {
                test.append(token.text());
            }
        }
        tests.add(test.toString().strip());
        return brackets.depth() == 0 && tests.stream().noneMatch(String::isEmpty) ? tests : null;
    }

    /**
     * The brackets open at a place of a text. An interval may be written with its brackets turned outwards
     * ({@code ]1..5[}): a {@code ]} where a value may start opens one, and a {@code [} after its {@code ..} closes it.
     */
    private static final class Brackets {
        /** One entry per open bracket: whether {@code ..} follows it, as in an interval. */
        private final ArrayDeque<Boolean> open = new ArrayDeque<>();
        /** The token before, other than white space and comments. */
        private String previous = "";

        int depth() {
            return open.size();
        }

        @SuppressWarnings("java:S6916") // Java has guards after patterns only, not after constants
        void read(Token token) {
            if (!token.isCode()) {
                return;
            }
            var text = token.text();
            switch (token.kind() == Kind.SYMBOL ? text : "") {
                case "(", "{" -> open.push(false);
                case "[" -> {
                    if (Boolean.TRUE.equals(open.peek())) { // null if none is open
                        open.pop();
                    } else {
                        open.push(false);
                    }
                }
                case "]" -> {
                    if (previous.isEmpty() || previous.equals("(") || previous.equals(",") || previous.equals("in")) {
                        open.push(false);
                    } else {
                        open.poll();
                    }
                }
                case ")", "}" -> open.poll();
                case "." -> {
                    if (previous.equals(".") && !open.isEmpty()) {
                        open.pop();
                        open.push(true);
                    }
                }
                default -> {
                    // no bracket
                }
            }
            previous = text;
        }
    }
}
