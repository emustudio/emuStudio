/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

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
import org.junit.After;
import org.junit.Test;

import static net.emustudio.plugins.device.ibmxt.Ppi8255A.*;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class XtBoardTest {
    private static final int CLOCK_KHZ = 4773;
    private static final int VIDEO_PORT = 0x3d4;

    private final Context8086 cpu = mock(Context8086.class);
    private final PicContext pic = mock(PicContext.class);
    private final PitContext pit = mock(PitContext.class);
    private final DmaContext dma = mock(DmaContext.class);
    private final FloppyContext floppy = mock(FloppyContext.class);
    private final PcDiskContext disk = mock(PcDiskContext.class);
    private final VideoContext video = mock(VideoContext.class);
    private final SpeakerContext speaker = mock(SpeakerContext.class);
    private final Object[] devices = {cpu, pic, pit, dma, floppy, disk, video, speaker};
    private final XtKeyboard keyboard = new XtKeyboard();

    @After
    public void verifyDevices() {
        verify(devices);
    }

    @Test
    public void onlyDisplayMemoryHasWaitStates() {
        expect(video.memoryWaitStates()).andReturn(5).times(2);
        XtBoard board = start(false, false);

        assertEquals(0, board.memoryWaitStates(0xb7fff));
        assertEquals(5, board.memoryWaitStates(0xb8000));
        assertEquals(5, board.memoryWaitStates(0xbbfff));
        assertEquals(0, board.memoryWaitStates(0xbc000));
    }

    @Test
    public void routesEveryDmaPicAndPitRegisterUsingControllerOffsets() {
        for (int i = 0; i < 16; i++) {
            expect(dma.read(i)).andReturn(0x10 + i);
            dma.write(i, 0x90 + i);
        }
        for (int i = 0; i < 2; i++) {
            expect(pic.read(i)).andReturn(0x20 + i);
            pic.write(i, 0xa0 + i);
        }
        for (int i = 0; i < 4; i++) {
            expect(pit.read(i)).andReturn(0x30 + i);
            pit.write(i, 0xb0 + i);
        }
        XtBoard board = start(false, false);

        assertPortRange(board, 0x00, 16, 0x10, 0x90);
        assertPortRange(board, 0x20, 2, 0x20, 0xa0);
        assertPortRange(board, 0x40, 4, 0x30, 0xb0);
        for (int port : new int[]{0x10, 0x1f, 0x22, 0x3f, 0x44}) {
            assertEquals(0xff, board.readPort(port));
            board.writePort(port, 0x57);
        }
    }

    @Test
    public void routesVideoAndDiskPortsWithTheirFullAddresses() {
        expect(video.read(VIDEO_PORT)).andReturn(0x89);
        video.write(VIDEO_PORT, 0x98);
        for (int port = 0x320; port <= 0x323; port++) {
            expect(disk.read(port)).andReturn(0x20 + port - 0x320);
            disk.write(port, 0x60 + port - 0x320);
        }
        for (int port = 0x3f0; port <= 0x3f7; port++) {
            expect(floppy.read(port)).andReturn(0x30 + port - 0x3f0);
            floppy.write(port, 0x70 + port - 0x3f0);
        }
        XtBoard board = start(false, true);

        assertPortRange(board, VIDEO_PORT, 1, 0x89, 0x98);
        assertPortRange(board, 0x320, 4, 0x20, 0x60);
        assertPortRange(board, 0x3f0, 8, 0x30, 0x70);
        for (int port : new int[]{0x31f, 0x324, 0x3ef, 0x3f8, 0xffff}) {
            assertEquals(0xff, board.readPort(port));
            board.writePort(port, 0x57);
        }
    }

    @Test
    public void leavesFixedDiskPortsUndrivenAndSkipsClockingAbsentAdapter() {
        dma.releaseBus();
        video.advance(1);
        expect(pit.output(2)).andReturn(false);
        speaker.advance(1, false, false);
        XtBoard board = start(false, false);

        for (int port = 0x320; port <= 0x323; port++) {
            assertEquals(0xff, board.readPort(port));
            board.writePort(port, 0x79);
        }
        board.advance(1);
    }

    @Test
    public void writesOnlyTheFourWiredDmaPageRegisters() {
        dma.setPage(2, 0x91);
        dma.setPage(3, 0x92);
        dma.setPage(1, 0x93);
        dma.setPage(0, 0x97);
        XtBoard board = start(false, false);

        for (int port = 0x7f; port <= 0x88; port++) {
            board.writePort(port, port + 0x10);
            assertEquals(0xff, board.readPort(port));
        }
    }

    @Test
    public void forwardsInterruptAcknowledgeAndDmaBusRequest() {
        expect(pic.acknowledge()).andReturn(0x0b).andReturn(-1);
        expect(dma.isBusRequested()).andReturn(true).andReturn(false);
        XtBoard board = start(false, false);

        assertEquals(0x0b, board.acknowledgeInterrupt());
        assertEquals(-1, board.acknowledgeInterrupt());
        assertTrue(board.isBusRequested());
        assertFalse(board.isBusRequested());
    }

    @Test
    public void readsEquipmentSwitchesOnlyOnPortCAndClearsThePortALatchWithPb7() {
        pit.gate(2, false);
        expectLastCall().times(3);
        expect(pit.output(2)).andReturn(false).times(2);
        pic.raise(1);
        XtBoard board = start(false, false);

        assertEquals(0x1d, board.readPort(0x62));
        board.writePort(0x61, 0x08);
        assertEquals(0x1e, board.readPort(0x62));
        board.writePort(0x61, 0x48);
        keyboard.enqueue(0x1e);
        keyboard.advance(1);
        assertEquals(0x1e, board.readPort(0x60));
        assertEquals(0x1e, board.readPort(0x60));
        board.writePort(0x61, 0xc8);
        assertEquals(0xc8, board.readPort(0x61));
        assertEquals(0, board.readPort(0x60));
    }

    @Test
    public void reportsRawTimerOutputAndInvertedSpeakerLineIndependentlyOnPortC() {
        pit.gate(2, true);
        pit.gate(2, false);
        pit.gate(2, false);
        expect(pit.output(2)).andReturn(true).times(2).andReturn(false).times(2);
        XtBoard board = start(true, false);

        assertEquals(0x3d, board.readPort(0x62));
        board.writePort(0x61, 0x0b);
        assertEquals(0x2f, board.readPort(0x62));
        board.writePort(0x61, 0x8a);
        assertEquals(0x1f, board.readPort(0x62));
        board.writePort(0x61, 0x88);
        assertEquals(0x1f, board.readPort(0x62));
    }

    @Test
    public void switchesPortABetweenKeyboardInputAndOutputAndClearsLatchesOnModeSet() {
        pit.gate(2, false);
        expectLastCall().times(2);
        XtBoard board = start(false, false);

        board.writePort(0x60, 0x5a);
        board.writePort(0x63, 0x09);
        assertEquals(0, board.readPort(0x60));
        board.writePort(0x63, 0x89);
        assertEquals(0, board.readPort(0x60));
        board.writePort(0x60, 0x5a);
        assertEquals(0x5a, board.readPort(0x60));
        board.writePort(0x63, 0x19);
        assertEquals(0x5a, board.readPort(0x60));
        board.writePort(0x63, 0x99);
        assertEquals(0, board.readPort(0x60));

        board.writePort(0x61, 0x80);
        assertEquals(0, board.readPort(0x60));
        board.writePort(0x63, 0x89);
        assertEquals(0, board.readPort(0x61));
        board.reset();
        assertEquals(0, board.readPort(0x61));
        assertEquals(0, board.readPort(0x60));
        board.writePort(0x63, 0x89);
        assertEquals(0, board.readPort(0x60));
    }

    @Test
    public void ticksPitEveryFourCpuCyclesAcrossDmaGrantsAndRaisesTimerAndKeyboardIrqs() {
        pit.gate(2, false);
        pit.gate(2, true);
        dma.releaseBus();
        expectLastCall().times(2);
        dma.grantBusCycle();
        expect(pit.advance(0, 1)).andReturn(1);
        pic.raise(0);
        expect(pit.advance(1, 1)).andReturn(1);
        dma.refresh(1);
        expect(pit.advance(2, 1)).andReturn(0);
        expect(pit.advance(0, 2)).andReturn(0);
        expect(pit.advance(1, 2)).andReturn(2);
        dma.refresh(2);
        expect(pit.advance(2, 2)).andReturn(0);
        pic.raise(1);
        disk.advance();
        expectLastCall().times(3);
        video.advance(3);
        video.advance(1);
        video.advance(8);
        expect(pit.output(2)).andReturn(false).andReturn(true).times(2);
        speaker.advance(3, true, false);
        speaker.advance(1, true, true);
        speaker.advance(8, true, true);
        XtBoard board = start(false, true);

        keyboard.enqueue(0x1e);
        board.writePort(0x61, 0x02);
        board.advance(3);
        assertEquals(0, board.readPort(0x60));
        board.writePort(0x61, 0x43);
        board.grantBusCycle();
        assertEquals(0x1e, board.readPort(0x60));
        board.advance(8);
    }

    @Test
    public void snapshotsBoardRegistersAndTimingWithoutReadingExpansionDevices() {
        pit.gate(2, true);
        pit.gate(2, false);
        dma.releaseBus();
        disk.advance();
        video.advance(3);
        expect(pit.output(2)).andReturn(true).times(3);
        speaker.advance(3, true, true);
        XtBoard board = start(true, true);

        board.writePort(0x61, 0xcb);
        board.advance(3);
        XtBoard.Status status = board.snapshot();

        assertTrue(status.monochrome);
        assertTrue(status.adapterInstalled);
        assertEquals(0xfd, status.switches);
        assertEquals(0xcb, status.portB);
        assertEquals(3, status.pitPhase);
        assertTrue(status.pitOutput);

        Ppi8255A ppi = board.ppi();
        assertEquals(0, ppi.peek(PORT_A, board.ppiInputPins(PORT_A)));
        assertEquals(0, ppi.outputLatch(PORT_A));
        assertEquals(0xcb, ppi.peek(PORT_B, board.ppiInputPins(PORT_B)));
        assertEquals(0x2f, ppi.peek(PORT_C, board.ppiInputPins(PORT_C)));
        assertEquals(0x99, ppi.controlWord());

        board.writePort(0x63, 0x89);
        board.writePort(0x60, 0x5a);
        assertEquals(0x5a, ppi.peek(PORT_A, board.ppiInputPins(PORT_A)));
    }

    @Test
    public void resetDiscardsFractionalPitCyclesAndQueuedKeyboardInput() {
        dma.releaseBus();
        expectLastCall().times(2);
        video.advance(3);
        video.advance(1);
        expect(pit.output(2)).andReturn(false).times(2);
        speaker.advance(3, false, false);
        speaker.advance(1, false, false);
        pit.gate(2, false);
        XtBoard board = start(false, false);

        board.advance(3);
        keyboard.enqueue(0x1e);
        board.reset();
        board.writePort(0x61, 0x40);
        board.advance(1);

        assertEquals(0, board.readPort(0x60));
    }

    @Test
    public void routesInstalledExpansionRegistersAndLeavesDetachedPortsUndriven() {
        var expansionPorts = new XtExpansionPorts();
        var registers = new int[]{0x12, 0x34, 0x56};
        XtBoard board = start(true, false, expansionPorts);

        try (var attachment = expansionPorts.attach(0x3bc, registers.length,
                new XtExpansionContext.PortDevice() {
                    @Override
                    public int read(int register) {
                        return registers[register];
                    }

                    @Override
                    public void write(int register, int data) {
                        registers[register] = data;
                    }
                })) {
            board.writePort(0x3bd, 0xaa);

            assertEquals(0x12, board.readPort(0x3bc));
            assertEquals(0xaa, board.readPort(0x3bd));
            assertEquals(0x56, board.readPort(0x3be));
            assertEquals(0xff, board.readPort(0x3bf));
        }

        assertEquals(0xff, board.readPort(0x3bc));
    }

    @Test
    public void signalsNmiOnRisingEdgesOfTheEnabled8087Interrupt() {
        Coprocessor8087 coprocessor = mock(Coprocessor8087.class);
        coprocessor.escape(0xd8, 0xc0, 0x100, 0, 0);
        expectLastCall().times(4);
        expect(coprocessor.interruptRequested()).andReturn(true).times(2).andReturn(false).andReturn(true);
        replay(coprocessor);
        cpu.signalNonMaskableInterrupt();
        expectLastCall().times(3);
        XtBoard board = start(false, false, new XtExpansionPorts(), coprocessor);

        board.escape(0xd8, 0xc0, 0x100, 0, 0);
        board.writePort(0xa0, 0x80);
        board.escape(0xd8, 0xc0, 0x100, 0, 0);
        board.writePort(0xa0, 0x00);
        board.writePort(0xaf, 0x80);
        board.escape(0xd8, 0xc0, 0x100, 0, 0);
        board.escape(0xd8, 0xc0, 0x100, 0, 0);
        board.reset();
        board.writePort(0xa0, 0x80);

        verify(coprocessor);
    }

    private XtBoard start(boolean monochrome, boolean adapterInstalled) {
        return start(monochrome, adapterInstalled, new XtExpansionPorts());
    }

    private XtBoard start(boolean monochrome, boolean adapterInstalled, XtExpansionPorts expansionPorts) {
        return start(monochrome, adapterInstalled, expansionPorts, null);
    }

    private XtBoard start(boolean monochrome, boolean adapterInstalled, XtExpansionPorts expansionPorts,
                          Coprocessor8087 coprocessor) {
        expect(video.memoryAddress()).andReturn(0xb8000);
        expect(video.memorySize()).andReturn(0x4000);
        expect(video.isMonochrome()).andReturn(monochrome);
        expect(video.decodesPort(anyInt())).andStubAnswer(() -> (int) getCurrentArgument(0) == VIDEO_PORT);
        video.setClockKhz(CLOCK_KHZ);
        speaker.setClockKhz(CLOCK_KHZ);
        replay(devices);
        XtMemory memory = new XtMemory();
        memory.attach(mock(MemoryContext.class), 640, video, new byte[0], adapterInstalled ? new byte[]{0x55} : new byte[0]);
        XtBoard board = new XtBoard(cpu, CLOCK_KHZ, memory, keyboard, expansionPorts, pic, pit, dma, floppy, disk, video, speaker,
                coprocessor);
        board.reset();
        return board;
    }

    private void assertPortRange(XtBoard board, int start, int count, int firstRead, int firstWrite) {
        for (int offset = 0; offset < count; offset++) {
            assertEquals("Port 0x" + Integer.toHexString(start + offset), firstRead + offset,
                    board.readPort(start + offset));
            board.writePort(start + offset, firstWrite + offset);
        }
    }
}
