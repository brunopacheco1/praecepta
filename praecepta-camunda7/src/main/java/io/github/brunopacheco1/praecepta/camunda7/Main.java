/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;

/** The command: converts a file, writes the result and says what it changed. */
final class Main {

    /** Everything was converted. */
    static final int CONVERTED = 0;
    /** The file was written, but something in it was not converted. */
    static final int INCOMPLETE = 1;
    /** Nothing was written: wrong arguments, or a file that cannot be read or written. */
    static final int FAILED = 2;

    private static final String USAGE = """
            Converts a DMN file written for Camunda 7 into DMN that Praecepta reads.

            Usage: java -jar praecepta-camunda7-VERSION.jar [--overwrite] FILE [OUTPUT]

              FILE         the file to convert, which is only read
              OUTPUT       the file to write; standard output if there is none
              --overwrite  writes OUTPUT even if it exists, FILE itself included
              --help       prints this text

            The changes go to standard error, a line each. A line that starts with "NOT CONVERTED" needs you.
            Exit code: 0 if all of it was converted, 1 if it was written but a line says "NOT CONVERTED",
            2 if nothing was written.
            """;

    private Main() {
    }

    public static void main(String[] args) {
        System.exit(run(List.of(args), System.out, System.err));
    }

    static int run(List<String> args, PrintStream out, PrintStream err) {
        var files = new ArrayList<String>();
        boolean overwrite = false;
        for (var arg : args) {
            if (arg.equals("--help") || arg.equals("-h")) {
                out.print(USAGE);
                return CONVERTED;
            }
            if (arg.equals("--overwrite")) {
                overwrite = true;
            } else if (arg.startsWith("-")) {
                err.println("Unknown option " + arg + "; see --help");
                return FAILED;
            } else {
                files.add(arg);
            }
        }
        if (files.isEmpty() || files.size() > 2) {
            err.print(USAGE);
            return FAILED;
        }
        try {
            return convert(Path.of(files.getFirst()), files.size() == 1 ? null : Path.of(files.getLast()), overwrite, out, err);
        } catch (InvalidDecisionTableException | InvalidPathException e) {
            err.println(Changes.printable(files.getFirst() + ": " + e.getMessage()));
        } catch (FileAlreadyExistsException e) {
            err.println(e.getMessage() + " exists; give another file, or --overwrite to replace it");
        } catch (NoSuchFileException e) {
            err.println(e.getMessage() + ": no such file");
        } catch (IOException e) {
            err.println("Cannot convert " + files.getFirst() + ": " + e);
        }
        return FAILED;
    }

    private static int convert(Path file, @Nullable Path output, boolean overwrite, PrintStream out, PrintStream err)
            throws IOException {
        Camunda7Converter.Conversion conversion;
        try (var dmn = Files.newInputStream(file)) {
            conversion = Camunda7Converter.convert(dmn);
        }
        var converted = conversion.dmn().getBytes(StandardCharsets.UTF_8);
        if (output == null) {
            out.write(converted);
            out.flush();
        } else if (overwrite) {
            Files.write(output, converted);
        } else {
            Files.write(output, converted, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        }
        conversion.changes().forEach(err::println);
        return conversion.isComplete() ? CONVERTED : INCOMPLETE;
    }
}
