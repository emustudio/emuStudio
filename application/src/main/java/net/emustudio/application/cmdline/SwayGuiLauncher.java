/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

final class SwayGuiLauncher {
    private static final String NON_REPARENTING = "_JAVA_AWT_WM_NONREPARENTING";

    private SwayGuiLauncher() {
    }

    static OptionalInt relaunchIfNeeded(List<String> arguments) throws IOException {
        String launcher = System.getProperty("jpackage.app-path");
        if (launcher == null || !"Linux".equals(System.getProperty("os.name"))
                || System.getenv("SWAYSOCK") == null || System.getenv("DISPLAY") == null
                || System.getenv(NON_REPARENTING) != null) {
            return OptionalInt.empty();
        }

        // XWayland's AWT decides how to process resize events from the native environment.
        // Re-run the packaged launcher with the setting before it creates any Swing windows.
        List<String> command = new ArrayList<>();
        command.add(launcher);
        command.addAll(arguments);
        ProcessBuilder builder = new ProcessBuilder(command).inheritIO();
        // Start a fresh jpackage invocation so it reads the launcher configuration again.
        builder.environment().remove("_JPACKAGE_LAUNCHER");
        builder.environment().put(NON_REPARENTING, "1");
        Process child = builder.start();
        Runtime.getRuntime().addShutdownHook(new Thread(child::destroy, "Stop emuStudio GUI"));
        return OptionalInt.of(child.onExit().join().exitValue());
    }
}
