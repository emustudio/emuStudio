/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcparallel;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.ibmxt.api.XtExpansionContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;

import javax.swing.JFrame;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class DeviceImpl extends AbstractPlugin implements Device {
    enum Port {
        MONOCHROME(0x3bc), PRIMARY(0x378), SECONDARY(0x278);

        private final int address;
        private final String key;

        Port(int address) {
            this.address = address;
            key = Integer.toHexString(address);
        }

        String enabledKey() {
            return "enabled" + key;
        }

        String captureKey() {
            return "captureFile" + key;
        }

        @Override
        public String toString() {
            return key.toUpperCase(Locale.ROOT) + "h";
        }
    }

    private final Map<Port, PrinterCapture> captures = new EnumMap<>(Port.class);
    private final List<PrinterPort> controllers = new ArrayList<>();
    private final List<XtExpansionContext.Attachment> attachments = new ArrayList<>();
    private PrinterDialog printerDialog;
    private SettingsDialog settingsDialog;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        try {
            var pool = applicationApi.getContextPool();
            var expansion = pool.get(pluginID, XtExpansionContext.class);
            var pic = pool.get(pluginID, PicContext.class);
            var configuredPaths = new ArrayList<Path>();
            for (Port port : Port.values()) {
                if (settings.getBoolean(port.enabledKey()).orElse(true)) {
                    Path path = capturePath(port);
                    if (path != null) {
                        verifyCapturePath(path, configuredPaths);
                        configuredPaths.add(path);
                    }
                    var capture = new PrinterCapture(path, port.toString());
                    captures.put(port, capture);
                    var controller = new PrinterPort(capture, () -> pic.raise(7));
                    controllers.add(controller);
                    attachments.add(expansion.attach(port.address, 3, controller));
                }
            }
        } catch (IOException | RuntimeException | PluginInitializationException error) {
            destroy();
            throw new PluginInitializationException("PC Parallel Printer: " + error.getMessage(), error);
        }
    }

    private Path capturePath(Port port) {
        String file = settings.getString(port.captureKey()).orElse("").trim();
        return file.isEmpty() ? null : Path.of(file).toAbsolutePath().normalize();
    }

    private static void verifyCapturePath(Path path, List<Path> used) throws IOException {
        boolean exists = Files.exists(path, LinkOption.NOFOLLOW_LINKS);
        if (exists && !Files.isRegularFile(path)) throw new IOException("Capture path is not a regular file: " + path);
        for (Path other : used) {
            if (path.equals(other) || (exists && Files.isSameFile(path, other))) {
                throw new IOException("Each printer port needs its own capture file: " + path);
            }
        }
    }

    @Override
    public void reset() {
        controllers.forEach(PrinterPort::reset);
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return !settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);
    }

    @Override
    public boolean isShowSettingsSupported() {
        return isGuiSupported();
    }

    @Override
    public void showGUI(JFrame parent) {
        if (!isGuiSupported()) return;
        if (captures.isEmpty()) {
            applicationApi.getDialogs().showInfo("All printer ports are disabled.", "PC Parallel Printer");
            return;
        }
        if (printerDialog == null || !printerDialog.isDisplayable()) {
            printerDialog = new PrinterDialog(parent, applicationApi.getGUI(), applicationApi.getDialogs(), captures);
        }
        printerDialog.setVisible(true);
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!isShowSettingsSupported()) return;
        if (settingsDialog == null || !settingsDialog.isDisplayable()) {
            settingsDialog = new SettingsDialog(parent, applicationApi.getGUI(), applicationApi.getDialogs(), settings);
        }
        settingsDialog.setVisible(true);
    }

    @Override
    public void destroy() {
        attachments.forEach(XtExpansionContext.Attachment::close);
        attachments.clear();
        controllers.clear();
        if (printerDialog != null) printerDialog.dispose();
        if (settingsDialog != null) settingsDialog.dispose();
        printerDialog = null;
        settingsDialog = null;
        captures.values().forEach(PrinterCapture::close);
        captures.clear();
    }
}
