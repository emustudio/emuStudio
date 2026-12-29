/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.gui;

import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88floppy.CpmFormatCatalog;
import net.emustudio.plugins.device.mits88floppy.FloppySettings;
import net.emustudio.plugins.device.mits88floppy.TestSettings;
import net.emustudio.plugins.device.mits88floppy.drive.DiskController;
import net.emustudio.plugins.device.mits88floppy.drive.Drive;
import org.junit.Before;
import org.junit.Test;

import java.nio.file.Path;
import java.util.List;

import static net.emustudio.plugins.device.mits88floppy.gui.DriveFormats.AUTOMATIC;
import static org.easymock.EasyMock.createNiceMock;
import static org.junit.Assert.*;

public class DriveFormatsTest {
    private TestSettings settings;
    private DiskController controller;
    private Drive drive;
    private DriveFormats formats;

    @Before
    public void setUp() throws Exception {
        settings = new TestSettings();
        create();
    }

    private void create() throws Exception {
        FloppySettings floppySettings = new FloppySettings(settings);
        controller = new DiskController(createNiceMock(Context8080.class), floppySettings);
        drive = controller.getDrive(0);
        formats = new DriveFormats(
                floppySettings, CpmFormatCatalog.load(Path.of("src/main/files/config/88-floppy/cpm-formats.yaml"))
        );
    }

    @Test
    public void testFormatIsChosenByGeometryUnlessSelected() {
        assertEquals(AUTOMATIC, formats.getSelected(drive));
        assertEquals("cpm2-simh (auto)", formats.getText(drive, AUTOMATIC));
        assertEquals("cpm2-simh", formats.find(drive).orElseThrow().id);

        formats.select(drive, "cpm1-simh");
        assertEquals("cpm1-simh", formats.getSelected(drive));
        assertEquals("cpm1-simh", formats.find(drive).orElseThrow().id);
        assertEquals("cpm2-simh (auto)", formats.getText(drive, AUTOMATIC));
        assertEquals(List.of("cpm1-simh"), settings.values.get(FloppySettings.CPM_FORMATS));

        formats.select(drive, AUTOMATIC);
        assertEquals("cpm2-simh", formats.find(drive).orElseThrow().id);
    }

    @Test
    public void testAutomaticFormatFollowsGeometry() {
        controller.setGeometry(0, 128, 26);
        assertEquals("none (auto)", formats.getText(drive, AUTOMATIC));
        assertTrue(formats.find(drive).isEmpty());
        assertFalse(formats.isUnknown(drive));
    }

    @Test
    public void testUnknownFormatFromSettingsIsAmongChoices() throws Exception {
        assertFalse(formats.getChoices(drive).contains("unknown"));

        settings.with(FloppySettings.CPM_FORMATS, List.of("unknown"));
        create();

        assertTrue(formats.isUnknown(drive));
        assertTrue(formats.find(drive).isEmpty());
        assertTrue(formats.getChoices(drive).containsAll(List.of(AUTOMATIC, "cpm2-simh", "unknown")));
        assertFalse(formats.isUnknown(controller.getDrive(1)));
    }

    @Test
    public void testMinidiskGeometryIsFixedAndSelectsMinidiskFormat() throws Exception {
        settings.with(FloppySettings.CONTROLLER_TYPE, "MDS").with(FloppySettings.SECTORS_PER_TRACK, List.of(32L));
        create();
        assertEquals(16, drive.getSectorsPerTrack());
        assertEquals("cpm2-altair-minidisk-deramp (auto)", formats.getText(drive, AUTOMATIC));
    }
}
