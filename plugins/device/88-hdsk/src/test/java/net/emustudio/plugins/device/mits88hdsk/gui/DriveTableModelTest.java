/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk.gui;

import net.emustudio.plugins.device.mits88hdsk.DriveController;
import org.junit.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.easymock.EasyMock.createNiceMock;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.replay;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class DriveTableModelTest {
    private static final Path IMAGE = Path.of("disks", "programs.dsk");

    private final List<String> protections = new ArrayList<>();

    @Test
    public void testSimhHasRowForEachDrive() {
        DriveTableModel model = createModel(true);

        assertEquals(List.of("C", "", "false"), getRow(model, 2));
        assertEquals(List.of("D", "programs.dsk", "true"), getRow(model, 3));
        assertEquals("", model.getCell(2, 1).getTooltip());
        assertEquals(IMAGE.toString(), model.getCell(3, 1).getTooltip());
    }

    @Test
    public void testMitsRowsAreGroupedByDrive() {
        DriveTableModel model = createModel(false);

        assertEquals(List.of("1", "Removable", "", "false"), getRow(model, 2));
        assertEquals(List.of("", "Fixed", "programs.dsk", "true"), getRow(model, 3));
        assertEquals(IMAGE.toString(), model.getCell(3, 2).getTooltip());
    }

    @Test
    public void testWriteProtectionIsEditableOnlyWithImage() {
        DriveTableModel model = createModel(false);

        assertTrue(model.getColumns().get(3).isToggle());
        assertFalse(model.getCell(2, 3).isEditable());
        assertTrue(model.getCell(3, 3).isEditable());
        assertFalse(model.getCell(3, 2).isEditable());

        model.edit(3, 3, "false");
        assertEquals(List.of("3 false"), protections);
        assertThrows(IllegalArgumentException.class, () -> model.edit(3, 2, "other.dsk"));
    }

    private DriveTableModel createModel(boolean simh) {
        DriveController controller = createNiceMock(DriveController.class);
        expect(controller.isGeometryEditable()).andReturn(simh).anyTimes();
        expect(controller.getDriveName(2)).andReturn("C").anyTimes();
        expect(controller.getDriveName(3)).andReturn("D").anyTimes();
        expect(controller.getImage(2)).andReturn(Optional.empty()).anyTimes();
        expect(controller.getImage(3)).andReturn(Optional.of(IMAGE)).anyTimes();
        expect(controller.isReadOnly(3)).andReturn(true).anyTimes();
        replay(controller);
        return new DriveTableModel(controller, (drive, on) -> protections.add(drive + " " + on));
    }

    private static List<String> getRow(DriveTableModel model, int row) {
        return IntStream.range(0, model.getColumns().size())
                .mapToObj(column -> model.getCell(row, column).getText())
                .collect(Collectors.toList());
    }
}
