/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.intel8086.api.Context8086;
import net.emustudio.plugins.device.i8087.api.Coprocessor8087;
import net.emustudio.plugins.device.ibmxt.api.XtCheckContext;
import net.emustudio.plugins.device.ibmxt.api.XtExpansionContext;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcfloppy.api.FloppyContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import net.emustudio.plugins.device.pcpit.api.PitContext;
import net.emustudio.plugins.device.pcspeaker.api.SpeakerContext;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;
import net.emustudio.plugins.device.pcdisk.api.PcDiskContext;

import javax.swing.JFrame;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

public final class DeviceImpl extends AbstractPlugin implements Device {
    static final String CONVENTIONAL_RAM_KIB = "conventionalRamKiB";
    static final String INPUT_FILE_NAME = "inputFileName";
    static final String INPUT_DELAY_MILLIS = "inputDelayMillis";

    private final XtExpansionPorts expansionPorts = new XtExpansionPorts();
    private final XtMemory memory = new XtMemory();
    private final XtBusContext bus = new XtBusContext();
    private final XtKeyboardInput keyboardInput = new XtKeyboardInput();
    private Context8086 cpu;
    private final XtNmi nmi = new XtNmi(() -> cpu.signalNonMaskableInterrupt());
    private XtBoard board;
    private volatile Path loadedFirmware;

    private SettingsDialog settingsDialog;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        api.getContextPool().register(id, memory, MemoryContext.class);
        api.getContextPool().register(id, nmi, XtCheckContext.class);
        api.getContextPool().register(id, expansionPorts, XtExpansionContext.class);
        api.getContextPool().register(id, bus, Context8086.Bus.class);
        api.getContextPool().register(id, keyboardInput, XtKeyboardContext.class);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        try {
            var pool = applicationApi.getContextPool();
            MemoryContext<Byte> backing = pool.getMemory(pluginID, Byte.class);
            if (backing.getSize() != XtMemory.SIZE) throw new IOException("IBM PC/XT requires a 1 MiB memory backing");
            cpu = pool.get(pluginID, Context8086.class);
            int frequencyKhz = cpu.getCPUFrequency();
            loadedFirmware = path("firmwareFileName", "xt-bios.bin");
            byte[] firmware = initialFirmware(loadedFirmware);
            int ramKiB = conventionalRamKiB();
            PcDiskContext fixed = pool.get(pluginID, PcDiskContext.class);
            byte[] optionRom = fixed.optionRom();
            VideoContext video = pool.get(pluginID, VideoContext.class);
            memory.attach(backing, video, firmware, optionRom);
            board = new XtBoard(frequencyKhz, pool.get(pluginID, PicContext.class), pool.get(pluginID, PitContext.class), pool.get(pluginID, DmaContext.class), pool.get(pluginID, FloppyContext.class), fixed, video, pool.get(pluginID, SpeakerContext.class), optionRom.length != 0, nmi, expansionPorts);
            board.connectCoprocessor(findCoprocessor(pool), memory);
            configureRam(ramKiB);
            loadKeyboard(frequencyKhz);
            board.reset();
            bus.connect(board);
            keyboardInput.attach(board.keyboard);
        } catch (IOException | RuntimeException error) {
            destroy();
            throw new PluginInitializationException("IBM PC/XT: " + error.getMessage(), error);
        }
    }

    private Coprocessor8087 findCoprocessor(ContextPool pool) {
        try {
            Coprocessor8087 coprocessor = pool.get(pluginID, Coprocessor8087.class);
            return coprocessor.isInstalled() ? coprocessor : null;
        } catch (ContextNotFoundException absent) {
            return null;
        }
    }

    private void loadKeyboard(int frequencyKhz) throws IOException {
        Path keyboardPath = path(INPUT_FILE_NAME, "");
        int delay = settings.getInt(INPUT_DELAY_MILLIS).orElse(2500);
        if (delay < 0) throw new IOException(INPUT_DELAY_MILLIS + " must be nonnegative");
        byte[] script = keyboardPath == null ? new byte[0] : XtKeyboardScript.read(keyboardPath);
        board.keyboard.setScript(script, (long) delay * frequencyKhz);
    }

    private int conventionalRamKiB() throws IOException {
        int ramKiB = settings.getInt(CONVENTIONAL_RAM_KIB).orElse(XtMemory.DEFAULT_RAM_KIB);
        if (ramKiB < XtMemory.RAM_BANK_KIB || ramKiB > XtMemory.DEFAULT_RAM_KIB || ramKiB % XtMemory.RAM_BANK_KIB != 0) {
            throw new IOException(CONVENTIONAL_RAM_KIB + " must be 64–640 KiB in 64 KiB steps");
        }
        return ramKiB;
    }

    private void configureRam(int ramKiB) {
        memory.setConventionalRamKiB(ramKiB);
        board.setConventionalRamKiB(ramKiB);
    }

    private byte[] initialFirmware(Path path) throws IOException {
        try {
            return firmware(path);
        } catch (NoSuchFileException absent) {
            if (!isGuiSupported()) throw absent;
            // Leave a virtual computer without its ROM idle so its settings remain accessible.
            loadedFirmware = null;
            byte[] idle = new byte[8192];
            idle[0x1ff0] = (byte) 0xf4;
            return idle;
        }
    }

    private Path path(String key, String defaultValue) {
        String value = settings.getString(key).orElse(defaultValue).trim();
        return value.isEmpty() ? null : Path.of(value);
    }

    static byte[] firmware(Path path) throws IOException {
        if (path == null) throw new IOException("Set firmwareFileName to a PC/XT system BIOS ROM");
        long length = Files.size(path);
        if (length != 8192 && length != 16384 && length != 32768 && length != 40960 && length != 65536) {
            throw new IOException(path + " must be an 8, 16, 32, 40 or 64 KiB system ROM");
        }
        return Files.readAllBytes(path);
    }

    @Override
    public void reset() {
        try {
            int ramKiB = conventionalRamKiB();
            Path selected = path("firmwareFileName", "xt-bios.bin");
            if (!java.util.Objects.equals(selected, loadedFirmware)) {
                if (selected != null && Files.exists(selected)) {
                    memory.setFirmware(firmware(selected));
                    loadedFirmware = selected;
                }
            }
            loadKeyboard(cpu.getCPUFrequency());
            configureRam(ramKiB);
            board.reset();
        } catch (IOException failure) {
            throw new IllegalStateException("IBM PC/XT: " + failure.getMessage(), failure);
        }
    }

    @Override
    public boolean isGuiSupported() {
        return applicationApi.getGUI() != null;
    }

    @Override
    public boolean isShowSettingsSupported() {
        return isGuiSupported();
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public void showGUI(JFrame parent) {
        if (parent == null || !isGuiSupported() || board == null) return;
        new StatusDialog(parent, applicationApi.getGUI(), loadedFirmware, cpu.getCPUFrequency(), board.snapshot())
                .setVisible(true);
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
        if (settingsDialog != null) settingsDialog.dispose();
        settingsDialog = null;
        keyboardInput.attach(null);
        bus.connect(null);
    }
}
