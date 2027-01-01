/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
def builds = new File(basedir, 'build.log').text.split('Scanning for projects\\.\\.\\.').drop(1)
assert builds.length == 6

assert builds[0].contains('Functions of <externalFunctions> do not exist as listed:')
assert builds[0].contains('java.lang.Math.sqrt(int): java.lang.Math has no static method sqrt with exactly these parameter types')
assert builds[1].contains('add <execution><id>check-functions</id><goals><goal>check-functions</goal></goals></execution>')
assert builds[2].contains("The executions 'generate' and 'second' of praecepta-maven-plugin both write it.rules.PraeceptaFunctions")
assert builds[3].contains('Models may call no Java function: <externalFunctions> is empty')
assert builds[3].contains('java.lang.Math.max(double,double)') && builds[3].contains('add it to <externalFunctions>')
assert builds[4].contains('it.rules.PraeceptaFunctions calls the 2 Java functions of <externalFunctions>')
assert builds[4].contains('Tests run: 3, Failures: 0, Errors: 0, Skipped: 0')

// without the list: the class is gone without a clean build, and what used it does not compile
assert builds[5].contains('Deleted it.rules.PraeceptaFunctions, which an earlier build wrote')
assert builds[5].contains('its decision table is compiled alone')
assert builds[5].contains('COMPILATION ERROR') && builds[5].contains('PraeceptaFunctions')
assert !new File(basedir, 'target/generated-sources/praecepta/it/rules/PraeceptaFunctions.java').exists()
assert !new File(basedir, 'target/classes/it/rules/PraeceptaFunctions.class').exists()
