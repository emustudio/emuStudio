/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.gui;

import net.emustudio.emulib.ui.Style;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88dcdd.CpmFormatCatalog;
import net.emustudio.plugins.device.mits88dcdd.DcddSettings;
import net.emustudio.plugins.device.mits88dcdd.TestSettings;
import net.emustudio.plugins.device.mits88dcdd.drive.DiskController;
import org.junit.Before;
import org.junit.Test;

import java.nio.file.Path;
import java.util.List;

import static net.emustudio.plugins.device.mits88dcdd.gui.DriveTableModel.*;
import static org.easymock.EasyMock.createNiceMock;
import static org.junit.Assert.*;

public class DriveTableModelTest {
    private TestSettings settings;
    private DiskController controller;
    private DriveTableModel model;

    @Before
    public void setUp() throws Exception {
        settings = new TestSettings();
        DcddSettings dcddSettings = new DcddSettings(settings);
        controller = new DiskController(createNiceMock(Context8080.class), dcddSettings);
        CpmFormatCatalog catalog = CpmFormatCatalog.load(Path.of("src/main/files/examples/altair8800/cpm-formats.yaml"));
        model = new DriveTableModel(controller, dcddSettings, catalog);
    }

    @Test
    public void testFormatIsChosenByGeometryUnlessSelected() {
        assertEquals("cpm2-simh (auto)", model.getText(0, COLUMN_CPM_FORMAT));

        model.setText(0, COLUMN_CPM_FORMAT, " cpm1-simh ");
        assertEquals("cpm1-simh", model.getText(0, COLUMN_CPM_FORMAT));
        assertEquals(List.of("cpm1-simh"), settings.values.get(DcddSettings.CPM_FORMATS));

        model.setText(0, COLUMN_CPM_FORMAT, "");
        assertEquals("cpm2-simh (auto)", model.getText(0, COLUMN_CPM_FORMAT));
    }

    @Test
    public void testUnchangedAutomaticFormatIsNotSelected() {
        model.setText(1, COLUMN_CPM_FORMAT, "cpm2-simh (auto)");
        assertNull(settings.values.get(DcddSettings.CPM_FORMATS));
    }

    @Test
    public void testUnknownFormatIsRejected() {
        try {
            model.setText(0, COLUMN_CPM_FORMAT, "unknown");
            fail("Unknown format must be rejected");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("cpm2-simh"));
        }
    }

    @Test
    public void testUnknownFormatFromSettingsIsShownAsError() throws Exception {
        settings.with(DcddSettings.CPM_FORMATS, List.of("", "unknown"));
        DcddSettings dcddSettings = new DcddSettings(settings);
        model = new DriveTableModel(controller, dcddSettings, new CpmFormatCatalog(List.of()));
        assertTrue(model.getStyle(1, COLUMN_CPM_FORMAT).contains(Style.ERROR));
        assertFalse(model.getStyle(0, COLUMN_CPM_FORMAT).contains(Style.ERROR));
        assertTrue(model.getTooltip(1, COLUMN_CPM_FORMAT).contains("not known"));
        assertEquals("", model.getTooltip(0, COLUMN_CPM_FORMAT));
        assertEquals("", model.getText(0, COLUMN_CPM_FORMAT));
    }

    @Test
    public void testGeometryIsEditable() {
        model.setText(2, COLUMN_SECTOR_SIZE, "0x80");
        model.setText(2, COLUMN_SECTORS_PER_TRACK, "26");
        assertEquals(128, controller.getDrive(2).getSectorSize());
        assertEquals(26, controller.getDrive(2).getSectorsPerTrack());
        assertEquals("", model.getText(2, COLUMN_CPM_FORMAT));
        assertTrue(model.getStyle(2, COLUMN_DRIVE).contains(Style.MUTED));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testInvalidGeometryIsRejected() {
        model.setText(0, COLUMN_SECTORS_PER_TRACK, "33");
    }
}
