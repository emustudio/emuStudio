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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

public final class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);
    private volatile Uart8250 uart;
    private volatile Mode mode;
    private XtExpansionContext.Attachment attachment;
    private byte[] input = new byte[0];
    private int inputPosition;
    private OutputStream output;
    private volatile IOException outputFailure;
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
        try {
            Port port = Port.valueOf(settings.getString("port").orElse(Port.COM1.name()));
            mode = Mode.valueOf(settings.getString("mode").orElse(Mode.TERMINAL.name()));
            var pool = applicationApi.getContextPool();
            var expansion = pool.get(pluginID, XtExpansionContext.class);
            var pic = pool.get(pluginID, PicContext.class);
            IntConsumer transmit;
            IntSupplier receive = () -> -1;
            switch (mode) {
                case FILES:
                    Path in = path("inputFileName"), out = path("outputFileName");
                    if (in != null && !Files.isRegularFile(in)) {
                        throw new IOException("Input is not a regular file: " + in);
                    }
                    if (out != null && Files.exists(out, LinkOption.NOFOLLOW_LINKS)) {
                        if (!Files.isRegularFile(out)) throw new IOException("Output is not a regular file: " + out);
                        if (in != null && Files.isSameFile(in, out)) {
                            throw new IOException("Serial input and output must use different files");
                        }
                    }
                    input = in == null ? new byte[0] : Files.readAllBytes(in);
                    output = out == null ? OutputStream.nullOutputStream() : Files.newOutputStream(out);
                    transmit = this::writeOutput;
                    receive = () -> inputPosition < input.length ? input[inputPosition++] & 0xff : -1;
                    break;
                case LOOPBACK:
                    transmit = data -> uart.offerInput(data);
                    break;
                default:
                    var terminal = pool.getDevice(pluginID, Byte.class, Byte.class);
                    transmit = data -> terminal.writeData(0, (byte) data);
            }
            uart = new Uart8250(() -> pic.raise(port.irq), transmit, receive, () -> outputFailure == null);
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

    private void writeOutput(int data) {
        if (outputFailure != null) return;
        try {
            output.write(data);
        } catch (IOException error) {
            // The carrier drops and the transmitter keeps clocking.
            outputFailure = error;
            LOGGER.error("{}: cannot write serial output", portTitle(), error);
        }
    }

    private String portTitle() {
        return "PC Serial Port (" + settings.getString("port").orElse(Port.COM1.name()) + ")";
    }

    @Override
    public void reset() {
        if (uart != null) uart.reset();
        inputPosition = 0;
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
                    outputFailure);
        }
        dialog.setVisible(true);
    }

    @Override
    public void destroy() {
        if (attachment != null) {
            attachment.close();
            attachment = null;
        }
        if (output != null) {
            try {
                output.close();
            } catch (IOException error) {
                LOGGER.error("{}: cannot close serial output", portTitle(), error);
            }
            output = null;
        }
        if (dialog != null) {
            dialog.dispose();
            dialog = null;
        }
    }

    enum Port {
        COM1(0x3f8, 4), COM2(0x2f8, 3);

        private final int base;
        private final int irq;

        Port(int base, int irq) {
            this.base = base;
            this.irq = irq;
        }
    }

    enum Mode {TERMINAL, FILES, LOOPBACK}
}
