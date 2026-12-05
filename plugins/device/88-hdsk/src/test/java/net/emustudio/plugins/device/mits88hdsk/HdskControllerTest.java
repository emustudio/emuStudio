/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.easymock.EasyMock.anyInt;
import static org.easymock.EasyMock.createMock;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.expectLastCall;
import static org.easymock.EasyMock.replay;
import static org.easymock.EasyMock.verify;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class HdskControllerTest {
    private MemoryContext<Byte> memory;
    private HdskController controller;
    private Path image;

    @SuppressWarnings("unchecked")
    @Before
    public void setUp() throws Exception {
        memory = createMock(MemoryContext.class);
        controller = new HdskController(memory);
        image = Files.createTempFile("hdsk", ".img");
        controller.attach(0, image);
    }

    @After
    public void tearDown() throws Exception {
        controller.close();
        Files.deleteIfExists(image);
    }

    @Test
    public void readsSectorIntoDmaMemory() throws Exception {
        byte[] sector = new byte[128];
        for (int i = 0; i < sector.length; i++) {
            sector[i] = (byte) i;
        }
        Files.write(image, sector);

        expect(memory.getSize()).andReturn(0x10000);
        for (int i = 0; i < sector.length; i++) {
            memory.write(0x100 + i, sector[i]);
            expectLastCall();
        }
        replay(memory);

        command(HdskController.READ, 0, 0, 0, 0x100);
        assertEquals(HdskController.OK, controller.readData(HdskController.PORT).byteValue());
        verify(memory);
    }

    @Test
    public void writesDmaMemoryToSector() throws Exception {
        expect(memory.getSize()).andReturn(0x10000);
        for (int i = 0; i < 128; i++) {
            expect(memory.read(0x200 + i)).andReturn((byte) (255 - i));
        }
        replay(memory);

        command(HdskController.WRITE, 0, 0, 0, 0x200);
        assertEquals(HdskController.OK, controller.readData(HdskController.PORT).byteValue());

        byte[] expected = new byte[128];
        for (int i = 0; i < expected.length; i++) {
            expected[i] = (byte) (255 - i);
        }
        assertArrayEquals(expected, Files.readAllBytes(image));
        verify(memory);
    }

    @Test
    public void returnsSimhParameterBlock() {
        replay(memory);
        controller.writeData(HdskController.PORT, (HdskController.PARAM) & 0xFF);
        controller.writeData(HdskController.PORT, 0);

        byte[] actual = new byte[19];
        for (int i = 0; i < actual.length; i++) {
            actual[i] = controller.readData(HdskController.PORT).byteValue();
        }

        assertArrayEquals(new byte[]{32, 0, 5, 31, 1, (byte) 0xF9, 7, (byte) 0xFF, 3,
                (byte) 0xFF, 0, 0, 0, 6, 0, 0, 0, (byte) 0x80, 0}, actual);
    }

    @Test
    public void returnsErrorForUnattachedDrive() {
        replay(memory);
        command(HdskController.READ, 1, 0, 0, 0);
        assertEquals(HdskController.ERROR, controller.readData(HdskController.PORT).byteValue());
    }

    private void command(int operation, int drive, int sector, int track, int dma) {
        controller.writeData(HdskController.PORT, (operation) & 0xFF);
        controller.writeData(HdskController.PORT, (drive) & 0xFF);
        controller.writeData(HdskController.PORT, (sector) & 0xFF);
        controller.writeData(HdskController.PORT, (track) & 0xFF);
        controller.writeData(HdskController.PORT, ((track >>> 8)) & 0xFF);
        controller.writeData(HdskController.PORT, (dma) & 0xFF);
        controller.writeData(HdskController.PORT, ((dma >>> 8)) & 0xFF);
    }
}
