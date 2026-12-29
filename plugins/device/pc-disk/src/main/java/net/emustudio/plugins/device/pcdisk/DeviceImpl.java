/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.device.pcdisk.api.PcDiskContext;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;

public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    static final String IRQ = "irq";
    static final String DMA_CHANNEL = "dma_channel";
    static final String OPTION_ROM = "option_rom";
    private static final int DEFAULT_IRQ = 5;
    private static final int DEFAULT_DMA_CHANNEL = 3;
    private static final int DRIVE_COUNT = 2;
    private static final int ROM_BLOCK = 512;
    private static final int MAX_ROM_SIZE = 32768;

    private final DiskDrive[] drives = new DiskDrive[DRIVE_COUNT];
    private final FixedDiskController controller;
    private DrivesWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        Arrays.setAll(drives, i -> new DiskDrive(settings, i));
        controller = new FixedDiskController(drives);
        applicationApi.getContextPool().register(PcDiskContext.class, controller);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        int irq = settings.getInt(IRQ).orElse(DEFAULT_IRQ);
        int dmaChannel = settings.getInt(DMA_CHANNEL).orElse(DEFAULT_DMA_CHANNEL);
        if (irq < 0 || irq > 7) {
            throw new PluginInitializationException(IRQ + ": must be 0 - 7");
        }
        if (dmaChannel < 0 || dmaChannel > 3) {
            throw new PluginInitializationException(DMA_CHANNEL + ": must be 0 - 3");
        }
        ContextPool contexts = applicationApi.getContextPool();
        byte[] optionRom = loadOptionRom();
        if (settings.getPath(OPTION_ROM).isEmpty() && Arrays.stream(drives).anyMatch(DiskDrive::isImageConfigured)) {
            fileFailed(new PluginInitializationException(OPTION_ROM + ": is required if there is a disk image"));
        }
        controller.attach(contexts.getOrThrow(DmaContext.class), contexts.getOrThrow(PicContext.class),
                (MemoryContext<Byte>) contexts.getOrThrow(MemoryContext.class), irq, dmaChannel, optionRom);
        for (DiskDrive drive : drives) {
            try {
                drive.initialize();
            } catch (PluginInitializationException e) {
                fileFailed(e);
            }
        }
        controller.reset();
    }

    private byte[] loadOptionRom() throws PluginInitializationException {
        Optional<Path> file = settings.getPath(OPTION_ROM).map(DeviceImpl::inMedia);
        if (file.isEmpty()) {
            return new byte[0];
        }
        try {
            byte[] rom = Files.readAllBytes(file.get());
            if (rom.length < ROM_BLOCK || rom.length > MAX_ROM_SIZE || rom.length % ROM_BLOCK != 0) {
                throw new IOException(file.get() + " must be a raw option ROM of up to 32 KiB");
            }
            int declaredLength = (rom[2] & 0xFF) * ROM_BLOCK;
            if ((rom[0] & 0xFF) != 0x55 || (rom[1] & 0xFF) != 0xAA || declaredLength == 0 || declaredLength > rom.length) {
                throw new IOException(file.get() + " has an invalid header of an option ROM");
            }
            int checksum = 0;
            for (int i = 0; i < declaredLength; i++) {
                checksum += rom[i];
            }
            if ((checksum & 0xFF) != 0) {
                throw new IOException(file.get() + " has an invalid checksum");
            }
            return rom;
        } catch (IOException e) {
            fileFailed(new PluginInitializationException(OPTION_ROM + ": " + e.getMessage(), e));
            return new byte[0];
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

    @Override
    public void reset() {
        for (DiskDrive drive : drives) {
            drive.reset();
        }
        controller.reset();
    }

    @Override
    public void destroy() {
        for (DiskDrive drive : drives) {
            drive.close();
        }
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return applicationApi.getRunMode().isGui();
    }

    @Override
    public void showGUI() {
        if (!isGuiSupported()) {
            return;
        }
        if (window == null) {
            window = new DrivesWindow(getDescriptor().getTitle(), applicationApi, controller, drives);
        }
        window.show();
    }

    // A relative path starts in directory "media" of the emuStudio installation
    static Path inMedia(Path path) {
        return Path.of(System.getProperty("emustudio.home", ""), "media").resolve(path);
    }
}
