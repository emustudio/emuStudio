/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class TapeCodeTest {
    private static final int BASIC = 0;
    private static final int CODE = 3;
    private static final byte[] TZX = {'Z', 'X', 'T', 'a', 'p', 'e', '!', 0x1A, 1, 20};

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private final MemoryContextImpl memory = new MemoryContextImpl(2, 0xC000);
    private final MemoryImage image = new MemoryImage(memory);

    @Test
    public void testAllCodeFilesOfTapAreLoadedIntoTheBank() throws IOException {
        load("game.TAP",
                tap(header(BASIC, 0x8000, 2)), tap(data(7, 7)),
                tap(header(CODE, 0x8000, 3)), tap(data(1, 2, 3)),
                tap(data(8, 8)), // no header
                tap(header(CODE, 0x9000, 1)), tap(data(4))
        );

        assertCells(1, 0x8000, 1, 2, 3, 0);
        assertCells(1, 0x9000, 4, 0);
        assertCells(0, 0x8000, 0);
        assertCells(1, 0, 0);
        assertTrue(MemoryImage.hasAddresses(Path.of("game.TAP")));
    }

    @Test
    public void testStandardAndTurboBlocksOfTzxAreLoaded() throws IOException {
        load("game.tzx", TZX,
                bytes(0x30, 2, 'h', 'i'), // text description
                bytes(0x12, 0x78, 0x08, 10, 0), // tone
                standard(header(CODE, 0x8000, 2)), standard(data(1, 2)),
                bytes(0x20, 100, 0), // pause
                turbo(8, header(CODE, 0x9000, 1)), turbo(8, data(3))
        );

        assertCells(1, 0x8000, 1, 2, 0);
        assertCells(1, 0x9000, 3, 0);
    }

    @Test
    public void testInvalidTapeIsNotLoadedAtAll() {
        byte[] wrongChecksum = data(9);
        wrongChecksum[wrongChecksum.length - 1] ^= 1;
        byte[] shortHeader = {0, 0};

        assertNotLoaded("wrong checksum", "a.tap", tap(header(CODE, 0x9000, 1)), tap(wrongChecksum));
        assertNotLoaded("header says 3", "a.tap", tap(header(CODE, 0x9000, 3)), tap(data(1, 2)));
        assertNotLoaded("header of a wrong size", "a.tap", tap(shortHeader));
        assertNotLoaded("does not fit", "a.tap", tap(header(CODE, 0xFFFF, 2)), tap(data(1, 2)));
        assertNotLoaded("incomplete block", "a.tzx", turbo(7, header(CODE, 0x9000, 1)));
        assertNotLoaded("0x23", "a.tzx", bytes(0x23, 0xFF, 0xFF)); // jump back
        assertNotLoaded("0x14", "a.tzx", bytes(0x14, 1, 0, 1, 0, 8, 0, 0, 1, 0, 0, 5)); // pure data
    }

    @Test
    public void testTapeWithoutCodeIsRefused() {
        IOException e = assertThrows(IOException.class,
                () -> load("basic.tap", tap(header(BASIC, 10, 1)), tap(data(1))));

        assertTrue(e.getMessage(), e.getMessage().contains("no CODE"));
    }

    // A valid CODE file precedes the blocks
    private void assertNotLoaded(String message, String name, byte[]... blocks) {
        boolean tzx = name.endsWith("tzx");
        byte[] header = header(CODE, 0x8000, 1);
        byte[] data = data(1);
        ByteArrayOutputStream tape = new ByteArrayOutputStream();
        tape.writeBytes(tzx ? TZX : new byte[0]);
        tape.writeBytes(tzx ? standard(header) : tap(header));
        tape.writeBytes(tzx ? standard(data) : tap(data));
        for (byte[] block : blocks) {
            tape.writeBytes(block);
        }

        IOException e = assertThrows(message, IOException.class, () -> load(name, tape.toByteArray()));

        assertTrue(e.getMessage(), e.getMessage().contains(message));
        assertCells(1, 0x8000, 0);
    }

    private void load(String name, byte[]... parts) throws IOException {
        ByteArrayOutputStream tape = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            tape.write(part);
        }
        image.load(Files.write(folder.getRoot().toPath().resolve(name), tape.toByteArray()), 1, 0);
    }

    private void assertCells(int bank, int address, int... expected) {
        for (int i = 0; i < expected.length; i++) {
            assertEquals("cell " + (address + i), expected[i], memory.peekBank(bank, address + i));
        }
    }

    private static byte[] header(int type, int parameter, int length) {
        return packet(0, little(17).put((byte) type).put("name      ".getBytes(StandardCharsets.US_ASCII))
                .putShort((short) length).putShort((short) parameter).putShort((short) 0x8000).array());
    }

    private static byte[] data(int... values) {
        return packet(0xFF, bytes(values));
    }

    private static byte[] packet(int flag, byte[] content) {
        byte[] packet = little(content.length + 2).put((byte) flag).put(content).array();
        for (int i = 0; i < packet.length - 1; i++) {
            packet[packet.length - 1] ^= packet[i];
        }
        return packet;
    }

    private static byte[] tap(byte[] packet) {
        return little(packet.length + 2).putShort((short) packet.length).put(packet).array();
    }

    private static byte[] standard(byte[] packet) {
        return little(packet.length + 5).put((byte) 0x10).putShort((short) 1000).putShort((short) packet.length)
                .put(packet).array();
    }

    private static byte[] turbo(int usedBits, byte[] packet) {
        return little(packet.length + 19).put((byte) 0x11).put(new byte[12]).put((byte) usedBits).putShort((short) 0)
                .putShort((short) packet.length).put((byte) 0).put(packet).array();
    }

    private static byte[] bytes(int... values) {
        byte[] bytes = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            bytes[i] = (byte) values[i];
        }
        return bytes;
    }

    private static ByteBuffer little(int size) {
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
    }
}
