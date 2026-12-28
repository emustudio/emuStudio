/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080;

import net.emustudio.plugins.compiler.asm.AssemblerCommandLine;
import net.emustudio.plugins.compiler.asm.CommandLineApplication;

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
        return AssemblerCommandLine.run("as-8080", new Assembler8080(0L, new CommandLineApplication(), CommandLineApplication.NO_SETTINGS), args);
    }
}
