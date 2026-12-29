/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import net.emustudio.emulib.ui.Style;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static net.emustudio.plugins.device.pcfloppy.DriveTableModel.*;
import static org.junit.Assert.*;

public class DriveTableModelTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();
    private final DiskDrive[] drives = {
            new DiskDrive(TestSettings.emptySettings(), 0), new DiskDrive(TestSettings.emptySettings(), 1)
    };
    private final FloppyController controller = new FloppyController(drives);
    private final List<String> changes = new ArrayList<>();
    private final DriveTableModel model = new DriveTableModel(controller, drives,
            (drive, protect) -> changes.add(drive.name + protect));
    private Path image;

    @Before
    public void setUp() throws Exception {
        image = Files.write(temporary.newFile("dos.img").toPath(), new byte[160 * 1024]);
        drives[1].selectMedia(image, false);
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
        assertEquals("true", model.getCell(0, COLUMN_WRITE_PROTECT).getText());
        assertEquals("false", model.getCell(1, COLUMN_WRITE_PROTECT).getText());

        model.edit(1, COLUMN_WRITE_PROTECT, "true");
        model.edit(0, COLUMN_WRITE_PROTECT, "false");

        assertEquals(List.of("B:true", "A:false"), changes);
        assertEquals("false", model.getCell(1, COLUMN_WRITE_PROTECT).getText()); // the drive did not change
    }

    @Test
    public void driveWithRunningMotorIsHighlighted() {
        controller.write(0x3f2, 0x24); // motor of B:, drive A: selected
        assertEquals(Set.of(Style.MUTED), model.getCell(0, COLUMN_DRIVE).getStyle());
        assertEquals(Set.of(Style.HIGHLIGHT), model.getCell(1, COLUMN_DRIVE).getStyle());
    }
}
