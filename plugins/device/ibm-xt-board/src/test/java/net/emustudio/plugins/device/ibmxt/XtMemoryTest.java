/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;
import org.junit.Before;
import org.junit.Test;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class XtMemoryTest {
    private static final int RAM_END = 0xa0000;
    private static final int VIDEO_START = 0xb8000;
    private static final int VIDEO_END = 0xbc000;
    private static final int ADDRESS_SPACE = 0x100000;
    private static final int FIXED_ROM = 0xc8000;
    private static final int BIOS_START = 0xfe000;

    @SuppressWarnings("unchecked")
    private final MemoryContext<Byte> backing = mock(MemoryContext.class);
    private final XtMemory memory = new XtMemory();

    @Before
    public void mapMemory() {
        VideoContext video = mock(VideoContext.class);
        expect(video.memoryAddress()).andReturn(VIDEO_START);
        expect(video.memorySize()).andReturn(VIDEO_END - VIDEO_START);
        replay(video);
        byte[] bios = new byte[8192];
        bios[0] = 0x12;
        bios[bios.length - 1] = (byte) 0xf4;
        memory.attach(backing, video, bios, new byte[]{0x55, (byte) 0xaa});
        verify(video);
    }

    @Test
    public void readsRamAndVideoAtTheirBoundariesAndReturnsOpenBusInGaps() {
        expect(backing.read(0)).andReturn((byte) 0x11);
        expect(backing.read(RAM_END - 1)).andReturn((byte) 0x22);
        expect(backing.read(VIDEO_START)).andReturn((byte) 0x33);
        expect(backing.read(VIDEO_END - 1)).andReturn((byte) 0x44);
        replay(backing);

        assertEquals(0x11, read(0));
        assertEquals(0x22, read(RAM_END - 1));
        assertEquals(0xff, read(RAM_END));
        assertEquals(0xff, read(VIDEO_START - 1));
        assertEquals(0x33, read(VIDEO_START));
        assertEquals(0x44, read(VIDEO_END - 1));
        assertEquals(0xff, read(VIDEO_END));
        verify(backing);
    }

    @Test
    public void writesOnlyThroughTheConfiguredRamBoundary() {
        int ramEnd = 512 * 1024;
        memory.setConventionalRamKiB(512);
        backing.write(ramEnd - 1, (byte) 0x17);
        backing.write(VIDEO_START, (byte) 0x31);
        replay(backing);

        memory.write(ramEnd - 1, new Byte[]{0x17, 0x18}, 2);
        memory.write(VIDEO_START, (byte) 0x31);

        verify(backing);
    }

    @Test
    public void mapsOptionRomAndBiosWithOpenBusOnEitherSideOfTheOptionRom() {
        replay(backing);

        assertArrayEquals(new Byte[]{(byte) 0xff, 0x55, (byte) 0xaa, (byte) 0xff},
                memory.read(FIXED_ROM - 1, 4));
        assertArrayEquals(new Byte[]{(byte) 0xff, 0x12, 0x00}, memory.read(BIOS_START - 1, 3));
        assertEquals(0xf4, read(ADDRESS_SPACE - 1));
        verify(backing);
    }

    @Test
    public void remapsBiosWhenTheReplacementHasADifferentSize() {
        replay(backing);
        byte[] bios = new byte[65536];
        bios[0] = 0x23;
        bios[bios.length - 1] = 0x45;

        memory.setFirmware(bios);

        assertEquals(0xff, read(0xeffff));
        assertEquals(0x23, read(0xf0000));
        assertEquals(0x45, read(ADDRESS_SPACE - 1));
        assertEquals(0x55, read(FIXED_ROM));
        verify(backing);
    }

    @Test
    public void usesTheDisplayProvidedAddressAndSizeForMonochromeVideo() {
        VideoContext monochrome = mock(VideoContext.class);
        expect(monochrome.memoryAddress()).andReturn(0xb0000);
        expect(monochrome.memorySize()).andReturn(0x1000);
        expect(backing.read(0xb0000)).andReturn((byte) 0x37);
        backing.write(0xb0fff, (byte) 0x52);
        replay(monochrome, backing);
        memory.attach(backing, monochrome, new byte[0], new byte[0]);

        assertEquals(0x37, read(0xb0000));
        assertEquals(0xff, read(0xb1000));
        assertEquals(0xff, read(VIDEO_START));
        assertEquals(0xff, read(ADDRESS_SPACE - 1));
        memory.write(0xb0fff, (byte) 0x52);
        memory.write(0xb1000, (byte) 0x53);
        verify(monochrome, backing);
    }

    @Test
    public void writesOnlyToRamAndVideoAcrossMappedBoundaries() {
        backing.write(RAM_END - 1, (byte) 0x11);
        backing.write(VIDEO_START, (byte) 0x44);
        backing.write(VIDEO_END - 1, (byte) 0x55);
        replay(backing);

        memory.write(RAM_END - 1, new Byte[]{0x11, 0x22}, 2);
        memory.write(VIDEO_START - 1, new Byte[]{0x33, 0x44, 0x66}, 2);
        memory.write(VIDEO_END - 1, new Byte[]{0x55, 0x66}, 2);
        memory.write(FIXED_ROM, (byte) 0);
        memory.write(BIOS_START, (byte) 0);

        assertEquals(0x55, read(FIXED_ROM));
        assertEquals(0x12, read(BIOS_START));
        verify(backing);
    }

    @Test
    public void truncatesReadsAtOneMebibyteAndRejectsOutOfBoundsWritesBeforeWriting() {
        replay(backing);

        assertEquals(Byte.class, memory.getCellTypeClass());
        assertEquals(ADDRESS_SPACE, memory.getSize());
        assertArrayEquals(new Byte[]{(byte) 0xf4}, memory.read(ADDRESS_SPACE - 1, 2));
        assertArrayEquals(new Byte[0], memory.read(ADDRESS_SPACE, 2));
        assertArrayEquals(new Byte[0], memory.read(0, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> memory.read(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> memory.read(ADDRESS_SPACE));
        assertThrows(IndexOutOfBoundsException.class, () -> memory.read(ADDRESS_SPACE + 1, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> memory.write(-1, (byte) 0));
        assertThrows(IndexOutOfBoundsException.class, () -> memory.write(ADDRESS_SPACE, (byte) 0));
        assertThrows(IndexOutOfBoundsException.class,
                () -> memory.write(ADDRESS_SPACE - 1, new Byte[]{0, 1}, 2));
        assertThrows(IndexOutOfBoundsException.class, () -> memory.write(0, new Byte[]{0}, 2));
        assertThrows(IndexOutOfBoundsException.class, () -> memory.write(0, new Byte[]{0}, -1));
        verify(backing);
    }

    @Test
    public void forwardsClearAndNotificationControlsToBackingMemory() {
        MemoryContext.MemoryListener listener = mock(MemoryContext.MemoryListener.class);
        backing.addMemoryListener(listener);
        backing.setMemoryNotificationsEnabled(false);
        expect(backing.areMemoryNotificationsEnabled()).andReturn(false);
        backing.setMemoryNotificationsEnabled(true);
        expect(backing.areMemoryNotificationsEnabled()).andReturn(true);
        backing.removeMemoryListener(listener);
        backing.clear();
        replay(backing);

        memory.addMemoryListener(listener);
        memory.setMemoryNotificationsEnabled(false);
        assertFalse(memory.areMemoryNotificationsEnabled());
        memory.setMemoryNotificationsEnabled(true);
        assertTrue(memory.areMemoryNotificationsEnabled());
        memory.removeMemoryListener(listener);
        memory.clear();
        assertEquals(0xf4, read(ADDRESS_SPACE - 1));
        verify(backing);
    }

    private int read(int address) {
        return Byte.toUnsignedInt(memory.read(address));
    }
}
