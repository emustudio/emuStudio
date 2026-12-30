/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Command line of an assembler.
 */
public final class AssemblerCommandLine {

    private AssemblerCommandLine() {
    }

    /**
     * Runs an assembler.
     *
     * @param name     name of the program, shown in the help
     * @param compiler assembler
     * @param args     command-line arguments
     * @return exit code; 0 if the compilation succeeded or nothing was compiled
     */
    public static int run(String name, AssemblerCompiler compiler, String... args) {
        List<Path> includePaths = new ArrayList<>(List.of(Path.of(".")));
        Path source = null;
        Path output = null;
        try {
            for (int i = 0; i < args.length && source == null; i++) {
                String option = args[i].toLowerCase(Locale.ENGLISH);
                boolean hasNext = i + 1 < args.length;
                if ((option.equals("--output") || option.equals("-o")) && hasNext) {
                    output = Path.of(args[++i]);
                } else if (option.equals("--help") || option.equals("-h")) {
                    printHelp(name);
                    return 0;
                } else if (option.equals("--version") || option.equals("-v")) {
                    System.out.println(compiler.getDescriptor().getVersion());
                    return 0;
                } else if (option.equals("--inc")) {
                    includePaths.clear();
                } else if (option.equals("-i") || option.equals("--inc=")) {
                    if (!hasNext) {
                        System.err.println("Error: expected include path after " + args[i]);
                        return 1;
                    }
                    includePaths.add(Path.of(args[++i]));
                } else if (option.startsWith("--inc=")) {
                    includePaths.add(Path.of(args[i].substring("--inc=".length())));
                } else if (option.startsWith("-i")) {
                    includePaths.add(Path.of(args[i].substring("-i".length())));
                } else if (hasNext) {
                    System.err.println("Error: unexpected argument after input file name: " + args[i + 1]);
                    return 1;
                } else {
                    source = Path.of(args[i]);
                }
            }
        } catch (InvalidPathException e) {
            System.err.println("Error: invalid path: " + e.getInput());
            return 1;
        }
        if (source == null) {
            System.err.println("Error: expected input file name");
            return 1;
        }
        if (output == null) {
            output = FileType.replaceExtension(source, compiler.getSourceFileTypes(), "hex");
        }

        // The most recent -I folder is searched first; the standard library is searched last, even after --inc.
        List<Path> searchFolders = new ArrayList<>(includePaths);
        Collections.reverse(searchFolders);
        standardLibrary().ifPresent(searchFolders::add);

        compiler.addCompilerListener(new CompilerListener() {
            @Override
            public void onMessage(CompilerMessage message) {
                System.err.println(message);
            }
        });
        return compiler.compile(source, output, searchFolders) ? 0 : 1;
    }

    /**
     * @return folder "stdlib" of the emuStudio installation; empty if the launcher did not set the property emustudio.home
     */
    static Optional<Path> standardLibrary() {
        return Optional.ofNullable(System.getProperty("emustudio.home")).map(home -> Path.of(home, "stdlib"));
    }

    private static void printHelp(String name) {
        System.out.println("Syntax: " + name + " [options] inputFile\nOptions:");
        System.out.println("\t--output, -o\tfile: name of the output file (default: inputFile with .hex extension)");
        System.out.println("\t\t\tThe extension selects the format: hex, bin, tap, tzx, prl or rsx");
        System.out.println("\t-Ipath, --inc=path\t: also search this directory for included files (can be repeated)");
        System.out.println("\t--inc\t\t: forget all directories so far, including the default current directory");
        System.out.println("\t\t\tbut not the standard library, which is searched last");
        System.out.println("\t--version, -v\t: print version");
        System.out.println("\t--help, -h\t: this help");
    }
}
