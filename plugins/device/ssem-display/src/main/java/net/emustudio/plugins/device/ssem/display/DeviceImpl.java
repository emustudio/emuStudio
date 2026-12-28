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
package net.emustudio.plugins.device.ssem.display;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.ui.Window;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * CRT display of the SSEM. It shows the memory.
 * <p>
 * In automation without a graphical interface, it writes the picture to the standard output each time the computer
 * stops after running.
 */
@ThreadSafe
public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    private final AtomicBoolean running = new AtomicBoolean();
    private volatile Crt crt;
    private Window window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        MemoryContext<Byte> memory = applicationApi.getContextPool().getOrThrow(MemoryContext.class);
        Crt newCrt = new Crt(memory);
        memory.addMemoryListener(newCrt::memoryChanged);
        crt = newCrt;

        if (applicationApi.getRunMode() == RunMode.CLI_AUTO) {
            applicationApi.getMachineControl().addRunStateListener(this::printWhenStopped);
        }
    }

    private void printWhenStopped(CPU.RunState state) {
        if (state == CPU.RunState.STATE_RUNNING) {
            running.set(true);
        } else if (running.getAndSet(false)) {
            try {
                applicationApi.getConsole().out().write(crt.toText().getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                LOGGER.error("Cannot write the picture of the CRT", e);
            }
        }
    }

    @Override
    public void reset() {
        Crt current = crt;
        if (current != null) {
            current.redraw();
        }
    }

    @Override
    public void destroy() {
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return true;
    }

    @Override
    public void showGUI() {
        if (window == null) {
            window = applicationApi.getGUI().window(getDescriptor().getTitle());
            crt.attach(window.textScreen(Crt.COLUMNS, Crt.ROWS).grow());
        }
        window.show();
    }
}
