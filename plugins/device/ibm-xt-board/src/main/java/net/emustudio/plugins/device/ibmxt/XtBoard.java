/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.plugins.cpu.intel8086.api.Context8086;
import net.emustudio.plugins.device.i8087.api.Coprocessor8087;
import net.emustudio.plugins.device.pcdisk.api.PcDiskContext;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcfloppy.api.FloppyContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import net.emustudio.plugins.device.pcpit.api.PitContext;
import net.emustudio.plugins.device.pcspeaker.api.SpeakerContext;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;

import static net.emustudio.plugins.device.ibmxt.Ppi8255A.*;

/**
 * I/O decoding and wiring of the 5160 motherboard and its expansion slots.
 */
final class XtBoard implements Context8086.Bus {
    private static final int[] DMA_PAGES = {-1, 2, 3, 1, -1, -1, -1, 0};
    private static final int PPI_BASE = 0x60;
    private static final int PPI_RESET_CONTROL = 0x99; // A input, B output, C input
    private static final int PPI_HANDSHAKE_MODES = 0x64;

    private final Context8086 cpu;
    private final XtMemory memory;
    private final XtKeyboard keyboard;
    private final XtExpansionPorts expansionPorts;
    private final Ppi8255A ppi = new Ppi8255A();
    private final PicContext pic;
    private final PitContext pit;
    private final DmaContext dma;
    private final FloppyContext floppy;
    private final PcDiskContext fixedDisk;
    private final VideoContext video;
    private final SpeakerContext speaker;
    private final Coprocessor8087 coprocessor;
    private final int clockKhz;
    private final boolean monochrome;
    /**
     * Fixed disk adapter is installed when the fixed disk supplies an option ROM; otherwise 320h–323h are open bus.
     */
    private final boolean adapterInstalled;
    private boolean coprocessorOwnsBus;
    /**
     * NMI mask at port A0h and the last 8087 interrupt sample; the CPU sees only rising edges of both together.
     */
    private boolean nmiEnabled, coprocessorInterrupt;
    /**
     * CPU cycles (0–3) carried into the next PIT tick; the PIT runs at CPU clock / 4.
     */
    private volatile int pitPhase;

    /**
     * @param clockKhz    frequency of the CPU, which also clocks the devices
     * @param coprocessor installed 8087, or {@code null}
     */
    XtBoard(Context8086 cpu, int clockKhz, XtMemory memory, XtKeyboard keyboard, XtExpansionPorts expansionPorts, PicContext pic,
            PitContext pit, DmaContext dma, FloppyContext floppy, PcDiskContext fixedDisk, VideoContext video,
            SpeakerContext speaker, Coprocessor8087 coprocessor) {
        this.cpu = cpu;
        this.clockKhz = clockKhz;
        this.memory = memory;
        this.keyboard = keyboard;
        this.expansionPorts = expansionPorts;
        this.pic = pic;
        this.pit = pit;
        this.dma = dma;
        this.floppy = floppy;
        this.fixedDisk = fixedDisk;
        this.video = video;
        this.speaker = speaker;
        this.coprocessor = coprocessor;
        monochrome = video.isMonochrome();
        adapterInstalled = memory.hasOptionRom();
        keyboard.connect(pic, clockKhz);
        video.setClockKhz(clockKhz);
        speaker.setClockKhz(clockKhz);
    }

    /**
     * RAM on the motherboard, which has only whole banks. The rest is on expansion cards.
     */
    static int planarRamKiB(int conventionalRamKiB) {
        int banksKiB = conventionalRamKiB - conventionalRamKiB % XtMemory.RAM_BANK_KIB;
        return banksKiB >= 512 ? banksKiB : Math.min(banksKiB, 256);
    }

    void reset() {
        keyboard.reset();
        nmiEnabled = coprocessorInterrupt = false;
        coprocessorOwnsBus = false;
        ppi.reset();
        ppi.write(CONTROL, PPI_RESET_CONTROL);
        pitPhase = 0;
    }

    /**
     * Configuration DIP switch block SW1 as read by the BIOS (1 = switch off/open): low nibble at port 62h when
     * port B bit 3 = 0, high nibble when 1.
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
        int ramKiB = memory.conventionalRamKiB();
        return new Status(monochrome, adapterInstalled, pitOutput, ramKiB, switches(ramKiB), ppi.outputPins(PORT_B),
                phase);
    }

    Ppi8255A ppi() {
        return ppi;
    }

    /**
     * Levels the keyboard, PIT, speaker and switches currently drive on a PPI port; unconnected pins read high.
     */
    int ppiInputPins(int port) {
        if (port == PORT_A) return keyboard.read();
        if (port == PORT_C)
            return portCInput(ppi.outputPins(PORT_B), pit.output(2), switches(memory.conventionalRamKiB()));
        return 0xff;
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
    public int memoryWaitStates(int address) {
        return memory.isVideo(address) ? video.memoryWaitStates() : 0;
    }

    @Override
    public int readPort(int port) {
        if (port < 0x10) return dma.read(port);
        if (port >= 0x20 && port <= 0x21) return pic.read(port - 0x20);
        if (port >= 0x40 && port <= 0x43) return pit.read(port - 0x40);
        if (video.decodesPort(port)) return video.read(port);
        if (port >= 0x3f0 && port <= 0x3f7) return floppy.read(port);
        if (adapterInstalled && port >= 0x320 && port <= 0x323) return fixedDisk.read(port);
        if (port >= PPI_BASE && port <= PPI_BASE + CONTROL) return readPpi(port - PPI_BASE);
        return expansionPorts.read(port);
    }

    private int readPpi(int register) {
        if (register == PORT_A || register == PORT_C) ppi.setInputPins(register, ppiInputPins(register));
        return ppi.read(register);
    }

    /**
     * PC5 sees PIT OUT2 directly. PC4 sees the speaker line after the inverting U85 driver.
     * PC6–PC7 (parity and channel check) stay low because no device reports those errors.
     */
    private int portCInput(int portB, boolean pitOutput, int switches) {
        int bank = ((portB & 8) == 0 ? switches : switches >>> 4) & 15;
        boolean speakerLineHigh = !pitOutput || (portB & 2) == 0;
        return bank | (speakerLineHigh ? 0x10 : 0) | (pitOutput ? 0x20 : 0);
    }

    @Override
    public void writePort(int port, int value) {
        if (port < 0x10) dma.write(port, value);
        else if (port >= 0x80 && port <= 0x87) {
            int channel = DMA_PAGES[port & 7];
            if (channel >= 0) dma.setPage(channel, value);
        } else if (port >= 0xa0 && port <= 0xaf) setNmi((value & 0x80) != 0, coprocessorInterrupt);
        else if (port >= 0x20 && port <= 0x21) pic.write(port - 0x20, value);
        else if (port >= 0x40 && port <= 0x43) pit.write(port - 0x40, value);
        else if (video.decodesPort(port)) video.write(port, value);
        else if (port >= 0x3f0 && port <= 0x3f7) floppy.write(port, value);
        else if (adapterInstalled && port >= 0x320 && port <= 0x323) fixedDisk.write(port, value);
        else if (port >= PPI_BASE && port <= PPI_BASE + CONTROL) writePpi(port - PPI_BASE, value);
        else expansionPorts.write(port, value);
    }

    private void writePpi(int register, int value) {
        int previousPortB = ppi.outputPins(PORT_B);
        ppi.write(register, value);
        int portB = ppi.outputPins(PORT_B);
        if ((register == PORT_B && ppi.outputMask(PORT_B) != 0) || portB != previousPortB) {
            // Port B drives the PIT channel 2 gate (bit 0) and the keyboard clock and latch (bits 6–7).
            keyboard.control(portB);
            pit.gate(2, (portB & 1) != 0);
        }
    }

    private void setNmi(boolean enabled, boolean coprocessorInterrupt) {
        boolean wasActive = nmiEnabled && this.coprocessorInterrupt;
        nmiEnabled = enabled;
        this.coprocessorInterrupt = coprocessorInterrupt;
        if (!wasActive && enabled && coprocessorInterrupt) cpu.signalNonMaskableInterrupt();
    }

    private void sampleCoprocessorInterrupt() {
        setNmi(nmiEnabled, coprocessor.interruptRequested());
    }

    @Override
    public boolean isBusRequested() {
        return dma.isBusRequested() || (coprocessor != null && coprocessor.isBusRequested());
    }

    @Override
    public void grantBusCycle() {
        if (coprocessorOwnsBus || (coprocessor != null && !dma.isBusRequested())) {
            dma.releaseBus();
            coprocessorOwnsBus = coprocessor.grantBusCycle(memory, false);
        } else {
            dma.grantBusCycle();
        }
        advanceDevices(1);
    }

    @Override
    public void escape(int opcode, int modRm, int instructionAddress, int operandAddress, int firstWord) {
        if (coprocessor == null) return;
        coprocessor.escape(opcode, modRm, instructionAddress, operandAddress, firstWord);
        sampleCoprocessorInterrupt();
    }

    @Override
    public boolean isTestActive() {
        if (coprocessor == null) return false;
        boolean busy = coprocessor.testWhileWaiting();
        sampleCoprocessorInterrupt();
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
            sampleCoprocessorInterrupt();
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
        expansionPorts.advance(cycles, clockKhz);
        int portB = ppi.outputPins(PORT_B);
        boolean timerOutput = pit.output(2);
        speaker.advance(cycles, (portB & 2) != 0, timerOutput);
        if ((ppi.controlWord() & PPI_HANDSHAKE_MODES) != 0) {
            ppi.setInputPins(PORT_A, keyboard.read());
            ppi.setInputPins(PORT_C, portCInput(portB, timerOutput, switches(memory.conventionalRamKiB())));
        }
    }

    static final class Status {
        final boolean monochrome, adapterInstalled, pitOutput;
        final int conventionalRamKiB, switches, portB, pitPhase;

        private Status(boolean monochrome, boolean adapterInstalled, boolean pitOutput, int conventionalRamKiB, int switches,
                       int portB, int pitPhase) {
            this.monochrome = monochrome;
            this.adapterInstalled = adapterInstalled;
            this.pitOutput = pitOutput;
            this.conventionalRamKiB = conventionalRamKiB;
            this.switches = switches;
            this.portB = portB;
            this.pitPhase = pitPhase;
        }
    }
}
