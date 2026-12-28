/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.beta128;

import net.emustudio.plugins.device.zxspectrum.beta128.disk.TrdImage;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;

import static net.emustudio.plugins.device.zxspectrum.beta128.BetaController.DATA_PORT;
import static net.emustudio.plugins.device.zxspectrum.beta128.BetaController.SECTOR_PORT;
import static net.emustudio.plugins.device.zxspectrum.beta128.BetaController.STATUS_PORT;
import static net.emustudio.plugins.device.zxspectrum.beta128.BetaController.SYSTEM_PORT;
import static net.emustudio.plugins.device.zxspectrum.beta128.BetaController.TRACK_PORT;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BetaControllerTest {
    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void testTransfersAndPersistsSectorOnSelectedCylinderSideAndDrive() throws Exception {
        Path path = temp.getRoot().toPath().resolve("disk.trd");
        TrdImage.create(path, 80, 2, "TEST");
        BetaController controller = new BetaController(() -> true);
        controller.mount(path);
        try {
            out(controller, SYSTEM_PORT, 0x2C); // Drive A, head 1
            out(controller, DATA_PORT, 7);
            out(controller, STATUS_PORT, 0x10); // Seek
            assertEquals(1, in(controller, STATUS_PORT) & 1);
            controller.passedCycles(7 * 21_000);
            assertEquals(0x80, in(controller, SYSTEM_PORT));
            assertEquals(7, in(controller, TRACK_PORT));

            out(controller, SECTOR_PORT, 4);
            out(controller, STATUS_PORT, 0xA0); // Write sector
            assertEquals(0, in(controller, SYSTEM_PORT));
            out(controller, SECTOR_PORT, 5);
            assertEquals(4, in(controller, SECTOR_PORT));
            for (int i = 0; i < TrdImage.SECTOR_SIZE; i++) {
                controller.passedCycles(112);
                assertEquals(0x40, in(controller, SYSTEM_PORT));
                out(controller, DATA_PORT, i ^ 0xAA);
            }
            assertEquals(0x80, in(controller, SYSTEM_PORT));
            assertEquals(0, in(controller, STATUS_PORT));
            assertEquals(0, in(controller, SYSTEM_PORT));

            out(controller, STATUS_PORT, 0x80); // Read sector
            for (int i = 0; i < TrdImage.SECTOR_SIZE; i++) {
                controller.passedCycles(112);
                assertEquals(0x40, in(controller, SYSTEM_PORT));
                assertEquals(i ^ 0xAA, in(controller, DATA_PORT));
            }
            assertEquals(0x80, in(controller, SYSTEM_PORT));
            out(controller, SYSTEM_PORT, 0x2D); // Empty drive B
            out(controller, STATUS_PORT, 0x80);
            assertEquals(0x90, in(controller, STATUS_PORT));
        } finally {
            controller.eject();
        }
        try (TrdImage disk = TrdImage.open(path, false)) {
            byte[] written = disk.readSector(7, 1, 4);
            for (int i = 0; i < written.length; i++) {
                assertEquals(i ^ 0xAA, Byte.toUnsignedInt(written[i]));
            }
            assertArrayEquals(new byte[256], disk.readSector(7, 0, 4));
        }
    }

    @Test
    public void testForcingInterruptCancelsPartialWrite() throws Exception {
        Path path = temp.getRoot().toPath().resolve("disk.trd");
        TrdImage.create(path, 40, 1, "TEST");
        BetaController controller = new BetaController(() -> true);
        controller.mount(path);
        try {
            out(controller, SECTOR_PORT, 11);
            out(controller, STATUS_PORT, 0xA0);
            controller.passedCycles(112);
            out(controller, DATA_PORT, 128);
            out(controller, STATUS_PORT, 0xD8);
            assertEquals(0x80, in(controller, SYSTEM_PORT));
            assertEquals(0, in(controller, STATUS_PORT));
        } finally {
            controller.eject();
        }
        try (TrdImage disk = TrdImage.open(path, false)) {
            assertArrayEquals(new byte[256], disk.readSector(0, 0, 11));
        }
    }

    @Test
    public void testReplacingMediaDuringWriteReportsAnErrorWithoutChangingEitherImage() throws Exception {
        Path first = temp.getRoot().toPath().resolve("first.trd");
        Path second = temp.getRoot().toPath().resolve("second.trd");
        TrdImage.create(first, 80, 2, "FIRST");
        TrdImage.create(second, 80, 2, "SECOND");
        BetaController controller = new BetaController(() -> true);
        controller.mount(first);
        try {
            out(controller, SECTOR_PORT, 11);
            out(controller, STATUS_PORT, 0xA0);
            controller.passedCycles(112);
            out(controller, DATA_PORT, 128);

            controller.mount(second);
            assertEquals(0x80, in(controller, SYSTEM_PORT));
            assertEquals(0x10, in(controller, STATUS_PORT));
        } finally {
            controller.eject();
        }
        try (TrdImage ejected = TrdImage.open(first, false); TrdImage replacement = TrdImage.open(second, false)) {
            assertArrayEquals(new byte[256], ejected.readSector(0, 0, 11));
            assertArrayEquals(new byte[256], replacement.readSector(0, 0, 11));
        }
    }

    @Test
    public void testTrDosRomPagesOnOpcodeFetchOnlyWithBasicSelected() throws Exception {
        Path path = temp.getRoot().toPath().resolve("trdos.rom");
        byte[] source = new byte[16384];
        source[0x3D13] = 45;
        Files.write(path, source);
        TrDosRom rom = new TrDosRom(path);
        rom.opcodeFetch(0x3D13, false);
        assertFalse(rom.isActive());
        rom.opcodeFetch(0x3C13, true);
        assertFalse(rom.isActive());
        rom.opcodeFetch(0x3D13, true);
        assertTrue(rom.isActive());
        assertEquals(45, rom.read(0x3D13));
        rom.opcodeFetch(0x3FFF, true);
        assertTrue(rom.isActive());
        rom.opcodeFetch(0x4000, true);
        assertFalse(rom.isActive());
        rom.opcodeFetch(0x3D13, true);
        rom.reset();
        assertFalse(rom.isActive());
    }

    private static int in(BetaController controller, int port) {
        return Byte.toUnsignedInt(controller.read(port));
    }

    private static void out(BetaController controller, int port, int value) {
        controller.write(port, (byte) value);
    }
}
