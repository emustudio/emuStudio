/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * ZX Spectrum bus: connects the CPU, memory and devices of the chosen model.
 */
@ThreadSafe
public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    public static final String MODEL = "model";
    public static final String ROMS = "roms";
    public static final String TIMING = "timing";
    private static final String TIMING_BY_MODEL = "model";
    private static final String TIMING_LATE = "late";

    private final ZxSpectrumBusImpl bus;

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        ModelProfile model = settings.getString(MODEL).map(ModelProfile::valueOf).orElse(ModelProfile.ZX_SPECTRUM_48K);
        String timing = settings.getString(TIMING).orElse(TIMING_BY_MODEL);
        bus = new ZxSpectrumBusImpl(
                model, timing.equals(TIMING_BY_MODEL) ? model.hasLateTiming() : timing.equals(TIMING_LATE));

        ContextPool contextPool = applicationApi.getContextPool();
        contextPool.register(ZxSpectrumBus.class, bus);
        contextPool.register(MemoryContext.class, bus);
        contextPool.register(DeviceContext.class, bus.getTapeEar());
        contextPool.register(ContextZ80.class, bus);
        contextPool.register(Context8080.class, bus);
        contextPool.register(CPUContext.class, bus);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        ContextPool contextPool = applicationApi.getContextPool();
        MemoryContext<Byte> memory = contextPool.getOrThrow(MemoryContext.class);
        if (memory.getCellType() != Byte.class) {
            throw new PluginInitializationException("The memory must have cells of type Byte");
        }
        List<byte[]> roms = new ArrayList<>();
        for (Path file : settings.getList(ROMS, Path.class).orElse(List.of())) {
            roms.add(loadRom(inMedia(file)));
        }
        bus.initialize(contextPool.getOrThrow(ContextZ80.class), memory, roms);
    }

    // Without a file the plugin still works, but nobody would see the message in automation
    private void fileFailed(PluginInitializationException e) throws PluginInitializationException {
        if (applicationApi.getRunMode().isAutomation()) {
            throw e;
        }
        LOGGER.warn(e.getMessage(), e);
        applicationApi.getDialogs().showError(e.getMessage(), getDescriptor().getTitle());
    }

    // A relative path starts in directory "media" of the emuStudio installation
    private static Path inMedia(Path path) {
        return Path.of(System.getProperty("emustudio.home", ""), "media").resolve(path);
    }

    private byte[] loadRom(Path file) throws PluginInitializationException {
        try {
            return readRom(file);
        } catch (PluginInitializationException e) {
            fileFailed(e);
            byte[] emptySocket = new byte[SpectrumMemory.BANK_SIZE];
            Arrays.fill(emptySocket, (byte) 0xFF);
            return emptySocket;
        }
    }

    private static byte[] readRom(Path file) throws PluginInitializationException {
        try {
            if (Files.size(file) == SpectrumMemory.BANK_SIZE) {
                return Files.readAllBytes(file);
            }
        } catch (IOException e) {
            throw new PluginInitializationException("Cannot read ROM file " + file, e);
        }
        throw new PluginInitializationException(
                "ROM file " + file + " must have " + SpectrumMemory.BANK_SIZE + " bytes");
    }

    @Override
    public void reset() {
        bus.reset();
    }

    @Override
    public void destroy() {
        bus.destroy();
    }

    @Override
    public boolean isGuiSupported() {
        return false;
    }

    @Override
    public void showGUI() {
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }
}
