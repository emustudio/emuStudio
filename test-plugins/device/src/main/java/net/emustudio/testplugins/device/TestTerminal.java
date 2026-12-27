/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.testplugins.device;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.ui.TextArea;
import net.emustudio.emulib.ui.Window;
import net.emustudio.testplugins.cpu.TestCpuContext;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.UncheckedIOException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * Terminal on a port of the test CPU. In automation, it uses the console instead of its window.
 */
public class TestTerminal extends AbstractPlugin implements Device {
    private final BlockingQueue<Byte> keys = new ArrayBlockingQueue<>(1024);
    private final Thread consoleReader = new Thread(this::readConsole, "terminal-input");
    private final Port port = new Port();
    private final boolean automation;
    private Window window;
    private volatile TextArea text;

    public TestTerminal(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        this.automation = applicationApi.getRunMode().isAutomation();
        consoleReader.setDaemon(true);
        applicationApi.getContextPool().register(DeviceContext.class, port);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        TestCpuContext cpu = applicationApi.getContextPool().getOrThrow(TestCpuContext.class);
        cpu.attachDevice(settings.getInt("port").orElse(16), port);
        if (automation) {
            consoleReader.start();
        }
    }

    @Override
    public void reset() {
        if (!automation) {      // the console can be read only once
            keys.clear();
        }
    }

    @Override
    public void destroy() {
        consoleReader.interrupt();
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
            text = window.textArea().editable(false).grow();
            window.row().textField("Input").onEnter(this::send);
        }
        window.show();
    }

    private void send(String line) {
        for (char c : line.toCharArray()) {
            keys.offer((byte) c);
        }
    }

    private void readConsole() {
        try {
            InputStream input = applicationApi.getConsole().in();
            for (int key = input.read(); key != -1; key = input.read()) {
                keys.put((byte) key);
            }
        } catch (InterruptedException | InterruptedIOException e) {
            // the computer is closing
        } catch (IOException e) {
            applicationApi.getDialogs().showError("Cannot read the console: " + e.getMessage(), "Terminal");
        }
    }

    private final class Port implements DeviceContext<Byte> {
        @Override
        public Class<Byte> getDataType() {
            return Byte.class;
        }

        @Override
        public boolean canRead() {
            return true;
        }

        @Override
        public boolean canWrite() {
            return true;
        }

        @Override
        public Byte read(int address) {
            Byte key = keys.poll();
            return key == null ? 0 : key;
        }

        @Override
        public void write(int address, Byte value) {
            if (automation) {
                try {
                    applicationApi.getConsole().out().write(value);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            } else if (text != null) {
                text.append(String.valueOf((char) (value & 0x7F)));
            }
        }
    }
}
