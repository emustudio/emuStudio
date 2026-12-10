/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.brainduck;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.compiler.CompileException;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;

public class Runner {

    public static void main(String... args) {
        System.exit(run(args));
    }

    static int run(String[] args) {
        CompilerBrainduck compiler = new CompilerBrainduck(0L, ApplicationApi.UNAVAILABLE, PluginSettings.UNAVAILABLE);
        String outputFile = null;
        int i = 0;
        for (; i < args.length; i++) {
            String arg = args[i].toLowerCase(Locale.ROOT);
            if ((arg.equals("--output") || arg.equals("-o")) && i + 1 < args.length) {
                outputFile = args[++i];
            } else if (arg.equals("--help") || arg.equals("-h")) {
                System.out.println("Syntax: java -jar brainc-brainduck.jar [-o outputFile] inputFile\nOptions:\n" +
                        "\t--output, -o\tfile: name of the output file\n" +
                        "\t--version, -v\t: print version\n" +
                        "\t--help, -h\t: this help");
                return 0;
            } else if (arg.equals("--version") || arg.equals("-v")) {
                System.out.println(compiler.getPluginDescriptor().version());
                return 0;
            } else {
                break;
            }
        }
        if (i >= args.length) {
            System.err.println("Error: expected input file name");
            return 1;
        }
        compiler.addCompilerListener(message -> System.err.println(message.getFormattedMessage()));
        try {
            compiler.compile(Path.of(args[i]), Optional.ofNullable(outputFile).map(Path::of));
            return 0;
        } catch (CompileException failure) {
            return 1;
        }
    }
}
