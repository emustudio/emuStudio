/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk;

import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88pio.api.PioContext;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

@PluginRoot(
        type = PLUGIN_TYPE.DEVICE,
        title = "Altair HDSK / MITS MHDSK",
        documentationUrl = "https://www.emustudio.net/documentation/user/altair8800/88-hdsk"
)
@SuppressWarnings("unused")
public final class DeviceImpl extends AbstractPlugin implements Device {
    private final boolean guiSupported;
    private final boolean mits;
    private Context8080 cpu;
    private boolean portAttached;
    private HdskController controller;
    private MhdskController mitsController;
    private HdskGui gui;

    private SettingsDialog settingsDialog;

    public DeviceImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
        String controllerType = settings.getString("controllerType").orElse("SIMH");
        if (!controllerType.equals("SIMH") && !controllerType.equals("MITS")) {
            throw new IllegalArgumentException("controllerType must be SIMH or MITS");
        }
        mits = controllerType.equals("MITS");
        guiSupported = !settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        if (mits) {
            initializeMits();
            return;
        }
        cpu = applicationApi.getContextPool().get(pluginID, Context8080.class);
        MemoryContext<Byte> memory = applicationApi.getContextPool().getMemory(pluginID, Byte.class);
        controller = new HdskController(memory);
        if (!cpu.attachDevice(HdskController.PORT, controller)) {
            controller.close();
            controller = null;
            throw new PluginInitializationException("HDSK cannot attach to CPU port FDh");
        }
        portAttached = true;
        try {
            loadSettings();
        } catch (IOException | IllegalArgumentException e) {
            destroy();
            throw new PluginInitializationException("Could not configure HDSK", e);
        }
    }

    private void initializeMits() throws PluginInitializationException {
        PioContext pio = applicationApi.getContextPool().get(pluginID, PioContext.class, 0);
        try {
            mitsController = new MhdskController(pio);
            loadSettings();
            pio.attachPeripheral(mitsController);
        } catch (IOException | IllegalArgumentException | IllegalStateException e) {
            destroy();
            throw new PluginInitializationException("Could not configure MHDSK behind 88-4PIO", e);
        }
    }

    private void loadSettings() throws IOException {
        int count = mits ? MhdskController.PLATTER_COUNT : HdskController.DRIVE_COUNT;
        for (int drive = 0; drive < count; drive++) {
            Path path = settings.getString("image" + drive).filter(value -> !value.isBlank())
                    .map(Path::of).map(Path::toAbsolutePath).orElse(null);
            if (mits) {
                boolean readOnly = settings.getBoolean("readOnly" + drive).orElse(false);
                if (path == null) {
                    mitsController.detach(drive);
                } else if (!Objects.equals(path, mitsController.getImage(drive))
                        || readOnly != mitsController.isReadOnly(drive)) {
                    mitsController.attach(drive, path, readOnly);
                }
            } else {
                controller.configure(drive,
                        settings.getInt("sectorSize" + drive).orElse(HardDisk.DEFAULT_SECTOR_SIZE),
                        settings.getInt("sectorsPerTrack" + drive).orElse(HardDisk.DEFAULT_SECTORS_PER_TRACK));
                if (path == null) {
                    controller.detach(drive);
                } else if (!Objects.equals(path, controller.imagePath(drive).orElse(null))) {
                    controller.attach(drive, path);
                }
            }
        }
    }

    @Override
    public void reset() {
        if (mitsController != null) {
            mitsController.reset();
        }
        if (controller != null) {
            controller.reset();
        }
    }

    @Override
    public void destroy() {
        SettingsDialog dialog = settingsDialog;
        settingsDialog = null;
        if (dialog != null) SwingUtilities.invokeLater(dialog::dispose);
        if (portAttached) {
            cpu.detachDevice(HdskController.PORT);
            portAttached = false;
        }
        cpu = null;
        if (gui != null) {
            gui.dispose();
            gui = null;
        }
        if (controller != null) {
            controller.close();
            controller = null;
        }
        if (mitsController != null) {
            mitsController.close();
            mitsController = null;
        }
    }

    @Override
    public void showGUI(JFrame parent) {
        if (guiSupported && (controller != null || mitsController != null)) {
            if (gui == null) {
                gui = new HdskGui(parent, controller, mitsController, applicationApi.getDialogs(), applicationApi.getGUI());
            }
            gui.setVisible(true);
        }
    }

    @Override
    public boolean isGuiSupported() {
        return guiSupported;
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!guiSupported) return;
        if (settingsDialog != null && settingsDialog.isDisplayable()) {
            settingsDialog.toFront();
            return;
        }
        settingsDialog = new SettingsDialog(parent, settings, mits, controller, mitsController,
                applicationApi.getDialogs(), applicationApi.getGUI(), this::applySettings);
        settingsDialog.setVisible(true);
    }

    void applySettings() {
        // A different controller needs different schema connections and a new initialization.
        if (!settings.getString("controllerType").orElse("SIMH").equals(mits ? "MITS" : "SIMH")) {
            return;
        }
        if (controller != null || mitsController != null) {
            try {
                loadSettings();
            } catch (IOException e) {
                throw new IllegalStateException("Could not apply HDSK settings: " + e.getMessage(), e);
            }
        }
    }

    @Override
    public boolean isShowSettingsSupported() {
        return guiSupported;
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public String getDescription() {
        return mits
                ? "Emulates the MITS hard disk controller connected through 88-4PIO. "
                    + "Mount MITS disk images to give Altair software access to hard disk storage."
                : "Emulates the SIMH-compatible Altair hard disk controller on port FDh. "
                    + "Mount raw disk images to give guest programs block-level access to hard disk storage.";
    }
}
