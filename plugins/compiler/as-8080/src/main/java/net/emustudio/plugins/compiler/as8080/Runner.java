/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080;

import net.emustudio.emulib.plugin.compiler.AbstractCompiler;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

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
        return AbstractCompiler.runCommandLine("as-8080", compilerArgs.toArray(String[]::new),
                (id, api, settings) -> {
                    Assembler8080 assembler = new Assembler8080(id, api, settings);
                    assembler.setIncludePaths(includePaths);
                    return assembler;
                });
    }
}
