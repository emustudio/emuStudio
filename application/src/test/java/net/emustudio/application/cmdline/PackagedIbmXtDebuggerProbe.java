/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.ApplicationApiImpl;
import net.emustudio.application.gui.framework.DialogsNoGui;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.virtualcomputer.ContextPoolImpl;
import net.emustudio.emulib.plugin.cpu.CPU;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Exercises the installed debugger in a headless JVM.
 */
public class PackagedIbmXtDebuggerProbe {
    public static void main(String[] args) throws Exception {
        Path installation = Path.of(args[0]);
        ConfigFiles.setBasePaths(installation, installation);
        for (String model : List.of("8088", "8086")) {
            try (ComputerConfig config = ComputerConfig.loadForAutomation(installation.resolve("config/IBMPCXT5160.toml"))) {
                config.getCPU().orElseThrow().getPluginSettings().set("model", model);
                config.getDevices().stream().filter(device -> device.getPluginName().equals("ibm-xt-board"))
                        .findFirst().orElseThrow().getPluginSettings().set("firmwareFileName", args[1]);
                config.getDevices().stream().filter(device -> device.getPluginName().equals("pc-floppy"))
                        .findFirst().orElseThrow().getPluginSettings().set("imageFileName", args[2]);
                checkDebugger(config, model);
            }
        }
    }

    private static void checkDebugger(ComputerConfig config, String model) throws Exception {
        var contexts = new ContextPoolImpl(Utils.EMUSTUDIO_ID);
        var api = new ApplicationApiImpl(contexts, new DialogsNoGui(), null);
        try (var computer = Utils.loadComputer(new AppSettings(Config.inMemory(), false), config, api, contexts);
             var execution = Utils.startEmulation(computer, contexts, api)) {
            var debugger = execution.getDebugger().orElseThrow();
            assert execution.getInstructionLocation() == 0xffff0 : model + " reset vector";
            execution.step().get(5, TimeUnit.SECONDS);
            assert execution.getInstructionLocation() == 0xfe000 : model + " ROM entry";

            int disketteHandler = 0xfe0dc; // FE00:00DC, the IRQ6 handler in smoke-rom.asm.
            debugger.setBreakpoint(disketteHandler, true);
            execution.start().get(5, TimeUnit.SECONDS);
            var interruptStop = execution.runCompletion().get(5, TimeUnit.SECONDS);
            assert interruptStop == CPU.RunState.STATE_STOPPED_BREAK : model + " IRQ6 stop state: " + interruptStop;
            assert execution.getInstructionLocation() == disketteHandler : model + " floppy interrupt";
            execution.step().get(5, TimeUnit.SECONDS);
            assert execution.getInstructionLocation() == disketteHandler + 1 : model + " step past breakpoint";

            debugger.setBreakpoint(disketteHandler, false);
            debugger.setBreakpoint(0x7c00, true);
            execution.start().get(5, TimeUnit.SECONDS);
            var bootStop = execution.runCompletion().get(5, TimeUnit.SECONDS);
            assert bootStop == CPU.RunState.STATE_STOPPED_BREAK : model + " boot stop state: " + bootStop;
            assert execution.getInstructionLocation() == 0x7c00 : model + " boot sector in RAM";
        }
    }
}
