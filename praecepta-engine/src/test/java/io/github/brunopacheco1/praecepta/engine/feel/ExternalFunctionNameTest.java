/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.engine.feel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;

class ExternalFunctionNameTest {

    private static final String ARRAYS = "a.B.f(boolean[],byte[],short[],char[],int[],long[],float[],double[],java.lang.Object[])";

    // ---- one entry --------------------------------------------------------------------------------

    @Test
    void an_entry_names_a_class_a_method_and_its_parameter_types() {
        var name = ExternalFunctionName.parse("com.acme.Fraud.score(java.lang.String,java.util.List)");

        assertThat(name.className()).isEqualTo("com.acme.Fraud");
        assertThat(name.method()).isEqualTo("score");
        assertThat(name.parameterTypes()).containsExactly("java.lang.String", "java.util.List");
        assertThat(name).hasToString("com.acme.Fraud.score(java.lang.String,java.util.List)");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "java.lang.Math.max(double,double)", "java.lang.System.nanoTime()", "a.B.c()", "a.b_1.C2.d_(int)", "a.B$C.d(int)", "a.B$C$D.e(int)",
            "a._b.C.record(int)", ARRAYS,
            "a.B.f(boolean,byte,short,char,int,long,float,double)",
            "a.B.f(java.lang.Boolean,java.lang.Byte,java.lang.Short,java.lang.Character,java.lang.Integer,java.lang.Long)",
            "a.B.f(java.lang.Float,java.lang.Double,java.lang.String,java.lang.Object,java.math.BigDecimal,java.math.BigInteger)",
            "a.B.f(java.util.List,java.util.Map)",
            "a.B.f(java.util.List[],java.lang.String[])"})
    void an_entry_in_its_canonical_form_reads_as_itself(String entry) {
        assertThat(ExternalFunctionName.parse(entry)).hasToString(entry);
    }

    @Test
    void spaces_tabs_and_line_breaks_are_ignored() {
        assertThat(ExternalFunctionName.parse("\r\n\t java.lang.Math . max ( double,\n\t double ) "))
                .isEqualTo(ExternalFunctionName.parse("java.lang.Math.max(double,double)"));
    }

    @Test
    void an_array_may_be_written_as_java_names_its_class() {
        assertThat(ExternalFunctionName.parse("a.B.f([Z,[B,[S,[C,[I,[J,[F,[D,[Ljava.lang.Object;)")).isEqualTo(ExternalFunctionName.parse(ARRAYS))
                .hasToString(ARRAYS);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            // no class, method or parameters
            "``                                     | write its class",
            "java.lang.Math.max                     | write its class",
            "max(double,double)                     | write its class",
            "java.lang.Math.max(double,double       | write its class",
            "java.lang.Math.max double,double)      | write its class",
            "java.lang.Math.max(double)(double)     | write its class",
            "java.lang.Math.max(double)x            | write its class",
            "java.lang.Math.max(double);            | write its class",
            // no wildcard
            "java.lang.Math.*                       | write its class",
            "java.lang.Math.*(double)               | '*' is not a name",
            "java.lang.*.max(double)                | '*' is not a name",
            "java.lang.Math.max(*)                  | the parameter type '*'",
            // the class
            "Math.max(double,double)                | a class needs its package",
            "B$C.max(double,double)                 | a class needs its package",
            "a..B.c()                               | '' is not a name",
            ".a.B.c()                               | '' is not a name",
            "a.1B.c()                               | '1B' is not a name",
            "a.B-C.d()                              | 'B-C' is not a name",
            "a.B$.c()                               | '' is not a name",
            "a.B$$C.c()                             | '' is not a name",
            "a.B$C.D.c()                            | 'C.D' is not a name",
            "a.class.c()                            | 'class' is a reserved word",
            "a.B$int.c()                            | 'int' is a reserved word",
            "a._.B.c()                              | '_' is a reserved word",
            "a/b/C.d()                              | a class needs its package",
            "a.b/C.d()                              | 'b/C' is not a name",
            // the method
            "a.B.<init>()                           | '<init>' is not a name",
            "a.B.<clinit>()                         | '<clinit>' is not a name",
            "a.B.()                                 | '' is not a name",
            "a.B.c$d()                              | 'c$d' is not a name",
            "a.B.new()                              | 'new' is a reserved word",
            "a.B.null()                             | 'null' is a reserved word",
            // the parameter types
            "a.B.c(,)                               | the parameter type ''",
            "a.B.c(int,)                            | the parameter type ''",
            "a.B.c(,int)                            | the parameter type ''",
            "a.B.c(Integer)                         | the parameter type 'Integer'",
            "a.B.c(void)                            | the parameter type 'void'",
            "a.B.c(java.util.Date)                  | the parameter type 'java.util.Date'",
            "a.B.c(java.time.LocalDate)             | the parameter type 'java.time.LocalDate'",
            "a.B.c(java.util.List<java.lang.String>) | the parameter type 'java.util.List<java.lang.String>'",
            "a.B.c(int...)                          | the parameter type 'int...'",
            "a.B.c(int[][])                         | the parameter type 'int[][]'",
            "a.B.c([[I)                             | the parameter type '[[I'",
            "a.B.c([I[])                            | the parameter type '[I[]'",
            "a.B.c([])                              | the parameter type '[]'",
            "a.B.c([)                               | the parameter type '['",
            "a.B.c([V)                              | the parameter type '[V'",
            "a.B.c([Lint;)                          | the parameter type '[Lint;'",
            "a.B.c([L;)                             | the parameter type '[L;'",
            "a.B.c([Ljava.util.Date;)               | the parameter type '[Ljava.util.Date;'",
            "a.B.c([Ljava.lang.Object)              | the parameter type '[Ljava.lang.Object'"})
    void any_other_text_is_an_error_that_says_why(String entry, String why) {
        assertThatIllegalArgumentException().isThrownBy(() -> ExternalFunctionName.parse(entry))
                .withMessageStartingWith("'" + entry.replace(" ", "") + "' is not a Java function: ").withMessageContaining(why);
    }

    @Test
    void a_wrong_parameter_type_lists_the_types_there_are() {
        assertThatIllegalArgumentException().isThrownBy(() -> ExternalFunctionName.parse("a.B.c(java.util.Date)"))
                .withMessageContaining("the types are boolean, byte, ").withMessageContaining("java.util.List, java.util.Map, ")
                .withMessageEndingWith("java.util.List, java.util.Map, and arrays of them with one dimension");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "javax.xml.datatype.XMLGregorianCalendar     | javax.xml.datatype.XMLGregorianCalendar",
            "javax.xml.datatype.Duration                 | javax.xml.datatype.Duration",
            "javax.xml.datatype.Duration[]               | javax.xml.datatype.Duration[]",
            "[Ljavax.xml.datatype.XMLGregorianCalendar;  | javax.xml.datatype.XMLGregorianCalendar[]"})
    void the_types_of_table_47_for_dates_times_and_durations_are_accepted(String written, String type) {
        assertThat(ExternalFunctionName.parse("a.B.c(java.lang.String," + written + ")").parameterTypes()).containsExactly("java.lang.String", type);
    }

    @Test
    void a_character_that_cannot_be_seen_is_shown_by_its_code() {
        assertThatIllegalArgumentException().isThrownBy(() -> ExternalFunctionName.parse("java.lang.Math.\u202Emax(double)"))
                .withMessage("'java.lang.Math.\\u202Emax(double)' is not a Java function: '\\u202Emax' is not a name, which has letters from A to Z, "
                        + "digits and underscores, and no digit first");
        for (var notIgnored : List.of("\u00A0", "\u0085", "\u2028", "\u000B", "\u200B", "\u0000", "\u00E9", "\u0130")) {
            assertThatIllegalArgumentException().isThrownBy(() -> ExternalFunctionName.parse("java.lang.Math.max" + notIgnored + "(double)"));
        }
    }

    @Test
    void a_name_made_of_its_parts_is_checked_in_the_same_way() {
        assertThat(new ExternalFunctionName("a.B", "c", List.of("[I", "java.lang.Object[]")))
                .isEqualTo(ExternalFunctionName.parse("a.B.c(int[],java.lang.Object[])"));
        assertThatIllegalArgumentException().isThrownBy(() -> new ExternalFunctionName("B", "c", List.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> new ExternalFunctionName("a.B", "c();d", List.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> new ExternalFunctionName("a.B", "c", List.of("int,int")));
    }

    // ---- whatever is accepted ---------------------------------------------------------------------

    /** One place of an entry becomes any character: what still reads has only the characters of names, types and the entry's own marks. */
    @Property
    void an_accepted_entry_has_no_character_that_could_be_code(@ForAll @IntRange(max = 64) int at, @ForAll char character, @ForAll boolean replace) {
        var valid = "com.acme.Fraud$Rules.score(java.lang.Object[],double,[J,int)";
        int place = Math.min(at, valid.length() - 1);
        checkWhatIsAccepted(valid.substring(0, place) + character + valid.substring(replace ? place + 1 : place));
    }

    @Example
    void an_entry_with_any_ascii_character_in_any_place_has_no_character_that_could_be_code() {
        var valid = "a.B$C.d(int[],[J)";
        for (int place = 0; place <= valid.length(); place++) {
            for (char character = 0; character < 0x80; character++) {
                checkWhatIsAccepted(valid.substring(0, place) + character + valid.substring(place));
            }
        }
    }

    private static void checkWhatIsAccepted(String entry) {
        ExternalFunctionName name;
        try {
            name = ExternalFunctionName.parse(entry);
        } catch (IllegalArgumentException e) {
            assertThat(e.getMessage()).matches("[ -~]*");
            return;
        }
        assertThat(name.toString()).matches("[A-Za-z_][A-Za-z0-9_.$]*\\([a-zA-Z.,\\[\\]]*\\)");
        assertThat(ExternalFunctionName.parse(name.toString())).isEqualTo(name);
    }

    // ---- a setting --------------------------------------------------------------------------------

    private static List<String> all(String... entries) {
        return ExternalFunctionName.parseAll(Arrays.asList(entries)).stream().map(ExternalFunctionName::toString).toList();
    }

    @Test
    void a_setting_gives_its_entries_in_their_order() {
        assertThat(all("b.B.b(int, int)", "a.A.a()")).containsExactly("b.B.b(int,int)", "a.A.a()");
    }

    @Test
    void an_entry_split_at_the_commas_in_its_parentheses_is_joined() {
        assertThat(all("java.lang.Math.max(double", "double)", "a.B.c()", " d.E.f(int", " int", "int) "))
                .containsExactly("java.lang.Math.max(double,double)", "a.B.c()", "d.E.f(int,int,int)");
        assertThat(all("a.B.c(int,int),a.B.d(),\n a.B.e(int)")).containsExactly("a.B.c(int,int)", "a.B.d()", "a.B.e(int)");
    }

    @Test
    void a_setting_without_text_is_the_empty_list() {
        assertThat(all()).isEmpty();
        assertThat(all("")).isEmpty();
        assertThat(all(" \n", null)).isEmpty();
    }

    @Test
    void an_empty_entry_names_nothing() {
        assertThat(all("a.B.c()", "", "a.B.d(),")).containsExactly("a.B.c()", "a.B.d()");
    }

    @Test
    void an_entry_that_is_there_twice_counts_once() {
        assertThat(all("a.B.c(java.lang.Object[])", "a.B.c( [Ljava.lang.Object; )")).containsExactly("a.B.c(java.lang.Object[])");
    }

    @Test
    void every_bad_entry_of_a_setting_is_reported() {
        assertThatIllegalArgumentException().isThrownBy(() -> all("a.B.c(int", "a.B.ok(int)", "Math.max(double,double)", "a.B.c(Date)", "a.B.*"))
                .satisfies(e -> assertThat(e.getMessage().lines()).satisfiesExactly(
                        line -> assertThat(line).startsWith("'a.B.c(int' is not a Java function: "),
                        line -> assertThat(line).startsWith("'Math.max(double,double)' is not a Java function: "),
                        line -> assertThat(line).startsWith("'a.B.c(Date)' is not a Java function: "),
                        line -> assertThat(line).startsWith("'a.B.*' is not a Java function: ")));
    }
}
