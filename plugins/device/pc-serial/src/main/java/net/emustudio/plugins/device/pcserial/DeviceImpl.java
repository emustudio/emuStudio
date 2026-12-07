/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcserial;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.ibmxt.api.XtExpansionContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;

import javax.swing.JFrame;
import java.io.IOException;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import java.util.function.IntPredicate;
import java.util.function.IntSupplier;

public final class DeviceImpl extends AbstractPlugin implements Device {
    enum Port {
        COM1(0x3f8, 4), COM2(0x2f8, 3);

        private final int base;
        private final int irq;

        Port(int base, int irq) {
            this.base = base;
            this.irq = irq;
        }
    }

    enum Mode { TERMINAL, FILES, LOOPBACK }

    private volatile Uart8250 uart;
    private volatile Mode mode;
    private XtExpansionContext.Attachment attachment;
    private RawSerialFiles files;
    private SettingsDialog dialog;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        api.getContextPool().register(id, new DeviceContext<Byte, Byte>() {
            @Override
            public String getName() {
                return portTitle();
            }

            @Override
            public Byte readData(int address) {
                return 0;
            }

            @Override
            public void writeData(int address, Byte data) {
                Uart8250 active = uart;
                if (active != null && mode == Mode.TERMINAL) active.offerInput(data);
            }

            @Override
            public Class<Byte> getReadType() {
                return Byte.class;
            }

            @Override
            public Class<Byte> getWriteType() {
                return Byte.class;
            }
        }, DeviceContext.class);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        if (!settings.getBoolean("enabled").orElse(true)) return;
        try {
            Port port = Port.valueOf(settings.getString("port").orElse(Port.COM1.name()));
            mode = Mode.valueOf(settings.getString("mode").orElse(Mode.TERMINAL.name()));
            var pool = applicationApi.getContextPool();
            var expansion = pool.get(pluginID, XtExpansionContext.class);
            var pic = pool.get(pluginID, PicContext.class);
            IntPredicate output;
            IntSupplier input = () -> -1;
            BooleanSupplier connected = () -> true;
            switch (mode) {
                case FILES:
                    files = new RawSerialFiles(path("inputFileName"), path("outputFileName"), port.name());
                    output = files::write;
                    input = files::read;
                    RawSerialFiles activeFiles = files;
                    connected = () -> activeFiles.failure() == null;
                    break;
                case LOOPBACK:
                    output = data -> {
                        Uart8250 active = uart;
                        if (active != null) active.offerInput(data);
                        return true;
                    };
                    break;
                default:
                    var terminal = pool.getDevice(pluginID, Byte.class, Byte.class);
                    output = data -> {
                        terminal.writeData(0, (byte) data);
                        return true;
                    };
            }
            uart = new Uart8250(() -> pic.raise(port.irq), output, input, connected);
            attachment = expansion.attach(port.base, 8, uart);
        } catch (IOException | RuntimeException | PluginInitializationException error) {
            destroy();
            throw new PluginInitializationException(portTitle() + ": " + error.getMessage(), error);
        }
    }

    private Path path(String key) {
        String value = settings.getString(key).orElse("").trim();
        return value.isEmpty() ? null : Path.of(value);
    }

    private String portTitle() {
        return "PC Serial Port (" + settings.getString("port").orElse(Port.COM1.name()) + ")";
    }

    @Override
    public void reset() {
        if (uart != null) uart.reset();
        if (files != null) files.reset();
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isShowSettingsSupported() {
        return !settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!isShowSettingsSupported()) return;
        if (dialog == null || !dialog.isDisplayable()) {
            dialog = new SettingsDialog(parent, applicationApi.getGUI(), applicationApi.getDialogs(), settings,
                    files == null ? null : files.failure());
        }
        dialog.setVisible(true);
    }

    @Override
    public void destroy() {
        if (attachment != null) {
            attachment.close();
            attachment = null;
        }
        uart = null;
        if (files != null) {
            files.close();
            files = null;
        }
        if (dialog != null) {
            dialog.dispose();
            dialog = null;
        }
    }
}
