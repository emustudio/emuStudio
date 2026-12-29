/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk.gui;

import net.emustudio.plugins.device.mits88hdsk.DriveController;
import org.junit.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.easymock.EasyMock.createNiceMock;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.replay;
import static org.junit.Assert.assertEquals;

public class PlatterTableModelTest {

    @Test
    public void testRowsAreGroupedByDrive() {
        Path image = Path.of("disks", "programs.dsk");
        DriveController controller = createNiceMock(DriveController.class);
        expect(controller.getImage(2)).andReturn(Optional.empty()).anyTimes();
        expect(controller.getImage(3)).andReturn(Optional.of(image)).anyTimes();
        expect(controller.isReadOnly(3)).andReturn(true).anyTimes();
        replay(controller);
        PlatterTableModel model = new PlatterTableModel(controller);

        assertEquals(List.of("1", "Removable cartridge", "0-1", "no image", ""), getRow(model, 2));
        assertEquals(List.of("", "Fixed disk", "2-3", "programs.dsk", "read-only"), getRow(model, 3));
        assertEquals("", model.getTooltip(2, 3));
        assertEquals(image.toString(), model.getTooltip(3, 3));
    }

    private static List<String> getRow(PlatterTableModel model, int row) {
        return IntStream.range(0, model.getColumnCount())
                .mapToObj(column -> model.getText(row, column))
                .collect(Collectors.toList());
    }
}
