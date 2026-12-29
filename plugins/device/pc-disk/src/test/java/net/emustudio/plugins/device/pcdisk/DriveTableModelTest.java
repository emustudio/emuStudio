/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk;

import net.emustudio.emulib.ui.Style;
import net.emustudio.plugins.device.pcdma.api.DmaContext;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static net.emustudio.plugins.device.pcdisk.DriveTableModel.*;
import static org.easymock.EasyMock.createNiceMock;
import static org.junit.Assert.*;

public class DriveTableModelTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();
    private final DiskDrive[] drives = {
            new DiskDrive(TestSettings.emptySettings(), 0), new DiskDrive(TestSettings.emptySettings(), 1)
    };
    private final FixedDiskController controller = new FixedDiskController(drives);
    private final List<String> changes = new ArrayList<>();
    private final DriveTableModel model = new DriveTableModel(controller, drives,
            (drive, protect) -> changes.add(drive.name + " " + protect));
    private Path image;

    @Before
    public void setUp() throws Exception {
        image = temporary.newFile("dos.img").toPath();
        try (RandomAccessFile file = new RandomAccessFile(image.toFile(), "rw")) {
            file.setLength((long) DiskGeometry.XEBEC_5.sectors * DiskDrive.SECTOR_BYTES);
        }
        drives[1].selectMedia(image, true);
    }

    @After
    public void tearDown() {
        drives[1].close();
    }

    @Test
    public void imageIsShownByNameWithFullPathInTooltip() {
        assertEquals("dos.img", model.getCell(1, COLUMN_IMAGE).getText());
        assertEquals(image.toString(), model.getCell(1, COLUMN_IMAGE).getTooltip());
        assertEquals("", model.getCell(0, COLUMN_IMAGE).getText());
        assertEquals("", model.getCell(0, COLUMN_IMAGE).getTooltip());
    }

    @Test
    public void checkBoxAsksForWriteProtectionOfItsDrive() {
        assertEquals("false", model.getCell(0, COLUMN_WRITE_PROTECT).getText());
        assertEquals("true", model.getCell(1, COLUMN_WRITE_PROTECT).getText());

        model.edit(1, COLUMN_WRITE_PROTECT, "false");
        model.edit(0, COLUMN_WRITE_PROTECT, "true");

        assertEquals(List.of("Drive 1 false", "Drive 0 true"), changes);
        assertEquals("true", model.getCell(1, COLUMN_WRITE_PROTECT).getText()); // the drive did not change
    }

    @Test
    public void busyDriveIsHighlighted() {
        assertEquals(Set.of(), model.getCell(1, COLUMN_DRIVE).getStyle());
        select(1);
        assertEquals(Set.of(Style.MUTED), model.getCell(0, COLUMN_DRIVE).getStyle());
        assertEquals(Set.of(Style.HIGHLIGHT), model.getCell(1, COLUMN_DRIVE).getStyle());
    }

    // Test Drive Ready leaves the controller busy until its completion byte is read
    private void select(int drive) {
        controller.attach(createNiceMock(DmaContext.class), null, null, 5, 3, new byte[0]);
        controller.write(0x322, 0);
        for (int value : new int[]{0, drive << 5, 0, 0, 0, 0}) {
            controller.write(0x320, value);
        }
    }
}
