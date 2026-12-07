/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * ZX Spectrum Bus
 * <p>
 * - controls access to memory
 * - provides access to cycle counter (TimeEventProcessor)
 * - provides memory and I/O contention
 * <p>
 * Example usage:
 * a cassette player plays a tape = puts data on the bus in given time intervals. Z80 CPU reads the data from the bus
 * when convenient.
 */
public class DeviceImpl extends AbstractPlugin implements Device {
    private final ZxSpectrumBusImpl bus;

    public DeviceImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
        this.bus = new ZxSpectrumBusImpl(ModelProfile.valueOf(settings.getString("model").orElse(ModelProfile.DEFAULT.name())));

        ContextPool contextPool = applicationApi.getContextPool();
        contextPool.register(pluginID, bus, ZxSpectrumBus.class);
        contextPool.register(pluginID, bus, MemoryContext.class);
        contextPool.register(pluginID, bus, DeviceContext.class);
        contextPool.register(pluginID, bus, ContextZ80.class);
        contextPool.register(pluginID, bus, CPUContext.class);
        contextPool.register(pluginID, bus, Context8080.class);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        MemoryContext<Byte> memory = applicationApi.getContextPool().getMemory(pluginID, Byte.class);
        ContextZ80 cpu = applicationApi.getContextPool().get(pluginID, ContextZ80.class);
        ModelProfile profile = bus.getProfile();
        if (profile == ModelProfile.DEFAULT && settings.getString("rom0FileName").isEmpty()) {
            bus.initialize(cpu, memory);
            return;
        }
        byte[][] rom = new byte[profile.romPages][];
        for (int page = 0; page < rom.length; page++) {
            rom[page] = loadRom(page);
        }
        int requiredRam = profile.ramBanks * SpectrumMemory.BANK_SIZE;
        if (memory.getSize() < requiredRam) {
            throw new PluginInitializationException(profile.displayName + " needs at least "
                    + requiredRam + " bytes of backing RAM.");
        }
        if (profile != ModelProfile.DEFAULT) {
            cpu.setCPUFrequency(profile.cpuFrequencyKhz);
        }
        bus.initialize(cpu, memory, rom);
    }

    private byte[] loadRom(int page) throws PluginInitializationException {
        String label = "ROM " + page;
        String key = "rom" + page + "FileName";
        String fileName = settings.getString(key).filter(value -> !value.isBlank())
                .orElseThrow(() -> new PluginInitializationException(
                        bus.getProfile().displayName + ": choose a file for " + label + " in the computer editor."));
        try {
            Path file = Path.of(fileName);
            if (!Files.isRegularFile(file)) {
                throw new IOException("Expected a regular ROM file");
            }
            return readRom(file, label);
        } catch (IOException | IllegalArgumentException e) {
            throw new PluginInitializationException("Cannot read " + label + ": " + fileName, e);
        }
    }

    private static byte[] readRom(Path file, String label) throws IOException, PluginInitializationException {
        try (InputStream input = Files.newInputStream(file)) {
            byte[] data = input.readNBytes(SpectrumMemory.BANK_SIZE + 1);
            if (data.length != SpectrumMemory.BANK_SIZE) {
                throw new PluginInitializationException(label + " must contain exactly 16 KiB: " + file);
            }
            return data;
        }
    }

    @Override
    public void reset() {
        bus.reset();
    }

    @Override
    public void destroy() {
        this.bus.destroy();
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public String getDescription() {
        return "Connects the CPU, memory, and peripherals for the " + bus.getProfile().displayName + ". "
                + "It routes memory and port accesses and emulates bus contention and floating-bus reads.";
    }

}
