/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.plugins.cpu.i8086.api.Context8086;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import net.emustudio.plugins.device.pcfloppy.api.FloppyContext;
import net.emustudio.plugins.device.pcpic.api.PicContext;
import net.emustudio.plugins.device.pcpit.api.PitContext;
import net.emustudio.plugins.device.pcspeaker.api.SpeakerContext;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;
import net.emustudio.plugins.device.pcxebec.api.FixedDiskContext;

/** I/O decoding and wiring of the 5160 motherboard and its expansion slots. */
final class XtBoard implements Context8086.Bus {
    private static final int[] DMA_PAGES = {-1, 2, 3, 1, -1, -1, -1, 0};

    private final PicContext pic;
    private final PitContext pit;
    private final DmaContext dma;
    private final FloppyContext floppy;
    private final FixedDiskContext fixedDisk;
    private final SpeakerContext speaker;
    final VideoContext video;
    final XtKeyboard keyboard;
    private final int switches;
    private final boolean adapterInstalled;
    private int ppiA, ppiB, ppiMode, pitPhase;

    XtBoard(int clockKhz, PicContext pic, PitContext pit, DmaContext dma, FloppyContext floppy,
            FixedDiskContext fixedDisk, VideoContext video, SpeakerContext speaker, boolean adapterInstalled) {
        this.pic = pic;
        this.pit = pit;
        this.dma = dma;
        this.floppy = floppy;
        this.fixedDisk = fixedDisk;
        this.video = video;
        this.speaker = speaker;
        this.adapterInstalled = adapterInstalled;
        // SW1-1 is open for normal boot. A zero in this bit makes the IBM BIOS repeat POST.
        switches = (video.isMonochrome() ? 0x30 : 0x20) | 0x0d;
        keyboard = new XtKeyboard(pic, clockKhz);
        video.setClockKhz(clockKhz);
        speaker.setClockKhz(clockKhz);
    }

    void reset() {
        keyboard.reset();
        ppiA = ppiB = pitPhase = 0;
        ppiMode = 0x99;
    }

    @Override public int acknowledgeInterrupt() { return pic.acknowledge(); }

    @Override public int readPort(int port) {
        if (port < 0x10) return dma.read(port);
        if (port >= 0x20 && port <= 0x21) return pic.read(port - 0x20);
        if (port >= 0x40 && port <= 0x43) return pit.read(port - 0x40);
        if (video.accepts(port)) return video.read(port);
        if (port >= 0x3f0 && port <= 0x3f7) return floppy.read(port);
        if (adapterInstalled && port >= 0x320 && port <= 0x323) return fixedDisk.read(port);
        switch (port) {
            case 0x60:
                if ((ppiMode & 0x10) == 0) return ppiA;
                return (ppiB & 0x80) != 0 ? switches : keyboard.read();
            case 0x61: return ppiB;
            case 0x62:
                int bank = ((ppiB & 8) == 0 ? switches : switches >>> 4) & 15;
                return bank | (pit.output(2) ? (ppiB & 2) != 0 ? 0x20 : 0x10 : 0);
            default: return 0xff;
        }
    }

    @Override public void writePort(int port, int value) {
        if (port < 0x10) dma.write(port, value);
        else if (port >= 0x80 && port <= 0x87) {
            int channel = DMA_PAGES[port & 7];
            if (channel >= 0) dma.setPage(channel, value);
        } else if (port >= 0x20 && port <= 0x21) pic.write(port - 0x20, value);
        else if (port >= 0x40 && port <= 0x43) pit.write(port - 0x40, value);
        else if (video.accepts(port)) video.write(port, value);
        else if (port >= 0x3f0 && port <= 0x3f7) floppy.write(port, value);
        else if (adapterInstalled && port >= 0x320 && port <= 0x323) fixedDisk.write(port, value);
        else if (port == 0x60) ppiA = value;
        else if (port == 0x61) {
            ppiB = value;
            keyboard.control(value);
            pit.gate(2, (value & 1) != 0);
        } else if (port == 0x63 && (value & 0x80) != 0) ppiMode = value;
    }

    @Override public boolean isBusRequested() { return dma.isBusRequested(); }

    @Override public void grantBusCycle() {
        dma.grantBusCycle();
        advanceDevices(1);
    }

    @Override public void advance(int cycles) {
        dma.releaseBus();
        advanceDevices(cycles);
    }

    private void advanceDevices(int cycles) {
        pitPhase += cycles;
        int ticks = pitPhase >>> 2;
        pitPhase &= 3;
        if (ticks > 0) {
            if (pit.advance(0, ticks) != 0) pic.raise(0);
            dma.refresh(pit.advance(1, ticks));
            pit.advance(2, ticks);
        }
        keyboard.advance(cycles);
        if (adapterInstalled) fixedDisk.advance();
        video.advance(cycles);
        speaker.writeData(pit.output(2));
        speaker.advance(cycles, (ppiB & 2) != 0);
    }
}
