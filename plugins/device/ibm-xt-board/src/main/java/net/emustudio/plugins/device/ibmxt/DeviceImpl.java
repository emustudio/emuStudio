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
import net.emustudio.plugins.device.ibmxt.api.XtExpansionContext;
import net.emustudio.plugins.device.pcdisk.api.PcDiskContext;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcfloppy.api.FloppyContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import net.emustudio.plugins.device.pcpit.api.PitContext;
import net.emustudio.plugins.device.pcspeaker.api.SpeakerContext;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;

import javax.swing.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

public final class DeviceImpl extends AbstractPlugin implements Device {
    static final String FIRMWARE_FILE_NAME = "firmwareFileName";
    static final String DEFAULT_FIRMWARE = "xt-bios.bin";
    static final String CONVENTIONAL_RAM_KIB = "conventionalRamKiB";
    static final String INPUT_FILE_NAME = "inputFileName";
    static final String INPUT_DELAY_MILLIS = "inputDelayMillis";
    static final int DEFAULT_INPUT_DELAY_MILLIS = 2500;

    private final XtExpansionPorts expansionPorts = new XtExpansionPorts();
    private final XtMemory memory = new XtMemory();
    private final XtKeyboard keyboard = new XtKeyboard();
    private final BusSocket bus = new BusSocket();
    private Context8086 cpu;
    private XtBoard board;
    private volatile Path loadedFirmware;

    private SettingsDialog settingsDialog;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        api.getContextPool().register(id, memory, MemoryContext.class);
        api.getContextPool().register(id, expansionPorts, XtExpansionContext.class);
        api.getContextPool().register(id, bus, Context8086.Bus.class);
        api.getContextPool().register(id, keyboard, XtKeyboardContext.class);
    }

    static byte[] firmware(Path path) throws IOException {
        if (path == null) throw new IOException("Set " + FIRMWARE_FILE_NAME + " to a PC/XT system BIOS ROM");
        long length = Files.size(path);
        if (length != 8192 && length != 16384 && length != 32768 && length != 40960 && length != 65536) {
            throw new IOException(path + " must be an 8, 16, 32, 40 or 64 KiB system ROM");
        }
        return Files.readAllBytes(path);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        try {
            var pool = applicationApi.getContextPool();
            MemoryContext<Byte> backing = pool.getMemory(pluginID, Byte.class);
            if (backing.getSize() != XtMemory.SIZE) throw new IOException("IBM PC/XT requires a 1 MiB memory backing");
            cpu = pool.get(pluginID, Context8086.class);
            loadedFirmware = path(FIRMWARE_FILE_NAME, DEFAULT_FIRMWARE);
            byte[] firmware = initialFirmware(loadedFirmware);
            applySettings();
            PcDiskContext fixedDisk = pool.get(pluginID, PcDiskContext.class);
            VideoContext video = pool.get(pluginID, VideoContext.class);
            memory.attach(backing, video, firmware, fixedDisk.optionRom());
            board = new XtBoard(cpu, memory, keyboard, expansionPorts, pool.get(pluginID, PicContext.class),
                    pool.get(pluginID, PitContext.class), pool.get(pluginID, DmaContext.class),
                    pool.get(pluginID, FloppyContext.class), fixedDisk, video, pool.get(pluginID, SpeakerContext.class),
                    findCoprocessor(pool));
            board.reset();
            bus.connect(board);
        } catch (IOException | RuntimeException error) {
            destroy();
            throw new PluginInitializationException("IBM PC/XT: " + error.getMessage(), error);
        }
    }

    @Override
    public void reset() {
        try {
            Path selected = path(FIRMWARE_FILE_NAME, DEFAULT_FIRMWARE);
            // Keep the loaded BIOS while the selection is unchanged or not present yet.
            boolean replace = selected != null && !selected.equals(loadedFirmware) && Files.exists(selected);
            byte[] firmware = replace ? firmware(selected) : null;
            applySettings();
            if (replace) {
                memory.setFirmware(firmware);
                loadedFirmware = selected;
            }
            board.reset();
        } catch (IOException failure) {
            throw new IllegalStateException("IBM PC/XT: " + failure.getMessage(), failure);
        }
    }

    /**
     * Validate all reset-time settings before applying any of them.
     */
    private void applySettings() throws IOException {
        int ramKiB = settings.getInt(CONVENTIONAL_RAM_KIB).orElse(XtMemory.DEFAULT_RAM_KIB);
        if (ramKiB < XtMemory.RAM_BANK_KIB || ramKiB > XtMemory.DEFAULT_RAM_KIB || ramKiB % XtMemory.RAM_BANK_KIB != 0) {
            throw new IOException(CONVENTIONAL_RAM_KIB + " must be 64–640 KiB in 64 KiB steps");
        }
        int delay = settings.getInt(INPUT_DELAY_MILLIS).orElse(DEFAULT_INPUT_DELAY_MILLIS);
        if (delay < 0) throw new IOException(INPUT_DELAY_MILLIS + " must be nonnegative");
        Path script = path(INPUT_FILE_NAME, "");
        byte[] codes = script == null ? new byte[0] : XtKeyboard.readScript(script);

        memory.setConventionalRamKiB(ramKiB);
        keyboard.setScript(codes, (long) delay * cpu.getCPUFrequency());
    }

    private Coprocessor8087 findCoprocessor(ContextPool pool) {
        try {
            Coprocessor8087 coprocessor = pool.get(pluginID, Coprocessor8087.class);
            return coprocessor.isInstalled() ? coprocessor : null;
        } catch (ContextNotFoundException absent) {
            return null;
        }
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
        new StatusDialog(parent, applicationApi.getGUI(), loadedFirmware, cpu.getCPUFrequency(), board).setVisible(true);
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
        keyboard.connect(null, 0);
        bus.connect(null);
    }

    /**
     * Bus context registered at construction; open bus until the board is initialized.
     */
    private static final class BusSocket implements Context8086.Bus {
        private static final Context8086.Bus OPEN_BUS = new Context8086.Bus() {
        };
        private volatile Context8086.Bus bus = OPEN_BUS;

        void connect(XtBoard board) {
            bus = board == null ? OPEN_BUS : board;
        }

        @Override
        public String getName() {
            return "IBM PC/XT bus";
        }

        @Override
        public int readPort(int port) {
            return bus.readPort(port);
        }

        @Override
        public void writePort(int port, int value) {
            bus.writePort(port, value);
        }

        @Override
        public void escape(int opcode, int modRm, int instructionAddress, int operandAddress, int firstWord) {
            bus.escape(opcode, modRm, instructionAddress, operandAddress, firstWord);
        }

        @Override
        public boolean isTestActive() {
            return bus.isTestActive();
        }

        @Override
        public int ioWaitStates() {
            return bus.ioWaitStates();
        }

        @Override
        public int acknowledgeInterrupt() {
            return bus.acknowledgeInterrupt();
        }

        @Override
        public boolean isReady() {
            return bus.isReady();
        }

        @Override
        public boolean isBusRequested() {
            return bus.isBusRequested();
        }

        @Override
        public void grantBusCycle() {
            bus.grantBusCycle();
        }

        @Override
        public void advance(int cycles) {
            bus.advance(cycles);
        }
    }
}
