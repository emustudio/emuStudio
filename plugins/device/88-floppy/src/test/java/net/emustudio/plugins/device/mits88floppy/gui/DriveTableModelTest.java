/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.gui;

import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88floppy.FloppySettings;
import net.emustudio.plugins.device.mits88floppy.TestSettings;
import net.emustudio.plugins.device.mits88floppy.drive.DiskController;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;

import static net.emustudio.plugins.device.mits88floppy.gui.DriveTableModel.*;
import static org.easymock.EasyMock.createNiceMock;
import static org.junit.Assert.*;

public class DriveTableModelTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private DiskController controller;
    private DriveTableModel model;
    private int edits;

    @Before
    public void setUp() throws Exception {
        controller = new DiskController(createNiceMock(Context8080.class), new FloppySettings(new TestSettings()));
        model = new DriveTableModel(controller, () -> edits++);
    }

    @Test
    public void testWriteProtectionIsChangedInTable() {
        model.edit(2, COLUMN_WRITE_PROTECT, "true");
        assertTrue(controller.getDrive(2).isWriteProtected());
        assertEquals("true", model.getCell(2, COLUMN_WRITE_PROTECT).getText());
        assertEquals("false", model.getCell(1, COLUMN_WRITE_PROTECT).getText());
        assertEquals(1, edits);

        model.edit(2, COLUMN_WRITE_PROTECT, "false");
        assertFalse(controller.getDrive(2).isWriteProtected());
    }

    @Test
    public void testImageIsShownByNameWithFullPathInTooltip() throws Exception {
        Path image = Files.write(folder.newFile("a.dsk").toPath(), new byte[137 * 32]);
        controller.mount(0, image);
        try {
            assertEquals("a.dsk", model.getCell(0, COLUMN_IMAGE).getText());
            assertEquals(image.toString(), model.getCell(0, COLUMN_IMAGE).getTooltip());

            controller.setWriteProtected(0, true);
            assertEquals("a.dsk", model.getCell(0, COLUMN_IMAGE).getText());
        } finally {
            controller.umount(0);
        }
    }
}
