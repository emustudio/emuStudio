/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcfloppy.api.FloppyContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.Arrays;

public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    static final String IRQ = "irq";
    static final String DMA_CHANNEL = "dma_channel";
    private static final int DEFAULT_IRQ = 6;
    private static final int DEFAULT_DMA_CHANNEL = 2;

    private final DiskDrive[] drives = new DiskDrive[FloppyContext.DRIVE_COUNT];
    private final FloppyController controller;
    private DrivesWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        Arrays.setAll(drives, i -> new DiskDrive(settings, i));
        controller = new FloppyController(drives);
        applicationApi.getContextPool().register(FloppyContext.class, controller);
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
        controller.attach(contexts.getOrThrow(DmaContext.class), contexts.getOrThrow(PicContext.class),
                (MemoryContext<Byte>) contexts.getOrThrow(MemoryContext.class), irq, dmaChannel);
        for (DiskDrive drive : drives) {
            try {
                drive.initialize();
            } catch (PluginInitializationException e) {
                fileFailed(e);
            }
        }
        controller.reset();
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
