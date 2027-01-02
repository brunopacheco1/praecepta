/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.quarkus4.deployment;

import java.util.List;
import java.util.Set;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import io.github.brunopacheco1.praecepta.quarkus4.deployment.DeclaredTables.Compiled;
import io.github.brunopacheco1.praecepta.quarkus4.deployment.PraeceptaTablesBuildItem.Table;

/** Which of the tables declared from one file can be loaded together. */
class DeclaredTablesOfOneFileTest {

    /** A decision whose DMN has others with it, as one that requires them, cannot be loaded beside one of them. */
    @Test
    void a_table_that_shares_a_decision_with_another_of_its_file_is_named() {
        var one = new Compiled("one", new Table("a.dmn", new byte[] {1}), Set.of("B"), List.of());
        var whole = new Compiled("whole", new Table("a.dmn", new byte[] {2}), Set.of("A", "B", "C"), List.of());
        var other = new Compiled("other", new Table("b.dmn", new byte[] {3}), Set.of("B"), List.of());

        Assertions.assertThat(DeclaredTables.distinct(List.of(one, whole, other))).containsExactly(one, other);
        Assertions.assertThat(DeclaredTables.notLoaded(one, Set.of("B"))).isEmpty();
        Assertions.assertThat(DeclaredTables.notLoaded(whole, Set.of("B"))).hasValue("whole: not loaded, as another table declared from a.dmn has "
                + "one of its decisions: A, C. To load all the decisions of the file, name it in quarkus.praecepta.locations instead");
    }
}
