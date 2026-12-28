/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.plus3;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class FloppyControllerTest {
    private static final int MOTOR = 0x1FFD;
    private static final int STATUS = 0x2FFD;
    private static final int DATA = 0x3FFD;

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();
    private boolean pagingLocked;
    private final FloppyController controller = new FloppyController(() -> pagingLocked);

    private static byte[] imageBytes(boolean extended) {
        byte[] bytes = new byte[extended ? 0x400 : 0x300];
        putAscii(bytes, 0, extended ? "EXTENDED" : "MV - CPC");
        bytes[0x30] = (byte) (extended ? 2 : 1);
        bytes[0x31] = 1;
        bytes[0x33] = 2;
        bytes[0x34] = 3;
        putAscii(bytes, 0x100, "Track-Info\r\n");
        bytes[0x115] = 2;
        bytes[0x11A] = 2;
        bytes[0x11E] = (byte) 128;
        bytes[0x122] = 1;
        bytes[0x127] = 1; // 256 bytes stored for the 128-byte extended sector.
        Arrays.fill(bytes, 0x200, 0x280, (byte) 0xA1);
        Arrays.fill(bytes, 0x280, 0x300, (byte) 0xB2);
        return bytes;
    }

    private static void putAscii(byte[] bytes, int offset, String value) {
        byte[] source = value.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(source, 0, bytes, offset, source.length);
    }

    @Test
    public void testReadsStandardDiskBySectorIdInNonDmaMode() throws IOException {
        byte[] imageBytes = imageBytes(false);
        Path path = writeImage(imageBytes);
        controller.mount(DskImage.open(path));

        assertEquals(0x80, status());
        out(0x1001, 0x08);
        command(3, 0xDF, 1);
        command(4, 0);
        assertEquals(0x70, read());
        command(0x4A, 0);
        assertArrayEquals(new int[]{0, 0, 0, 0, 0, 2, 0}, result(7));
        command(0x4A, 0);
        assertArrayEquals(new int[]{0, 0, 0, 0, 0, 1, 0}, result(7));

        out(DATA, 0x46);
        assertEquals(0x90, status());
        command(0, 0, 0, 1, 0, 2, 0x2A, 0x80);
        assertEquals(0xF0, status());
        assertData(128, 0xB2);
        assertData(128, 0xA1);
        assertEquals(0xD0, status());
        assertArrayEquals(new int[]{0x40, 0x80, 0, 0, 0, 2, 0}, result(7));
        assertEquals(0x80, status());
        assertArrayEquals(imageBytes, Files.readAllBytes(path));
    }

    @Test
    public void testReadsExtendedDiskAndPreservesWeakSectorBoundaries() throws IOException {
        DskImage image = DskImage.open(writeImage(imageBytes(true)));
        assertTrue(image.extended);
        assertEquals(2, image.cylinders);
        assertEquals(1, image.sides);
        assertTrue(image.track(1, 0).isEmpty());
        controller.mount(image);
        out(MOTOR, 0x08);
        command(0x06, 0, 0, 0, 1, 0, 1, 0, 0x80);
        assertData(128, 0xB2);
        assertArrayEquals(new int[]{0x40, 0x80, 0, 0, 0, 1, 0}, result(7));
        command(0x0F, 0, 1);
        assertEquals(0x81, status());
        command(8);
        assertArrayEquals(new int[]{0x20, 1}, result(2));
        command(0x4A, 0);
        assertArrayEquals(new int[]{0x40, 1, 0, 1, 0, 0, 0}, result(7));
    }

    @Test
    public void testProtectsMountedFileAndAbortsReadOnEject() throws IOException {
        byte[] imageBytes = imageBytes(false);
        Path path = writeImage(imageBytes);
        controller.mount(DskImage.open(path));
        out(MOTOR, 0x08);
        command(0x45, 0, 0, 0, 1, 0, 1, 0x2A, 0x80);
        assertArrayEquals(new int[]{0x40, 2, 0, 0, 0, 1, 0}, result(7));
        command(0x4D, 0, 0, 2, 0x2A, 0xE5);
        assertEquals(2, result(7)[1]);
        assertArrayEquals(imageBytes, Files.readAllBytes(path));

        command(0x46, 0, 0, 0, 1, 0, 1, 0x2A, 0x80);
        assertEquals(0xF0, status());
        controller.mount(null);
        assertEquals(0xD0, status());
        assertEquals(0x48, result(7)[0]);
        assertNull(controller.getImage());
    }

    @Test
    public void testResetKeepsMountedDiskAndClearsMotorAndCommandPhases() throws IOException {
        DskImage image = DskImage.open(writeImage(imageBytes(false)));
        controller.mount(image);
        out(MOTOR, 0x08);
        command(0x0F, 0, 1);
        out(DATA, 0x46);
        controller.reset();
        assertSame(image, controller.getImage());
        assertFalse(controller.isMotorOn());
        assertEquals(0, controller.getCylinder());
        assertEquals(0x80, status());
    }

    @Test
    public void testRejectsTruncatedAndUnrecognizedImages() throws IOException {
        Path truncated = writeImage(Arrays.copyOf(imageBytes(true), 0x210));
        assertThrows(IOException.class, () -> DskImage.open(truncated));
        Path wrongFormat = writeImage(new byte[0x100]);
        assertThrows(IOException.class, () -> DskImage.open(wrongFormat));
    }

    @Test
    public void testRejectsNonRegularDiskImagePath() {
        Path directory = temporaryFolder.getRoot().toPath();
        IOException error = assertThrows(IOException.class, () -> DskImage.open(directory));
        assertTrue(error.getMessage(), error.getMessage().contains("DSK image is missing or is not a regular file"));
    }

    @Test
    public void testDecodesFdcAndMotorAliasesWithoutClaimingOtherPorts() {
        assertTrue(controller.canRead(0x2001));
        assertTrue(controller.canRead(DATA));
        assertTrue(controller.canWrite(DATA));
        assertTrue(controller.canWrite(MOTOR));
        assertFalse(controller.canWrite(STATUS));
        assertFalse(controller.canRead(MOTOR));
        assertFalse(controller.canRead(0x2FFF));
        assertFalse(controller.canWrite(0x7FFD));

        pagingLocked = true;
        assertFalse(controller.canWrite(MOTOR));
        assertFalse(controller.canWrite(0x1001));
        assertTrue(controller.canWrite(DATA));
    }

    private Path writeImage(byte[] bytes) throws IOException {
        return Files.write(temporaryFolder.newFile().toPath(), bytes);
    }

    private void command(int... bytes) {
        for (int value : bytes) {
            out(DATA, value);
        }
    }

    private int[] result(int length) {
        int[] values = new int[length];
        for (int i = 0; i < length; i++) {
            values[i] = read();
        }
        return values;
    }

    private void assertData(int length, int value) {
        for (int i = 0; i < length; i++) {
            assertEquals(value, read());
        }
    }

    private void out(int port, int value) {
        controller.write(port, (byte) value);
    }

    private int read() {
        return Byte.toUnsignedInt(controller.read(DATA));
    }

    private int status() {
        return Byte.toUnsignedInt(controller.read(STATUS));
    }
}
