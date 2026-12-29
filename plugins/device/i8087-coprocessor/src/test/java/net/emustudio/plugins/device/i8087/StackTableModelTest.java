/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

import net.emustudio.emulib.ui.Style;
import org.junit.Test;

import java.util.Arrays;
import java.util.Set;

import static net.emustudio.plugins.device.i8087.StackTableModel.*;
import static org.junit.Assert.*;

public class StackTableModelTest {

    @Test
    public void rowsStartAtTheTopOfTheStack() {
        ExtendedReal[] registers = new ExtendedReal[8];
        Arrays.fill(registers, ExtendedReal.ZERO);
        registers[7] = new ExtendedReal(0x4000, 0xc90fdaa22168c235L);
        registers[0] = ExtendedReal.integer(-2);
        StackTableModel model = model(0x3ffc, 7, registers); // physical registers 7 and 0 are valid

        assertEquals("3.141592653589793239", model.getCell(0, COLUMN_VALUE).getText());
        assertEquals("4000 C90FDAA22168C235", model.getCell(0, COLUMN_STORED).getText());
        assertEquals("Valid", model.getCell(0, COLUMN_TAG).getText());
        assertEquals("Physical register 7", model.getCell(0, COLUMN_REGISTER).getTooltip());
        assertEquals("-2", model.getCell(1, COLUMN_VALUE).getText());
        assertEquals("Physical register 0", model.getCell(1, COLUMN_REGISTER).getTooltip());
    }

    @Test
    public void emptyRegisterHidesItsOldValue() {
        ExtendedReal[] registers = new ExtendedReal[8];
        Arrays.fill(registers, ExtendedReal.UNIT);
        StackTableModel model = model(0xffff, 0, registers);

        assertEquals("", model.getCell(0, COLUMN_VALUE).getText());
        assertEquals("", model.getCell(0, COLUMN_STORED).getText());
        assertEquals("Empty", model.getCell(0, COLUMN_TAG).getText());
        assertEquals(Set.of(Style.MUTED), model.getCell(0, COLUMN_VALUE).getStyle());
    }

    @Test
    public void valuesAreFormattedForPeople() {
        assertEquals("-0", ExtendedReal.zero(true).format());
        assertEquals("-Infinity", ExtendedReal.infinity(true).format());
        assertEquals("NaN", ExtendedReal.INDEFINITE.format());
        assertEquals("0", new ExtendedReal(0x3fff, 0).format()); // unnormal
        assertEquals("100", ExtendedReal.integer(100).format());
        assertEquals("9223372036854775807", ExtendedReal.integer(Long.MAX_VALUE).format());
        assertEquals("0.0001220703125", new ExtendedReal(0x3fff - 13, ExtendedReal.INTEGER_BIT).format());
        assertEquals("3.0517578125E-5", new ExtendedReal(0x3fff - 15, ExtendedReal.INTEGER_BIT).format());
        assertEquals("1.189731495357231765E4932", new ExtendedReal(0x7ffe, -1).format());
        assertEquals("3.645199531882474603E-4951", new ExtendedReal(0, 1).format()); // the smallest denormal
    }

    private static StackTableModel model(int tags, int top, ExtendedReal[] registers) {
        NumericCoprocessor.Snapshot snapshot = new NumericCoprocessor.Snapshot(0x03ff, 0, tags, top, false, registers);
        return new StackTableModel(() -> snapshot);
    }
}
