/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.device.i8087.api.Coprocessor8087;

import net.emustudio.plugins.cpu.i8086.api.Context8086;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcfloppy.api.FloppyContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import net.emustudio.plugins.device.pcpit.api.PitContext;
import net.emustudio.plugins.device.pcspeaker.api.SpeakerContext;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;
import net.emustudio.plugins.device.pcdisk.api.PcDiskContext;

/**
 * I/O decoding and wiring of the 5160 motherboard and its expansion slots.
 */
final class XtBoard implements Context8086.Bus {
    private static final int[] DMA_PAGES = {-1, 2, 3, 1, -1, -1, -1, 0};

    private final PicContext pic;
    private final PitContext pit;
    private final DmaContext dma;
    private final FloppyContext floppy;
    private final PcDiskContext fixedDisk;
    private final SpeakerContext speaker;
    private final XtNmi nmi;
    private Coprocessor8087 coprocessor;
    private MemoryContext<Byte> coprocessorMemory;
    private boolean coprocessorOwnsBus;
    final VideoContext video;
    final XtKeyboard keyboard;
    private final boolean monochrome;
    /**
     * Configuration DIP switch block SW1 as read by the BIOS (1 = switch off/open).
     * <p>
     * Read through port 62h (low nibble when {@code ppiB} bit 3 = 0, high nibble when 1),
     * or whole through port 60h when {@code ppiB} bit 7 = 1.
     * <table>
     *   <caption>SW1 bits</caption>
     *   <tr><th>Bits</th><th>Switch</th><th>Meaning</th></tr>
     *   <tr><td>0</td><td>SW1-1</td><td>0 = loop POST, 1 = normal boot</td></tr>
     *   <tr><td>1</td><td>SW1-2</td><td>0 = no 8087, 1 = 8087 installed</td></tr>
     *   <tr><td>3-2</td><td>SW1-3,4</td><td>planar RAM size, encoded according to the board revision</td></tr>
     *   <tr><td>5-4</td><td>SW1-5,6</td><td>display: 00 = none/EGA, 01 = CGA 40x25, 10 = CGA 80x25, 11 = MDA 80x25</td></tr>
     *   <tr><td>7-6</td><td>SW1-7,8</td><td>floppy drives: 00 = 1, 01 = 2, 10 = 3, 11 = 4</td></tr>
     * </table>
     */
    private volatile int conventionalRamKiB = XtMemory.DEFAULT_RAM_KIB;
    /**
     * Whether the fixed disk adapter is installed in an expansion slot (true when the fixed disk
     * device supplies a non-empty option ROM).
     * <table>
     *   <caption>Values</caption>
     *   <tr><th>Value</th><th>Meaning</th></tr>
     *   <tr><td>true</td><td>ports 320h-323h go to the fixed disk adapter and it is advanced with other devices</td></tr>
     *   <tr><td>false</td><td>no adapter: ports 320h-323h read {@code 0xff}, writes ignored, adapter not advanced</td></tr>
     * </table>
     */
    private final boolean adapterInstalled;
    /**
     * 8255 PPI port A output latch (last value written to port 60h).
     * <p>
     * Read back only when port A is programmed as output ({@code ppiMode} bit 4 = 0);
     * otherwise port 60h reads keyboard scan code or the SW1 switches.
     * <table>
     *   <caption>Port 60h read source</caption>
     *   <tr><th>{@code ppiMode} bit 4</th><th>{@code ppiB} bit 7</th><th>Value read</th></tr>
     *   <tr><td>0</td><td>any</td><td>{@code ppiA}</td></tr>
     *   <tr><td>1</td><td>0</td><td>keyboard scan code</td></tr>
     *   <tr><td>1</td><td>1</td><td>SW1 switches</td></tr>
     * </table>
     */
    private volatile int ppiA;
    /**
     * 8255 PPI port B (port 61h), system control output.
     * <table>
     *   <caption>Port B bits</caption>
     *   <tr><th>Bit</th><th>Meaning</th></tr>
     *   <tr><td>0</td><td>PIT channel 2 gate (1 = counting)</td></tr>
     *   <tr><td>1</td><td>speaker data (1 = PIT channel 2 output drives speaker)</td></tr>
     *   <tr><td>2</td><td>unused</td></tr>
     *   <tr><td>3</td><td>port 62h switch nibble: 0 = SW1-1..4, 1 = SW1-5..8</td></tr>
     *   <tr><td>4</td><td>RAM parity check: 0 = enabled, 1 = inhibited and cleared</td></tr>
     *   <tr><td>5</td><td>I/O channel check: 0 = enabled, 1 = inhibited and cleared</td></tr>
     *   <tr><td>6</td><td>keyboard clock: 0 = held low, 1 = released (low-to-high after long hold resets keyboard)</td></tr>
     *   <tr><td>7</td><td>1 = clear keyboard latch and read SW1 at port 60h, 0 = read keyboard</td></tr>
     * </table>
     * Port 62h (port C) reads switch nibble in bits 0-3; bit 4 or bit 5 reflects PIT channel 2 output
     * (bit 5 when speaker data bit 1 is set, bit 4 otherwise). Bits 6 and 7 report channel and parity errors.
     */
    private volatile int ppiB;
    /**
     * 8255 PPI mode control word (last mode-set write to port 63h with bit 7 = 1). Reset value 99h
     * (A in, B out, C in).
     * <table>
     *   <caption>Mode control word bits</caption>
     *   <tr><th>Bits</th><th>Meaning</th></tr>
     *   <tr><td>7</td><td>1 = mode set (writes with 0 are bit set/reset and ignored)</td></tr>
     *   <tr><td>6-5</td><td>group A mode: 00 = mode 0, 01 = mode 1, 1x = mode 2</td></tr>
     *   <tr><td>4</td><td>port A: 0 = output, 1 = input</td></tr>
     *   <tr><td>3</td><td>port C upper: 0 = output, 1 = input</td></tr>
     *   <tr><td>2</td><td>group B mode: 0 = mode 0, 1 = mode 1</td></tr>
     *   <tr><td>1</td><td>port B: 0 = output, 1 = input</td></tr>
     *   <tr><td>0</td><td>port C lower: 0 = output, 1 = input</td></tr>
     * </table>
     * Only bit 4 is used by emulation.
     */
    private volatile int ppiMode;
    /**
     * CPU cycles not yet converted to PIT ticks. PIT clock is CPU clock / 4, so value stays in 0-3.
     * <table>
     *   <caption>Values</caption>
     *   <tr><th>Value</th><th>Meaning</th></tr>
     *   <tr><td>0</td><td>aligned to PIT tick</td></tr>
     *   <tr><td>1-3</td><td>CPU cycles carried into next PIT tick</td></tr>
     * </table>
     */
    private volatile int pitPhase;

    static final class Status {
        final boolean monochrome, adapterInstalled, pitOutput;
        final int conventionalRamKiB, switches, portA, portALatch, portB, portC, mode, pitPhase;

        private Status(boolean monochrome, boolean adapterInstalled, boolean pitOutput, int conventionalRamKiB, int switches,
                       int portA, int portALatch, int portB, int portC, int mode, int pitPhase) {
            this.monochrome = monochrome;
            this.adapterInstalled = adapterInstalled;
            this.pitOutput = pitOutput;
            this.conventionalRamKiB = conventionalRamKiB;
            this.switches = switches;
            this.portA = portA;
            this.portALatch = portALatch;
            this.portB = portB;
            this.portC = portC;
            this.mode = mode;
            this.pitPhase = pitPhase;
        }
    }

    XtBoard(int clockKhz, PicContext pic, PitContext pit, DmaContext dma, FloppyContext floppy,
            PcDiskContext fixedDisk, VideoContext video, SpeakerContext speaker, boolean adapterInstalled, XtNmi nmi) {
        this.pic = pic;
        this.pit = pit;
        this.dma = dma;
        this.floppy = floppy;
        this.fixedDisk = fixedDisk;
        this.video = video;
        this.speaker = speaker;
        this.nmi = nmi;
        this.adapterInstalled = adapterInstalled;
        monochrome = video.isMonochrome();
        keyboard = new XtKeyboard(pic, clockKhz);
        video.setClockKhz(clockKhz);
        speaker.setClockKhz(clockKhz);
    }

    void reset() {
        keyboard.reset();
        nmi.reset();
        coprocessorOwnsBus = false;
        ppiA = ppiB = pitPhase = 0;
        ppiMode = 0x99;
    }

    void connectCoprocessor(Coprocessor8087 coprocessor, MemoryContext<Byte> memory) {
        this.coprocessor = coprocessor;
        coprocessorMemory = memory;
    }

    void setConventionalRamKiB(int ramKiB) {
        conventionalRamKiB = ramKiB;
    }

    static int planarRamKiB(int conventionalRamKiB) {
        if (conventionalRamKiB >= 512) return conventionalRamKiB;
        return Math.min(conventionalRamKiB, 256);
    }

    private int switches(int ramKiB) {
        // The 256–640 KiB board adds a second 256 KiB bank before its two 64 KiB banks.
        int planarRamKiB = planarRamKiB(ramKiB);
        int ramSwitches = planarRamKiB < 256 ? planarRamKiB / 64 - 1
                : planarRamKiB == 256 ? 0 : (planarRamKiB - 512) / 64 + 1;
        return ((FloppyContext.DRIVE_COUNT - 1) << 6) | (monochrome ? 0x30 : 0x20)
                | (ramSwitches << 2) | (coprocessor == null ? 0 : 2) | 1;
    }

    Status snapshot() {
        int phase = pitPhase;
        boolean pitOutput = pit.output(2);
        int mode = ppiMode;
        int portB = ppiB;
        int latch = ppiA;
        int ramKiB = conventionalRamKiB;
        int switches = switches(ramKiB);
        return new Status(monochrome, adapterInstalled, pitOutput, ramKiB, switches,
                readPortA(mode, portB, latch, switches), latch, portB, readPortC(portB, pitOutput, switches), mode, phase);
    }

    @Override
    public int acknowledgeInterrupt() {
        return pic.acknowledge();
    }

    @Override
    public int ioWaitStates() {
        // The 5160 wait-state logic makes each I/O transfer five CPU clocks.
        return 1;
    }

    @Override
    public int readPort(int port) {
        if (port < 0x10) return dma.readData(port);
        if (port >= 0x20 && port <= 0x21) return pic.readData(port - 0x20);
        if (port >= 0x40 && port <= 0x43) return pit.readData(port - 0x40);
        if (video.accepts(port)) return video.readData(port);
        if (port >= 0x3f0 && port <= 0x3f7) return floppy.readData(port);
        if (adapterInstalled && port >= 0x320 && port <= 0x323) return fixedDisk.readData(port);
        switch (port) {
            case 0x60:
                return readPortA(ppiMode, ppiB, ppiA, switches(conventionalRamKiB));
            case 0x61:
                return ppiB;
            case 0x62:
                return readPortC(ppiB, pit.output(2), switches(conventionalRamKiB));
            default:
                return 0xff;
        }
    }

    private int readPortA(int mode, int portB, int latch, int switches) {
        if ((mode & 0x10) == 0) return latch;
        return (portB & 0x80) != 0 ? switches : keyboard.read();
    }

    private int readPortC(int portB, boolean pitOutput, int switches) {
        int bank = ((portB & 8) == 0 ? switches : switches >>> 4) & 15;
        int timerBit = (portB & 2) != 0 ? 0x20 : 0x10;
        return bank | (pitOutput ? timerBit : 0) | nmi.portC();
    }

    @Override
    public void writePort(int port, int value) {
        if (port < 0x10) dma.writeData(port, value);
        else if (port >= 0x80 && port <= 0x87) {
            int channel = DMA_PAGES[port & 7];
            if (channel >= 0) dma.setPage(channel, value);
        } else if (port >= 0xa0 && port <= 0xaf) nmi.setEnabled((value & 0x80) != 0);
        else if (port >= 0x20 && port <= 0x21) pic.writeData(port - 0x20, value);
        else if (port >= 0x40 && port <= 0x43) pit.writeData(port - 0x40, value);
        else if (video.accepts(port)) video.writeData(port, value);
        else if (port >= 0x3f0 && port <= 0x3f7) floppy.writeData(port, value);
        else if (adapterInstalled && port >= 0x320 && port <= 0x323) fixedDisk.writeData(port, value);
        else if (port == 0x60) ppiA = value;
        else if (port == 0x61) {
            ppiB = value;
            nmi.setPortB(value);
            keyboard.control(value);
            pit.gate(2, (value & 1) != 0);
        } else if (port == 0x63 && (value & 0x80) != 0) ppiMode = value;
    }

    @Override
    public boolean isBusRequested() {
        return dma.isBusRequested() || (coprocessor != null && coprocessor.isBusRequested());
    }

    @Override
    public void grantBusCycle() {
        if (coprocessorOwnsBus || (coprocessor != null && !dma.isBusRequested())) {
            dma.releaseBus();
            coprocessorOwnsBus = coprocessor.grantBusCycle(coprocessorMemory, false);
        } else {
            dma.grantBusCycle();
        }
        advanceDevices(1);
    }

    @Override
    public void escape(int opcode, int modRm, int instructionAddress, int operandAddress, int firstWord) {
        if (coprocessor == null) return;
        coprocessor.escape(opcode, modRm, instructionAddress, operandAddress, firstWord);
        nmi.setCoprocessorInterrupt(coprocessor.interruptRequested());
    }

    @Override
    public boolean isTestActive() {
        if (coprocessor == null) return false;
        boolean busy = coprocessor.testWhileWaiting();
        nmi.setCoprocessorInterrupt(coprocessor.interruptRequested());
        return busy;
    }

    @Override
    public void advance(int cycles) {
        dma.releaseBus();
        advanceDevices(cycles);
    }

    private void advanceDevices(int cycles) {
        if (coprocessor != null) {
            coprocessor.advance(cycles);
            nmi.setCoprocessorInterrupt(coprocessor.interruptRequested());
        }
        int elapsed = pitPhase + cycles;
        int ticks = elapsed >>> 2;
        if (ticks > 0) {
            if (pit.advance(0, ticks) != 0) pic.raise(0);
            dma.refresh(pit.advance(1, ticks));
            pit.advance(2, ticks);
        }
        pitPhase = elapsed & 3;
        keyboard.advance(cycles);
        if (adapterInstalled) fixedDisk.advance();
        video.advance(cycles);
        speaker.advance(cycles, (ppiB & 2) != 0, pit.output(2));
    }
}
