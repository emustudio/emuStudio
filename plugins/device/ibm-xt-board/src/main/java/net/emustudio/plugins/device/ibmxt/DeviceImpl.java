/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.i8086.api.Context8086;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcfloppy.api.FloppyContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import net.emustudio.plugins.device.pcpit.api.PitContext;
import net.emustudio.plugins.device.pcspeaker.api.SpeakerContext;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;
import net.emustudio.plugins.device.pcxebec.api.FixedDiskContext;

import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

@PluginRoot(type = PLUGIN_TYPE.DEVICE, title = "IBM PC/XT motherboard",
        description = "IBM 5160 memory map, PPI, XT keyboard, and expansion bus.")
public final class DeviceImpl extends AbstractPlugin implements Device {
    private final XtMemory memory = new XtMemory();
    private Context8086 cpu;
    private XtBoard board;
    private Path loadedFirmware;

    public DeviceImpl(long id, ApplicationApi api, PluginSettings settings) {
        super(id, api, settings);
        api.getContextPool().register(id, memory, MemoryContext.class);
    }

    @Override public void initialize() throws PluginInitializationException {
        try {
            var pool = applicationApi.getContextPool();
            MemoryContext<Byte> backing = pool.getMemory(pluginID, Byte.class);
            if (backing.getSize() != XtMemory.SIZE) throw new IOException("IBM PC/XT requires a 1 MiB memory backing");
            cpu = pool.get(pluginID, Context8086.class);
            int frequencyKhz = cpu.getCPUFrequency();
            loadedFirmware = path("firmwareFileName", "xt-bios.bin");
            byte[] firmware = initialFirmware(loadedFirmware);
            FixedDiskContext fixed = pool.get(pluginID, FixedDiskContext.class);
            byte[] optionRom = fixed.optionRom();
            VideoContext video = pool.get(pluginID, VideoContext.class);
            memory.attach(backing, video, firmware, optionRom);
            board = new XtBoard(frequencyKhz,
                    pool.get(pluginID, PicContext.class), pool.get(pluginID, PitContext.class),
                    pool.get(pluginID, DmaContext.class), pool.get(pluginID, FloppyContext.class),
                    fixed, video, pool.get(pluginID, SpeakerContext.class), optionRom.length != 0);
            if (isGuiSupported()) {
                XtKeyboardInput input = new XtKeyboardInput(board.keyboard);
                video.setKeyboard(input, input);
            }
            loadKeyboard(frequencyKhz);
            board.reset();
            cpu.attachBus(board);
        } catch (IOException | RuntimeException error) {
            destroy();
            throw new PluginInitializationException("IBM PC/XT: " + error.getMessage(), error);
        }
    }

    private void loadKeyboard(int frequencyKhz) throws IOException {
        Path keyboardPath = path("keyboardFileName", "");
        int delay = settings.getInt("keyboardDelayMillis").orElse(2500);
        if (delay < 0) throw new IOException("keyboardDelayMillis must be nonnegative");
        board.keyboard.setScript(keyboardPath == null ? new byte[0] : Files.readAllBytes(keyboardPath),
                (long) delay * frequencyKhz);
    }

    private byte[] initialFirmware(Path path) throws IOException {
        try { return firmware(path); }
        catch (NoSuchFileException absent) {
            if (!isGuiSupported()) throw absent;
            // Leave a machine without its ROM idle so its settings remain accessible.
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

    @Override public void reset() {
        try {
            Path selected = path("firmwareFileName", "xt-bios.bin");
            if (!java.util.Objects.equals(selected, loadedFirmware)) {
                if (selected != null && Files.exists(selected)) {
                    memory.setFirmware(firmware(selected));
                    loadedFirmware = selected;
                }
            }
            loadKeyboard(cpu.getCPUFrequency());
            board.reset();
        } catch (IOException failure) {
            throw new IllegalStateException("IBM PC/XT: " + failure.getMessage(), failure);
        }
    }
    @Override public boolean isGuiSupported() { return applicationApi.getGUI() != null; }
    @Override public boolean isShowSettingsSupported() { return isGuiSupported(); }
    @Override public boolean isAutomationSupported() { return true; }

    @Override public void showGUI(JFrame parent) {
        if (parent == null || !isGuiSupported()) return;
        var gui = applicationApi.getGUI();
        JPanel status = gui.panel("insets 0, wrap 2", "[]12[grow,fill]", "");
        status.add(gui.label("System BIOS"));
        Path firmware = loadedFirmware;
        if (firmware == null) {
            status.add(gui.labelBold("No BIOS loaded"));
        } else {
            JTextField path = gui.textField(firmware.toString(), 32);
            path.setEditable(false);
            path.setCaretPosition(0);
            path.getAccessibleContext().setAccessibleName("System BIOS");
            status.add(path);
        }
        status.add(gui.label("Conventional memory"));
        status.add(gui.labelBold("640 KiB"));
        status.add(gui.label("XT keyboard"));
        status.add(gui.labelBold("IRQ 1"));
        Object[] actions = {"Settings…", "Close"};
        int selected = JOptionPane.showOptionDialog(parent, status, "IBM PC/XT motherboard",
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, actions, actions[1]);
        if (selected == 0) showSettings(parent);
    }

    @Override public void showSettings(JFrame parent) {
        if (!isShowSettingsSupported()) return;
        new SettingsDialog(parent, applicationApi.getGUI(), applicationApi.getDialogs(), settings).setVisible(true);
    }

    @Override public void destroy() {
        if (board != null && isGuiSupported()) board.video.setKeyboard(null, null);
        if (board != null) cpu.detachBus(board);
    }
}
