/*
 * SPDX-FileCopyrightText: Bruno Pacheco
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.github.brunopacheco1.praecepta.camunda7;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import io.github.brunopacheco1.praecepta.engine.exceptions.InvalidDecisionTableException;

/** The command: converts a file, writes the result and says what it changed. */
final class Main {

    /** The file was written, and everything in it converted. */
    static final int CONVERTED = 0;
    /** Nothing was written: wrong arguments, or a file that cannot be read, converted or written. */
    static final int FAILED = 2;
    /** The file was written, but something in it was not converted. Not 1, with which Java itself ends when it cannot run. */
    static final int INCOMPLETE = 3;

    private static final String USAGE = """
            Converts a DMN file written for Camunda 7 into DMN that Praecepta reads.

            Usage: java -p DIRECTORY -m io.github.brunopacheco1.praecepta.camunda7 [--overwrite] FILE [OUTPUT]

              DIRECTORY    where the jars of praecepta-camunda7 and praecepta-engine are
              FILE         the file to convert, which is only read
              OUTPUT       the file to write, with its directories; standard output if there is none
              --overwrite  writes OUTPUT even if it exists, FILE itself included
              --help       prints this text

            The changes go to standard error, a line each. A line that starts with "NOT CONVERTED" needs you.
            Exit code: 0 if all of it was converted, 3 if it was written but a line says "NOT CONVERTED",
            2 if nothing was written: OUTPUT is then as it was.
            """;

    private Main() {
    }

    @SuppressWarnings("java:S106") // what a command writes is for who runs it, not for a log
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
        } catch (InvalidDecisionTableException e) {
            err.println(Changes.printable(files.getFirst() + ": " + e.getMessage()));
        } catch (NoSuchFileException e) {
            err.println(e.getMessage() + ": no such file");
        } catch (IOException | RuntimeException | VirtualMachineError e) { // the last for a file too large for the memory there is
            err.println(Changes.printable("Cannot convert " + files.getFirst() + ": " + e));
        }
        return FAILED;
    }

    private static int convert(Path file, @Nullable Path output, boolean overwrite, PrintStream out, PrintStream err)
            throws IOException {
        if (output != null && Files.exists(output, LinkOption.NOFOLLOW_LINKS) && !(overwrite && Files.isRegularFile(output))) {
            err.println(output + (overwrite ? " is no file to replace" : " exists; give another file, or --overwrite to replace it"));
            return FAILED;
        }
        Camunda7Converter.Conversion conversion;
        try (var dmn = Files.newInputStream(file)) {
            conversion = Camunda7Converter.convert(dmn);
        }
        var converted = conversion.dmn().getBytes(StandardCharsets.UTF_8);
        if (output == null) {
            out.write(converted);
            if (out.checkError()) { // which is all a PrintStream says of an error
                throw new IOException("standard output does not take it");
            }
        } else {
            write(converted, output, overwrite);
        }
        conversion.changes().forEach(err::println);
        return conversion.isComplete() ? CONVERTED : INCOMPLETE;
    }

    /** Writes a file beside the one wanted, then gives it its name, so that an error leaves what was there. */
    private static void write(byte[] converted, Path output, boolean overwrite) throws IOException {
        boolean replaces = Files.exists(output);
        // the file a link leads to, not the link
        var target = replaces ? output.toRealPath() : output.toAbsolutePath();
        Files.createDirectories(target.getParent());
        // a temporary file is its owner's alone, as the one replaced may be, until it has that one's permissions
        var written = replaces ? Files.createTempFile(target.getParent(), ".praecepta-", ".tmp")
                : target.resolveSibling(".praecepta-" + UUID.randomUUID() + ".tmp");
        try {
            Files.write(written, converted);
            var permissions = Files.getFileAttributeView(target, PosixFileAttributeView.class); // null where the file system has none
            if (replaces && permissions != null) {
                Files.setPosixFilePermissions(written, permissions.readAttributes().permissions());
            }
            if (overwrite) {
                Files.move(written, target, StandardCopyOption.ATOMIC_MOVE);
            } else {
                Files.move(written, target);
            }
        } finally {
            Files.deleteIfExists(written);
        }
    }
}
