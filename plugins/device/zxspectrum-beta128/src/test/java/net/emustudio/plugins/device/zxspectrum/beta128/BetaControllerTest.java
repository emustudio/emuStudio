/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.beta128;

import net.emustudio.plugins.device.zxspectrum.beta128.disk.TrdImage;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;

import static net.emustudio.plugins.device.zxspectrum.beta128.BetaController.*;
import static org.junit.Assert.*;

public class BetaControllerTest {
    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void transfersAndPersistsSectorOnSelectedCylinderSideAndDrive() throws Exception {
        Path path = temp.getRoot().toPath().resolve("disk.trd");
        TrdImage.create(path, 80, 2, "TEST");
        BetaController controller = new BetaController();
        controller.mount(path);
        try {
            controller.writeData(SYSTEM_PORT, 0x2C); // Drive A, head 1
            controller.writeData(DATA_PORT, 7);
            controller.writeData(STATUS_PORT, 0x10); // Seek
            assertEquals(1, controller.readData(STATUS_PORT) & 1);
            controller.passedCycles(7 * 21_000);
            assertEquals(0x80, (int) controller.readData(SYSTEM_PORT));
            assertEquals(7, (int) controller.readData(TRACK_PORT));

            controller.writeData(SECTOR_PORT, 4);
            controller.writeData(STATUS_PORT, 0xA0); // Write sector
            assertEquals(0, (int) controller.readData(SYSTEM_PORT));
            controller.writeData(SECTOR_PORT, 5);
            assertEquals(4, (int) controller.readData(SECTOR_PORT));
            for (int i = 0; i < TrdImage.SECTOR_SIZE; i++) {
                controller.passedCycles(112);
                assertEquals(0x40, (int) controller.readData(SYSTEM_PORT));
                controller.writeData(DATA_PORT, i ^ 0xAA);
            }
            assertEquals(0x80, (int) controller.readData(SYSTEM_PORT));
            assertEquals(0, (int) controller.readData(STATUS_PORT));
            assertEquals(0, (int) controller.readData(SYSTEM_PORT));

            controller.writeData(STATUS_PORT, 0x80); // Read sector
            for (int i = 0; i < TrdImage.SECTOR_SIZE; i++) {
                controller.passedCycles(112);
                assertEquals(0x40, (int) controller.readData(SYSTEM_PORT));
                assertEquals(i ^ 0xAA, (int) controller.readData(DATA_PORT));
            }
            assertEquals(0x80, (int) controller.readData(SYSTEM_PORT));
            controller.writeData(SYSTEM_PORT, 0x2D); // Empty drive B
            controller.writeData(STATUS_PORT, 0x80);
            assertEquals(0x90, (int) controller.readData(STATUS_PORT));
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
    public void forcingInterruptCancelsPartialWrite() throws Exception {
        Path path = temp.getRoot().toPath().resolve("disk.trd");
        TrdImage.create(path, 40, 1, "TEST");
        BetaController controller = new BetaController();
        controller.mount(path);
        try {
            controller.writeData(SECTOR_PORT, 11);
            controller.writeData(STATUS_PORT, 0xA0);
            controller.passedCycles(112);
            controller.writeData(DATA_PORT, 128);
            controller.writeData(STATUS_PORT, 0xD8);
            assertEquals(0x80, (int) controller.readData(SYSTEM_PORT));
            assertEquals(0, (int) controller.readData(STATUS_PORT));
        } finally {
            controller.eject();
        }
        try (TrdImage disk = TrdImage.open(path, false)) {
            assertArrayEquals(new byte[256], disk.readSector(0, 0, 11));
        }
    }

    @Test
    public void replacingMediaDuringWriteReportsAnErrorWithoutChangingEitherImage() throws Exception {
        Path first = temp.getRoot().toPath().resolve("first.trd");
        Path second = temp.getRoot().toPath().resolve("second.trd");
        TrdImage.create(first, 80, 2, "FIRST");
        TrdImage.create(second, 80, 2, "SECOND");
        BetaController controller = new BetaController();
        controller.mount(first);
        try {
            controller.writeData(SECTOR_PORT, 11);
            controller.writeData(STATUS_PORT, 0xA0);
            controller.passedCycles(112);
            controller.writeData(DATA_PORT, 128);

            controller.mount(second);
            assertEquals(0x80, (int) controller.readData(SYSTEM_PORT));
            assertEquals(0x10, (int) controller.readData(STATUS_PORT));
        } finally {
            controller.eject();
        }
        try (TrdImage ejected = TrdImage.open(first, false); TrdImage replacement = TrdImage.open(second, false)) {
            assertArrayEquals(new byte[256], ejected.readSector(0, 0, 11));
            assertArrayEquals(new byte[256], replacement.readSector(0, 0, 11));
        }
    }

    @Test
    public void trDosRomPagesOnOpcodeFetchOnlyWithBasicSelected() throws Exception {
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
        assertEquals(45, rom.readRom(0x3D13));
        rom.opcodeFetch(0x3FFF, true);
        assertTrue(rom.isActive());
        rom.opcodeFetch(0x4000, true);
        assertFalse(rom.isActive());
        rom.opcodeFetch(0x3D13, true);
        rom.reset();
        assertFalse(rom.isActive());
    }
}
