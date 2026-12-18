/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.tck;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import io.github.brunopacheco1.praecepta.tck.TckSuite.Check;

/** The copy of the kit the module's tests run (src/test/resources/tck): every test file of compliance levels 2 and 3. */
final class VendoredKit {

    /** The dmn-tck/tck commit the files were copied from. */
    static final String TCK_COMMIT = "83608b156ec261462f55d9826ea11bc44f3d9c7d";

    private VendoredKit() {
    }

    static Path root() {
        try {
            return Path.of(VendoredKit.class.getResource("/tck").toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Every result node, by TCK test case directory ({@code compliance-level-2/0004-simpletable-U}), in name order. */
    static Map<String, List<Check>> load() {
        return TckSuite.load(root());
    }
}
