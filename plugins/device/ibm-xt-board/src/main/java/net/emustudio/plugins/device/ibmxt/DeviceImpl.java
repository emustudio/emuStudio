/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.plugins.ContextPool;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    static final String FIRMWARE = "firmware";
    static final String RAM_KB = "ram_kb";
    static final String INPUT_FILE = "input_file";
    static final String INPUT_DELAY_MS = "input_delay_ms";
    private static final Path DEFAULT_FIRMWARE = Path.of("ibm-pc-xt", "xt-bios.bin");
    private static final int DEFAULT_INPUT_DELAY_MS = 2500;
    private static final int DEFAULT_CLOCK_KHZ = 4773;
    private static final Set<Long> FIRMWARE_SIZES = Set.of(8192L, 16384L, 32768L, 40960L, 65536L);

    private final XtExpansionPorts expansionPorts = new XtExpansionPorts();
    private final XtMemory memory = new XtMemory();
    private final XtKeyboard keyboard = new XtKeyboard();
    private final BusSocket bus = new BusSocket();
    // Messages about files which cannot be read, by setting. Files are read at each reset, but it is enough to say it once.
    private final Map<String, String> shownFailures = new HashMap<>();
    private int clockKhz;
    private XtBoard board; // null until the board is initialized
    private StatusWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        ContextPool contexts = applicationApi.getContextPool();
        contexts.register(MemoryContext.class, memory);
        contexts.register(XtExpansionContext.class, expansionPorts);
        contexts.register(Context8086.Bus.class, bus);
        contexts.register(XtKeyboardContext.class, keyboard);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        int ramKiB = ramKiB();
        int inputDelay = inputDelay();
        byte[] firmware = loadFirmware(new byte[0]);
        byte[] script = readScript();

        ContextPool contexts = applicationApi.getContextPool();
        MemoryContext<Byte> backing = (MemoryContext<Byte>) contexts.getOrThrow(MemoryContext.class);
        requireAddressSpace(backing);
        Context8086 cpu = contexts.getOrThrow(Context8086.class);
        clockKhz = clockKhz(cpu);
        PcDiskContext fixedDisk = contexts.getOrThrow(PcDiskContext.class);
        VideoContext video = contexts.getOrThrow(VideoContext.class);
        PicContext pic = contexts.getOrThrow(PicContext.class);
        PitContext pit = contexts.getOrThrow(PitContext.class);
        DmaContext dma = contexts.getOrThrow(DmaContext.class);
        FloppyContext floppy = contexts.getOrThrow(FloppyContext.class);
        SpeakerContext speaker = contexts.getOrThrow(SpeakerContext.class);

        memory.attach(backing, ramKiB, video, firmware, fixedDisk.optionRom());
        keyboard.setScript(script, (long) inputDelay * clockKhz);
        board = new XtBoard(cpu, clockKhz, memory, keyboard, expansionPorts, pic, pit, dma, floppy, fixedDisk, video,
                speaker, findCoprocessor(contexts));
        board.reset();
        bus.connect(board);
    }

    private int ramKiB() throws PluginInitializationException {
        int ramKiB = settings.getInt(RAM_KB).orElse(XtMemory.MAX_RAM_KIB);
        if (ramKiB < XtMemory.RAM_BANK_KIB || ramKiB > XtMemory.MAX_RAM_KIB || ramKiB % XtMemory.RAM_BANK_KIB != 0) {
            throw new PluginInitializationException(RAM_KB + ": must be 64 - 640 in steps of 64");
        }
        return ramKiB;
    }

    private int inputDelay() throws PluginInitializationException {
        int inputDelay = settings.getInt(INPUT_DELAY_MS).orElse(DEFAULT_INPUT_DELAY_MS);
        if (inputDelay < 0) {
            throw new PluginInitializationException(INPUT_DELAY_MS + ": must not be negative");
        }
        return inputDelay;
    }

    private byte[] loadFirmware(byte[] previous) throws PluginInitializationException {
        try {
            byte[] firmware = readFirmware(inMedia(settings.getPath(FIRMWARE).orElse(DEFAULT_FIRMWARE)));
            shownFailures.remove(FIRMWARE);
            return firmware;
        } catch (PluginInitializationException e) {
            fileFailed(FIRMWARE, e);
            return previous;
        }
    }

    static byte[] readFirmware(Path file) throws PluginInitializationException {
        try {
            if (FIRMWARE_SIZES.contains(Files.size(file))) {
                return Files.readAllBytes(file);
            }
        } catch (IOException e) {
            throw new PluginInitializationException("Cannot read BIOS " + file + " (setting " + FIRMWARE + ")", e);
        }
        throw new PluginInitializationException("BIOS " + file + " must have 8, 16, 32, 40 or 64 KiB");
    }

    private byte[] readScript() throws PluginInitializationException {
        Optional<Path> file = settings.getPath(INPUT_FILE);
        if (file.isEmpty()) {
            return new byte[0];
        }
        try {
            byte[] script = XtKeyboard.readScript(file.get());
            shownFailures.remove(INPUT_FILE);
            return script;
        } catch (IOException e) {
            fileFailed(INPUT_FILE, new PluginInitializationException("Cannot read keys from " + e.getMessage(), e));
            return new byte[0];
        }
    }

    // Without a file the plugin still works, but nobody would see the message in automation
    private void fileFailed(String setting, PluginInitializationException e) throws PluginInitializationException {
        if (applicationApi.getRunMode().isAutomation()) {
            throw e;
        }
        if (!e.getMessage().equals(shownFailures.put(setting, e.getMessage()))) {
            showError(e);
        }
    }

    private void showError(PluginInitializationException e) {
        LOGGER.warn(e.getMessage(), e);
        applicationApi.getDialogs().showError(e.getMessage(), getDescriptor().getTitle());
    }

    private static void requireAddressSpace(MemoryContext<Byte> backing) throws PluginInitializationException {
        try {
            backing.peek(XtMemory.SIZE - 1);
        } catch (IndexOutOfBoundsException e) {
            throw new PluginInitializationException("The memory must have 1 MiB", e);
        }
    }

    private static int clockKhz(Context8086 cpu) {
        double frequency = cpu.getTargetFrequencyKHz();
        // An unlimited CPU still needs a clock, because devices count time in its cycles
        return frequency >= 1 && frequency <= Integer.MAX_VALUE ? (int) Math.round(frequency) : DEFAULT_CLOCK_KHZ;
    }

    private static Coprocessor8087 findCoprocessor(ContextPool contexts) throws PluginInitializationException {
        return contexts.get(Coprocessor8087.class).filter(Coprocessor8087::isInstalled).orElse(null);
    }

    // A relative path starts in directory "media" of the emuStudio installation
    private static Path inMedia(Path path) {
        return Path.of(System.getProperty("emustudio.home", ""), "media").resolve(path);
    }

    /**
     * Applies changed settings and resets the board. If a setting is wrong, the previous value stays.
     */
    @Override
    public void reset() {
        if (!applicationApi.getRunMode().isAutomation()) { // where settings cannot change
            applySettings();
        }
        board.reset();
    }

    private void applySettings() {
        try {
            int ramKiB = ramKiB();
            int inputDelay = inputDelay();
            memory.configure(ramKiB, loadFirmware(memory.firmware()));
            keyboard.setScript(readScript(), (long) inputDelay * clockKhz);
        } catch (PluginInitializationException e) {
            showError(e);
        }
    }

    @Override
    public boolean isGuiSupported() {
        return applicationApi.getRunMode().isGui();
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public void showGUI() {
        if (!isGuiSupported()) {
            return;
        }
        if (window == null) {
            window = new StatusWindow(getDescriptor().getTitle(), applicationApi.getGUI(), board);
        }
        window.show();
    }

    @Override
    public void destroy() {
        bus.connect(null);
        keyboard.connect(null, 0);
        memory.detach();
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
        public int memoryWaitStates(int address) {
            return bus.memoryWaitStates(address);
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
