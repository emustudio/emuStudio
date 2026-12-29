/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcserial;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.device.DeviceContext.ReadState;
import net.emustudio.plugins.device.ibmxt.api.XtExpansionContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.Optional;

public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    static final String PORT = "port";
    static final String MODE = "mode";
    static final String INPUT_FILE = "input_file";
    static final String OUTPUT_FILE = "output_file";

    private static final int UART_REGISTERS = 8;
    private static final int TERMINAL_DATA = 0;

    private Uart8250 uart;
    private SerialFiles files; // null if mode is not FILES, or the files cannot be used
    private XtExpansionContext.Attachment attachment;
    private Port port;
    private String connectedDevice;
    private StatusWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        port = choice(PORT, Port.class, Port.COM1);
        Mode mode = choice(MODE, Mode.class, Mode.TERMINAL);
        ContextPool contexts = applicationApi.getContextPool();
        XtExpansionContext expansion = contexts.getOrThrow(XtExpansionContext.class);
        PicContext pic = contexts.getOrThrow(PicContext.class);
        Runnable raiseInterrupt = () -> pic.raise(port.irq);

        switch (mode) {
            case FILES:
                connectedDevice = "Files";
                files = openFiles(port);
                uart = files == null
                        ? createTerminalUart(raiseInterrupt, null)
                        : new Uart8250(raiseInterrupt, files::write, files::read, files::isWorking);
                break;
            case LOOPBACK:
                connectedDevice = "Loopback";
                uart = new Uart8250(raiseInterrupt, data -> uart.offerInput(data), () -> -1, () -> true);
                break;
            default:
                DeviceContext<Byte> terminal = findTerminal(contexts, port);
                if (terminal != null) {
                    connectedDevice = findPluginTitle(terminal.getClass()).orElse("Unknown device");
                }
                uart = createTerminalUart(raiseInterrupt, terminal);
        }
        attachment = expansion.attach(port.base, UART_REGISTERS, uart);
    }

    private <E extends Enum<E>> E choice(String setting, Class<E> type, E defaultValue)
            throws PluginInitializationException {
        Optional<String> value = settings.getString(setting);
        try {
            return value.map(name -> Enum.valueOf(type, name)).orElse(defaultValue);
        } catch (IllegalArgumentException e) {
            throw new PluginInitializationException(setting + ": unknown value " + value.orElse(""), e);
        }
    }

    private SerialFiles openFiles(Port port) throws PluginInitializationException {
        try {
            return new SerialFiles(settings.getPath(INPUT_FILE).orElse(null), settings.getPath(OUTPUT_FILE).orElse(null));
        } catch (IOException e) {
            fileFailed(new PluginInitializationException(port + ": " + e.getMessage(), e));
            return null;
        }
    }

    // Without a file the plugin still works, but nobody would see the message in automation
    private void fileFailed(PluginInitializationException e) throws PluginInitializationException {
        if (applicationApi.getRunMode().isAutomation()) {
            throw e;
        }
        LOGGER.warn(e.getMessage(), e);
        applicationApi.getDialogs().showError(e.getMessage(), getDescriptor().getTitle());
    }

    @SuppressWarnings("unchecked")
    private static DeviceContext<Byte> findTerminal(ContextPool contexts, Port port) throws PluginInitializationException {
        Optional<DeviceContext> device = contexts.get(DeviceContext.class);
        if (device.isEmpty()) {
            LOGGER.warn("No terminal is connected to {}", port);
            return null;
        }
        if (device.get().getDataType() != Byte.class) {
            throw new PluginInitializationException("The device connected to " + port + " must work with bytes, but it uses "
                    + device.get().getDataType().getName());
        }
        return device.get();
    }

    /**
     * Finds the title of the plugin which has a class. A context does not know its plugin, but both are in the same JAR.
     *
     * @param contextClass class of a context
     * @return title of the plugin, or empty if the class is not in a plugin JAR
     */
    static Optional<String> findPluginTitle(Class<?> contextClass) {
        CodeSource source = contextClass.getProtectionDomain().getCodeSource();
        if (source == null || source.getLocation() == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(PluginDescriptor.fromJar(Path.of(source.getLocation().toURI())).getTitle());
        } catch (URISyntaxException | IllegalArgumentException | FileSystemNotFoundException e) {
            LOGGER.debug("Cannot find the plugin of {}", contextClass.getName(), e);
            return Optional.empty();
        }
    }

    private static Uart8250 createTerminalUart(Runnable raiseInterrupt, DeviceContext<Byte> terminal) {
        if (terminal == null) {
            return new Uart8250(raiseInterrupt, data -> {
            }, () -> -1, () -> false);
        }
        return new Uart8250(raiseInterrupt,
                data -> terminal.write(TERMINAL_DATA, (byte) data),
                () -> terminal.getReadState(TERMINAL_DATA) == ReadState.READY
                        ? Byte.toUnsignedInt(terminal.read(TERMINAL_DATA)) : -1,
                () -> true);
    }

    @Override
    public void reset() {
        uart.reset();
        if (files != null) {
            files.rewind();
        }
    }

    @Override
    public void destroy() {
        if (attachment != null) {
            attachment.close();
            attachment = null;
        }
        if (files != null) {
            files.close();
            files = null;
        }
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
            window = new StatusWindow(getDescriptor().getTitle(), applicationApi.getGUI(), uart, port, connectedDevice);
        }
        window.show();
    }

    enum Port {
        COM1(0x3F8, 4), COM2(0x2F8, 3);

        final int base;
        final int irq;

        Port(int base, int irq) {
            this.base = base;
            this.irq = irq;
        }
    }

    enum Mode {
        TERMINAL, FILES, LOOPBACK
    }
}
