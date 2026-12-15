/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.framework.DialogsNoGui;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.virtualcomputer.ContextPoolImpl;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/** Proves that explicit loading follows the packaged Spectrum compiler's configured memory route. */
public class PackagedSpectrumLoadProbe {
    public static void main(String[] args) throws Exception {
        Path installation = Path.of(args[0]);
        ConfigFiles.setBasePaths(installation, installation);
        try (ComputerConfig config = ComputerConfig.loadForAutomation(Path.of(args[3]))) {
            var busSettings = config.getDevices().stream().filter(device -> device.getPluginName().equals("zxspectrum-bus"))
                    .findFirst().orElseThrow().getPluginSettings();
            busSettings.set("rom0FileName", args[1]);
            busSettings.set("rom1FileName", args[1]);
            ContextPoolImpl contexts = new ContextPoolImpl(Utils.EMUSTUDIO_ID);
            try (VirtualComputer computer = Utils.loadComputer(new AppSettings(Config.inMemory(), true), config,
                    new DialogsNoGui(), contexts, null)) {
                ClassLoader cpuLoader = computer.getCPU().orElseThrow().getClass().getClassLoader();
                Class<? extends Context> contextType = cpuLoader
                        .loadClass("net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80").asSubclass(Context.class);
                Context cpu = contexts.get(Utils.EMUSTUDIO_ID, contextType);
                int clock = (int) contextType.getMethod("getCPUFrequency").invoke(cpu);
                assert clock == 3600 : "Expected the configured CPU clock of 3600 kHz, got " + clock;
                verifyLoadThroughTheSelectedPage(computer, Path.of(args[2]));
            }
        }
    }

    private static void verifyLoadThroughTheSelectedPage(VirtualComputer computer, Path source) throws Exception {
        EmulationController execution = computer.getExecution().orElseThrow();
        MemoryContext<?> addressView = computer.getInspectionMemory().orElseThrow();
        VirtualComputer.PublishedProgram program = computer.compileAsync(source, Optional.empty(), message -> {})
                .join().orElseThrow();
        assert program.isLoadable() : "The Spectrum memory accepts the Z80 build";
        int programAddress = 0xc000;
        Byte[] empty = {0, 0};
        selectPage(execution, 0x10);
        assert Arrays.equals(empty, addressView.read(programAddress, 2)) : "Page 7 starts empty";

        List<List<Integer>> changes = new ArrayList<>();
        MemoryContext.MemoryListener listener = new MemoryContext.MemoryListener() {
            @Override
            public void memoryContentChanged(int from, int to) {
                changes.add(List.of(from, to));
            }

            @Override
            public void memorySizeChanged() { }
        };
        addressView.addMemoryListener(listener);
        try {
            computer.loadProgram(program, null).get(5, TimeUnit.SECONDS);
        } finally {
            addressView.removeMemoryListener(listener);
        }

        assert changes.equals(List.of(List.of(programAddress, programAddress + 1))) : "Load notifications: " + changes;
        assert execution.getInstructionLocation() == programAddress : "Expected CPU at the loaded entry";
        Byte[] expected = {(byte) 0xa5, 0x5a};
        assert Arrays.equals(expected, addressView.read(programAddress, 2)) : "Expected bytes in page 7";

        // Compare both the default page and the backing address that a direct write would hit.
        selectPage(execution, 0x20);
        assert Arrays.equals(empty, addressView.read(programAddress, 2)) : "Default page 0 remains empty";
        selectPage(execution, 0x30);
        assert Arrays.equals(empty, addressView.read(programAddress, 2)) : "Page 3 remains empty";
    }

    private static void selectPage(EmulationController execution, int routine) throws Exception {
        execution.resetCpu(routine).get(5, TimeUnit.SECONDS);
        execution.step().get(5, TimeUnit.SECONDS); // LD BC,7FFDh
        execution.step().get(5, TimeUnit.SECONDS); // LD A,page
        execution.step().get(5, TimeUnit.SECONDS); // OUT (C),A
    }
}
