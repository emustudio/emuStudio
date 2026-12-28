/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88hdsk.gui.HdskWindow;
import net.emustudio.plugins.device.mits88pio.api.PioContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Hard disks of Altair 8800, with the controller selected in settings.
 */
public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    private final HdskSettings hdskSettings;
    private DriveController controller;
    private Context8080 cpu; // null if the CPU port is not attached
    private HdskWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        this.hdskSettings = new HdskSettings(settings);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        if (hdskSettings.getControllerType() == HdskSettings.ControllerType.MITS) {
            initializeMits();
        } else {
            initializeSimh();
        }
    }

    @SuppressWarnings("unchecked")
    private void initializeSimh() throws PluginInitializationException {
        Context8080 context = applicationApi.getContextPool().getOrThrow(Context8080.class);
        MemoryContext<Byte> memory = applicationApi.getContextPool().getOrThrow(MemoryContext.class);
        if (memory.getCellType() != Byte.class) {
            throw new PluginInitializationException("HDSK needs a memory with byte cells");
        }
        HdskController hdsk = new HdskController(memory);
        controller = hdsk;
        try {
            for (int drive = 0; drive < HdskController.DRIVE_COUNT; drive++) {
                hdsk.setGeometry(drive, hdskSettings.getSectorSize(drive), hdskSettings.getSectorsPerTrack(drive));
            }
        } catch (IllegalArgumentException | ArithmeticException e) {
            throw new PluginInitializationException("Invalid geometry of a hard disk: " + e.getMessage(), e);
        }
        mountImages();
        if (!context.attachDevice(HdskController.PORT, hdsk)) {
            throw new PluginInitializationException("HDSK cannot use the port 0xFD, another device uses it");
        }
        cpu = context;
    }

    private void initializeMits() throws PluginInitializationException {
        PioContext pio = applicationApi.getContextPool().getOrThrow(PioContext.class);
        try {
            MhdskController mhdsk = new MhdskController(pio);
            controller = mhdsk;
            mountImages();
            pio.attachPeripheral(mhdsk);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new PluginInitializationException("88-HDSK cannot be connected to the 88-4PIO board: " + e.getMessage(), e);
        }
    }

    private void mountImages() {
        for (int drive = 0; drive < controller.getDriveCount(); drive++) {
            Optional<Path> image = hdskSettings.getImage(drive);
            if (image.isPresent()) {
                try {
                    controller.attach(drive, image.get(), hdskSettings.isReadOnly(drive));
                } catch (IOException e) {
                    String message = "Cannot mount " + image.get() + " to drive " + controller.getDriveName(drive) + ": "
                            + e.getMessage();
                    LOGGER.error(message, e);
                    applicationApi.getDialogs().showError(message, getDescriptor().getTitle());
                }
            }
        }
    }

    @Override
    public void reset() {
        if (controller != null) {
            controller.reset();
        }
    }

    @Override
    public void destroy() {
        if (cpu != null) {
            cpu.detachDevice(HdskController.PORT);
            cpu = null;
        }
        if (controller != null) {
            controller.close();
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
            window = new HdskWindow(applicationApi.getGUI(), applicationApi.getDialogs(), getDescriptor().getTitle()
                    + " (" + hdskSettings.getControllerType() + ")", controller, hdskSettings);
        }
        window.show();
    }
}
