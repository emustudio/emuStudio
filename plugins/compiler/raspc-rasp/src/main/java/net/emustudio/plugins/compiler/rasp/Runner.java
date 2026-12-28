/* SPDX-FileCopyrightText: 2016-2017 Michal Šipoš
   SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.rasp;

import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;

import java.nio.file.Path;

/**
 * Command-line compiler.
 */
public class Runner {

    public static void main(String... args) {
        System.exit(run(args));
    }

    /**
     * Runs the compiler.
     *
     * @param args command-line arguments
     * @return exit code; 0 if the compilation succeeded or nothing was compiled
     */
    static int run(String... args) {
        Path output = null;

        int i;
        for (i = 0; i < args.length; i++) {
            String arg = args[i].toLowerCase();
            if ((arg.equals("--output") || arg.equals("-o")) && ((i + 1) < args.length)) {
                output = Path.of(args[++i]);
            } else if (arg.equals("--help") || arg.equals("-h")) {
                printHelp();
                return 0;
            } else if (arg.equals("--version") || arg.equals("-v")) {
                System.out.println(createCompiler().getDescriptor().getVersion());
                return 0;
            } else {
                break;
            }
        }
        if (i >= args.length) {
            System.err.println("Error: expected input file name");
            return 1;
        }
        if (i + 1 < args.length) {
            System.err.println("Error: unexpected argument after input file name: " + args[i + 1]);
            return 1;
        }
        CompilerRASP compiler = createCompiler();
        Path source = Path.of(args[i]);
        if (output == null) {
            output = FileType.replaceExtension(source, compiler.getSourceFileTypes(), "brasp");
        }

        compiler.addCompilerListener(new CompilerListener() {
            @Override
            public void onMessage(CompilerMessage message) {
                System.err.println(message);
            }
        });
        return compiler.compile(source, output) ? 0 : 1;
    }

    private static CompilerRASP createCompiler() {
        return new CompilerRASP(0L, new CommandLineApplication(), CommandLineApplication.NO_SETTINGS);
    }

    private static void printHelp() {
        System.out.println("Syntax: raspc-rasp [-o outputFile] inputFile\nOptions:");
        System.out.println("\t--output, -o\tfile: name of the output file (default: inputFile with .brasp extension)");
        System.out.println("\t--version, -v\t: print version");
        System.out.println("\t--help, -h\t: this help");
    }
}
