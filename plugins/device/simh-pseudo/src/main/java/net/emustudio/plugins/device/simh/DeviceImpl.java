/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88tap.api.PaperTapeContext;
import net.emustudio.plugins.device.simh.commands.StartTimerInterrupts;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;

/**
 * SIMH emulator's pseudo device. It has no window.
 */
public class DeviceImpl extends AbstractPlugin implements Device {
    static final int PORT = 0xFE;

    private final PseudoContext context = new PseudoContext();
    private Context8080 cpu;

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        ContextPool contextPool = applicationApi.getContextPool();
        Context8080 cpu = contextPool.getOrThrow(Context8080.class);
        ByteMemoryContext memory = contextPool.getOrThrow(ByteMemoryContext.class);

        context.setMemory(memory);
        context.setCpu(cpu);
        context.setPaperTape(contextPool.get(PaperTapeContext.class).orElse(null));
        if (!cpu.attachDevice(PORT, context)) {
            throw new PluginInitializationException(
                    "SIMH pseudo device cannot be attached to the CPU port 0xFE, another device uses it"
            );
        }
        this.cpu = cpu;
        reset();
    }

    @Override
    public void destroy() {
        if (cpu != null) {
            StartTimerInterrupts.INS.reset(context);
            cpu.detachDevice(PORT);
            cpu = null;
        }
    }

    @Override
    public void showGUI() {
    }

    @Override
    public boolean isGuiSupported() {
        return false;
    }

    @Override
    public void reset() {
        context.reset();
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }
}
