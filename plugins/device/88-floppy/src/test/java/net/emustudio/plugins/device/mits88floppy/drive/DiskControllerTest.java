/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.drive;

import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88floppy.ControllerType;
import net.emustudio.plugins.device.mits88floppy.FloppySettings;
import net.emustudio.plugins.device.mits88floppy.TestSettings;
import net.emustudio.plugins.device.mits88floppy.ports.ControlPort;
import net.emustudio.plugins.device.mits88floppy.ports.DataPort;
import net.emustudio.plugins.device.mits88floppy.ports.StatusPort;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DiskControllerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private Context8080 cpu;
    private TestSettings settings;
    private DiskController controller;
    private Path image;

    @Before
    public void setUp() throws Exception {
        cpu = createMock(Context8080.class);
        settings = new TestSettings();
        image = folder.newFile("a.dsk").toPath();
        byte[] content = new byte[137 * 32 * 2];
        content[0] = 0x12;
        content[137 * 32] = 0x34;
        Files.write(image, content);
    }

    @After
    public void tearDown() {
        if (controller != null) {
            controller.destroy();
        }
    }

    private void createController() throws Exception {
        replay(cpu);
        controller = new DiskController(cpu, new FloppySettings(settings));
    }

    @Test
    public void testStatusWithoutSelectedDrive() throws Exception {
        createController();
        assertEquals(ControllerType.DCDD.noDriveStatus1, controller.readStatus());
        assertEquals(Drive.SECTOR0, controller.readControl());
        assertEquals(0, controller.readData());
        controller.writeControl(0x04);
        controller.writeData(1);
        assertTrue(controller.getCurrentDrive().isEmpty());
    }

    @Test
    public void testSelectingUnmountedDriveShowsDeadDrive() throws Exception {
        createController();
        controller.writeStatus(1);
        assertEquals(ControllerType.DCDD.noDriveStatus1, controller.readStatus());
    }

    @Test
    public void testSelectingAnotherDriveDeselectsThePrevious() throws Exception {
        createController();
        controller.mount(0, image);
        controller.mount(1, image);

        controller.writeStatus(0);
        assertTrue(controller.getDrive(0).isSelected());
        controller.writeStatus(1);

        assertFalse(controller.getDrive(0).isSelected());
        assertTrue(controller.getDrive(1).isSelected());
        assertEquals(1, controller.getCurrentDrive().orElseThrow().getIndex());

        controller.writeStatus(0x80);
        assertFalse(controller.getDrive(1).isSelected());
        assertTrue(controller.getCurrentDrive().isEmpty());
    }

    @Test
    public void testPortsIgnoreTheHighByteOfTheAddress() throws Exception {
        createController();
        controller.mount(0, image);
        StatusPort status = new StatusPort(controller);
        ControlPort control = new ControlPort(controller);
        DataPort data = new DataPort(controller);

        status.write(0x1208, (byte) 0);
        assertEquals((byte) 0xA5, (byte) status.read(0xFF08));
        control.write(0x0109, (byte) 0x01); // step in
        control.write(0x0109, (byte) 0x04); // head load
        assertEquals(0x34, (byte) data.read(0x770A));
        assertEquals((byte) 0xC3, (byte) control.read(0x3409)); // sector 1, not "true" yet
        assertEquals(1, controller.getDrive(0).getTrack());
    }

    @Test
    public void testInterruptIsSignalledOnNewSectorIfEnabledAndSupported() throws Exception {
        settings.with(FloppySettings.INTERRUPT_VECTOR, 3L);
        cpu.signalInterrupt(aryEq(new byte[]{(byte) 0xDF}));
        expectLastCall().once();
        createController();
        controller.mount(0, image);
        controller.writeStatus(0);
        controller.writeControl(0x04); // head load
        controller.readControl(); // new sector, interrupts disabled

        controller.writeControl(0x10); // enable interrupts
        controller.readControl(); // the same sector becomes "true"
        controller.readControl(); // new sector

        verify(cpu);
    }

    @Test
    public void testInterruptIsNotSignalledIfNotSupported() throws Exception {
        settings.with(FloppySettings.INTERRUPTS_SUPPORTED, false);
        createController();
        controller.mount(0, image);
        controller.writeStatus(0);
        controller.writeControl(0x14); // head load, enable interrupts
        controller.readControl();
        controller.readControl();
        controller.readControl();
        verify(cpu);
    }

    @Test
    public void testMountAndUmountUpdateSettingsAndNotify() throws Exception {
        createController();
        AtomicInteger changes = new AtomicInteger();
        controller.setChangeListener(changes::incrementAndGet);

        controller.mount(2, image);
        assertEquals(List.of(Path.of(""), Path.of(""), image), settings.values.get(FloppySettings.IMAGES));
        assertTrue(controller.getDrive(2).isMounted());

        controller.umount(2);
        assertFalse(controller.getDrive(2).isMounted());
        assertEquals(List.of(), settings.values.get(FloppySettings.IMAGES));
        assertEquals(2, changes.get());
    }

    @Test
    public void testFailedMountDoesNotChangeSettings() throws Exception {
        createController();
        try {
            controller.mount(0, folder.getRoot().toPath().resolve("missing.dsk"));
            fail("Mount must fail");
        } catch (IOException expected) {
            assertNull(settings.values.get(FloppySettings.IMAGES));
        }
    }

    @Test
    public void testSetGeometryUpdatesDriveAndSettings() throws Exception {
        createController();
        controller.setGeometry(1, 128, 26);
        assertEquals(128, controller.getDrive(1).getSectorSize());
        assertEquals(26, controller.getDrive(1).getSectorsPerTrack());
        assertEquals(List.of(137L, 128L), settings.values.get(FloppySettings.SECTOR_SIZES));
        assertEquals(List.of(32L, 26L), settings.values.get(FloppySettings.SECTORS_PER_TRACK));
    }

    @Test
    public void testWriteProtectionIsRememberedAndIgnoresGuestWrites() throws Exception {
        settings.with(FloppySettings.READ_ONLY, List.of(true));
        createController();
        controller.mount(0, image);
        writeFirstByte(0x55);
        assertEquals(0x12, Files.readAllBytes(image)[0]);

        controller.setWriteProtected(0, false);
        assertEquals(List.of(), settings.values.get(FloppySettings.READ_ONLY));
        writeFirstByte(0x55);
        assertEquals(0x55, Files.readAllBytes(image)[0]);

        controller.setWriteProtected(1, true);
        assertEquals(List.of(false, true), settings.values.get(FloppySettings.READ_ONLY));
    }

    private void writeFirstByte(int value) {
        controller.reset();
        controller.writeStatus(0);
        controller.writeControl(0x04); // head load
        controller.writeControl(0x80); // start write
        controller.writeData(value);
    }

    @Test
    public void testGeometryAndImagesAreReadFromSettings() throws Exception {
        settings.with(FloppySettings.SECTOR_SIZES, List.of(137L, 128L)).with(FloppySettings.SECTORS_PER_TRACK, List.of(32L, 26L));
        createController();
        assertEquals(137, controller.getDrive(0).getSectorSize());
        assertEquals(128, controller.getDrive(1).getSectorSize());
        assertEquals(26, controller.getDrive(1).getSectorsPerTrack());
        assertEquals(137, controller.getDrive(15).getSectorSize());
    }

    @Test
    public void testResetKeepsImagesAndDeselects() throws Exception {
        createController();
        controller.mount(0, image);
        controller.writeStatus(0);

        controller.reset();

        assertTrue(controller.getCurrentDrive().isEmpty());
        assertTrue(controller.getDrive(0).isMounted());
        assertFalse(controller.getDrive(0).isSelected());
    }

    @Test
    public void testDestroyUnmountsButKeepsSettings() throws Exception {
        createController();
        controller.mount(0, image);
        controller.destroy();
        assertFalse(controller.getDrive(0).isMounted());
        assertEquals(List.of(image), settings.values.get(FloppySettings.IMAGES));
    }
}
