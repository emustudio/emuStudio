/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh;

import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.cpu.intel8080.api.CpuClockControl;
import net.emustudio.plugins.device.mits88tap.api.PaperTapeContext;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;

/**
 * SIMH emulator's pseudo device.
 */
@SuppressWarnings("unused")
public class DeviceImpl extends AbstractPlugin implements Device {
    private final PseudoContext context = new PseudoContext();
    private Context8080 cpu;

    public DeviceImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        ContextPool contextPool = applicationApi.getContextPool();

        Context8080 cpu = contextPool.get(pluginID, Context8080.class);
        CpuClockControl clockControl = contextPool.get(pluginID, CpuClockControl.class);
        ByteMemoryContext mem = contextPool.get(pluginID, ByteMemoryContext.class);
        PaperTapeContext paperTape = contextPool.get(pluginID, PaperTapeContext.class);

        context.setMemory(mem);
        context.setCpu(cpu);
        context.setCpuClockControl(clockControl);
        context.setPaperTape(paperTape);

        // attach IO port
        if (!cpu.attachDevice(0xFE, context)) {
            throw new PluginInitializationException(
                    "SIMH device cannot be attached to CPU (maybe there is a hardware conflict?)"
            );
        }
        this.cpu = cpu;
        reset();
    }

    @Override
    public void destroy() {
        if (cpu != null) {
            cpu.detachDevice(0xFE);
            cpu = null;
        }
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
