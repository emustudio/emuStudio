/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
