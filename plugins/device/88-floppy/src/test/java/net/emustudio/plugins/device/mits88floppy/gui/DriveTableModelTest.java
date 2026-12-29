/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.gui;

import net.emustudio.emulib.ui.Style;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88floppy.CpmFormatCatalog;
import net.emustudio.plugins.device.mits88floppy.FloppySettings;
import net.emustudio.plugins.device.mits88floppy.TestSettings;
import net.emustudio.plugins.device.mits88floppy.drive.DiskController;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static net.emustudio.plugins.device.mits88floppy.gui.DriveTableModel.*;
import static org.easymock.EasyMock.createNiceMock;
import static org.junit.Assert.*;

public class DriveTableModelTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private TestSettings settings;
    private DiskController controller;
    private DriveTableModel model;
    private int edits;

    @Before
    public void setUp() throws Exception {
        settings = new TestSettings();
        createModel();
    }

    private void createModel() throws Exception {
        FloppySettings floppySettings = new FloppySettings(settings);
        controller = new DiskController(createNiceMock(Context8080.class), floppySettings);
        CpmFormatCatalog catalog = CpmFormatCatalog.load(Path.of("src/main/files/config/88-floppy/cpm-formats.yaml"));
        model = new DriveTableModel(controller, floppySettings, catalog, () -> edits++);
    }

    @Test
    public void testFormatIsChosenByGeometryUnlessSelected() {
        assertEquals("cpm2-simh (auto)", model.getText(0, COLUMN_CPM_FORMAT));

        model.setText(0, COLUMN_CPM_FORMAT, "cpm1-simh");
        assertEquals("cpm1-simh", model.getText(0, COLUMN_CPM_FORMAT));
        assertEquals(List.of("cpm1-simh"), settings.values.get(FloppySettings.CPM_FORMATS));

        model.setText(0, COLUMN_CPM_FORMAT, "cpm2-simh (auto)");
        assertEquals("cpm2-simh (auto)", model.getText(0, COLUMN_CPM_FORMAT));
    }

    @Test
    public void testUnchangedAutomaticFormatIsNotSelected() {
        model.setText(1, COLUMN_CPM_FORMAT, "cpm2-simh (auto)");
        assertNull(settings.values.get(FloppySettings.CPM_FORMATS));
    }

    @Test
    public void testUnknownFormatIsRejected() {
        try {
            model.setText(0, COLUMN_CPM_FORMAT, "unknown");
            fail("Unknown format must be rejected");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("unknown"));
        }
    }

    @Test
    public void testUnknownFormatFromSettingsIsShownAsError() throws Exception {
        settings.with(FloppySettings.CPM_FORMATS, List.of("", "unknown"));
        FloppySettings floppySettings = new FloppySettings(settings);
        model = new DriveTableModel(controller, floppySettings, new CpmFormatCatalog(List.of()), () -> {
        });
        assertTrue(model.getStyle(1, COLUMN_CPM_FORMAT).contains(Style.ERROR));
        assertFalse(model.getStyle(0, COLUMN_CPM_FORMAT).contains(Style.ERROR));
        assertEquals("none (auto)", model.getText(0, COLUMN_CPM_FORMAT));
        assertEquals(List.of("none (auto)"), model.getChoices(1, COLUMN_CPM_FORMAT));
    }

    @Test
    public void testAcceptedEditIsAnnounced() {
        model.setText(0, COLUMN_CPM_FORMAT, "cpm1-simh");
        model.setText(0, COLUMN_SECTORS_PER_TRACK, "16");
        assertEquals(2, edits);

        assertThrows(IllegalArgumentException.class, () -> model.setText(0, COLUMN_CPM_FORMAT, "unknown"));
        assertEquals(2, edits);
    }

    @Test
    public void testFormatIsChosenFromAutomaticAndKnownFormats() {
        model.setText(0, COLUMN_CPM_FORMAT, "cpm1-simh");

        List<String> choices = model.getChoices(0, COLUMN_CPM_FORMAT);
        assertEquals("cpm2-simh (auto)", choices.get(0));
        assertTrue(choices.containsAll(List.of("cpm1-simh", "cpm2-simh", "cpm3-altair8-deramp")));
        assertEquals(List.of(), model.getChoices(0, COLUMN_SECTOR_SIZE));
    }

    @Test
    public void testGeometryIsEditable() {
        model.setText(2, COLUMN_SECTOR_SIZE, "0x80");
        model.setText(2, COLUMN_SECTORS_PER_TRACK, "26");
        assertEquals(128, controller.getDrive(2).getSectorSize());
        assertEquals(26, controller.getDrive(2).getSectorsPerTrack());
        assertEquals("none (auto)", model.getText(2, COLUMN_CPM_FORMAT));
        assertTrue(model.getStyle(2, COLUMN_DRIVE).contains(Style.MUTED));
    }

    @Test
    public void testImageIsShownByNameWithFullPathInTooltip() throws Exception {
        Path image = Files.write(folder.newFile("a.dsk").toPath(), new byte[137 * 32]);
        controller.mount(0, image);
        controller.setWriteProtected(0, true);
        try {
            assertEquals("a.dsk (read-only)", model.getText(0, COLUMN_IMAGE));
            assertEquals(image + " (read-only)", model.getTooltip(0, COLUMN_IMAGE));
        } finally {
            controller.umount(0);
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void testInvalidGeometryIsRejected() {
        model.setText(0, COLUMN_SECTORS_PER_TRACK, "33");
    }

    @Test
    public void testMinidiskGeometryIsFixedAndSelectsMinidiskFormat() throws Exception {
        settings.with(FloppySettings.CONTROLLER_TYPE, "MDS").with(FloppySettings.SECTORS_PER_TRACK, List.of(32L));
        createModel();
        assertEquals("16", model.getText(0, COLUMN_SECTORS_PER_TRACK));
        assertFalse(model.isEditable(0, COLUMN_SECTOR_SIZE));
        assertFalse(model.isEditable(0, COLUMN_SECTORS_PER_TRACK));
        assertTrue(model.isEditable(0, COLUMN_CPM_FORMAT));
        assertEquals("cpm2-altair-minidisk-deramp (auto)", model.getText(0, COLUMN_CPM_FORMAT));
    }
}
