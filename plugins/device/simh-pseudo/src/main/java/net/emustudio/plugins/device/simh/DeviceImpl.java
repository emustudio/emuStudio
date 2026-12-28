/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.device.simh;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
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
