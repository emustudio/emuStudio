/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcparallel;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.ibmxt.api.XtExpansionContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    private static final int PORT_REGISTERS = 3;
    private static final int IRQ = 7;

    private final Map<Port, PrinterCapture> captures = new EnumMap<>(Port.class);
    private final List<PrinterPort> printers = new ArrayList<>();
    private final List<XtExpansionContext.Attachment> attachments = new ArrayList<>();
    private PrinterWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        ContextPool contexts = applicationApi.getContextPool();
        XtExpansionContext expansion = contexts.getOrThrow(XtExpansionContext.class);
        PicContext pic = contexts.getOrThrow(PicContext.class);
        List<Path> usedFiles = new ArrayList<>();
        for (Port port : Port.values()) {
            if (!settings.getBoolean(port.enabledSetting()).orElse(true)) {
                continue;
            }
            PrinterCapture capture = createCapture(port, usedFiles);
            captures.put(port, capture);
            PrinterPort printer = new PrinterPort(capture, () -> pic.raise(IRQ));
            printers.add(printer);
            attachments.add(expansion.attach(port.address, PORT_REGISTERS, printer));
        }
    }

    private PrinterCapture createCapture(Port port, List<Path> usedFiles) throws PluginInitializationException {
        Path file = settings.getPath(port.outputSetting()).map(path -> path.toAbsolutePath().normalize()).orElse(null);
        if (file == null) {
            return new PrinterCapture();
        }
        try {
            checkOutputFile(file, usedFiles);
            PrinterCapture capture = new PrinterCapture(file, port.toString());
            usedFiles.add(file);
            return capture;
        } catch (IOException e) {
            fileFailed(new PluginInitializationException(port.outputSetting() + ": " + e.getMessage(), e));
            return new PrinterCapture();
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

    private static void checkOutputFile(Path file, List<Path> usedFiles) throws IOException {
        boolean exists = Files.exists(file, LinkOption.NOFOLLOW_LINKS);
        if (exists && !Files.isRegularFile(file)) {
            throw new IOException("Not a regular file: " + file);
        }
        for (Path used : usedFiles) {
            if (file.equals(used) || (exists && Files.isSameFile(file, used))) {
                throw new IOException("Each port needs its own file: " + file);
            }
        }
    }

    @Override
    public void reset() {
        printers.forEach(PrinterPort::reset);
    }

    @Override
    public void destroy() {
        attachments.forEach(XtExpansionContext.Attachment::close);
        attachments.clear();
        captures.values().forEach(PrinterCapture::close);
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return applicationApi.getRunMode().isGui() && !captures.isEmpty();
    }

    @Override
    public void showGUI() {
        if (!isGuiSupported()) {
            return;
        }
        if (window == null) {
            window = new PrinterWindow(getDescriptor().getTitle(), applicationApi, captures);
        }
        window.show();
    }

    enum Port {
        MONOCHROME(0x3BC), PRIMARY(0x378), SECONDARY(0x278);

        private final int address;
        private final String key;

        Port(int address) {
            this.address = address;
            this.key = Integer.toHexString(address);
        }

        String enabledSetting() {
            return "enabled_" + key;
        }

        String outputSetting() {
            return "output_file_" + key;
        }

        @Override
        public String toString() {
            return key.toUpperCase(Locale.ROOT) + "h";
        }
    }
}
