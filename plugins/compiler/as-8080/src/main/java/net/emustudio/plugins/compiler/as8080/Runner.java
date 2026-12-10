/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.compiler.CompileException;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public class Runner {

    public static void main(String... args) {
        System.exit(run(args));
    }

    static int run(String[] args) {
        List<Path> includePaths = new ArrayList<>(List.of(Path.of(".")));
        List<String> compilerArgs = new ArrayList<>();
        try {
            for (int index = 0; index < args.length; index++) {
                String arg = args[index];
                if ("--inc".equals(arg)) {
                    includePaths.clear();
                } else if ("-I".equals(arg) || "-i".equals(arg) || "--inc=".equals(arg)) {
                    if (index + 1 == args.length) {
                        System.err.println("Error: expected include path after " + arg);
                        return 1;
                    }
                    includePaths.add(Path.of(args[++index]));
                } else if (arg.startsWith("--inc=")) {
                    includePaths.add(Path.of(arg.substring(6)));
                } else if (arg.startsWith("-I") || arg.startsWith("-i")) {
                    includePaths.add(Path.of(arg.substring(2)));
                } else {
                    compilerArgs.add(arg);
                    if (("-o".equalsIgnoreCase(arg) || "--output".equalsIgnoreCase(arg)) && index + 1 < args.length) {
                        compilerArgs.add(args[++index]);
                    }
                }
            }
        } catch (InvalidPathException e) {
            System.err.println("Error: invalid include path: " + e.getInput());
            return 1;
        }
        Assembler8080 assembler = new Assembler8080(0L, ApplicationApi.UNAVAILABLE, PluginSettings.UNAVAILABLE);
        assembler.setIncludePaths(includePaths);
        String outputFile = null;
        int i = 0;
        for (; i < compilerArgs.size(); i++) {
            String arg = compilerArgs.get(i).toLowerCase(Locale.ROOT);
            if ((arg.equals("--output") || arg.equals("-o")) && i + 1 < compilerArgs.size()) {
                outputFile = compilerArgs.get(++i);
            } else if (arg.equals("--help") || arg.equals("-h")) {
                System.out.println("Syntax: java -jar as-8080.jar [-o outputFile] inputFile\nOptions:\n" +
                        "\t--output, -o\tfile: name of the output file\n" +
                        "\t--version, -v\t: print version\n" +
                        "\t--help, -h\t: this help");
                return 0;
            } else if (arg.equals("--version") || arg.equals("-v")) {
                System.out.println(assembler.getPluginDescriptor().version());
                return 0;
            } else {
                break;
            }
        }
        if (i >= compilerArgs.size()) {
            System.err.println("Error: expected input file name");
            return 1;
        }
        assembler.addCompilerListener(message -> System.err.println(message.getFormattedMessage()));
        try {
            assembler.compile(Path.of(compilerArgs.get(i)), Optional.ofNullable(outputFile).map(Path::of));
            return 0;
        } catch (CompileException failure) {
            return 1;
        }
    }
}
