/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.TableModel;
import net.emustudio.emulib.ui.TextAttributes;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class WidgetsTest {
    private final WindowWidget window = (WindowWidget) new PluginWindows(new PluginWindowsTest.RecordingDisplay())
            .window("w");

    @Test
    public void testNumberFieldReadsNumbersInAllFormats() {
        NumberFieldWidget field = (NumberFieldWidget) window.numberField("n", 0, 255);

        assertEquals(31, field.parse("0x1F"));
        assertEquals(31, field.parse(" 1Fh "));
        assertEquals(5, field.parse("101b"));
        assertEquals(255, field.parse("255"));
    }

    @Test
    public void testNumberFieldRefusesTextOutOfRange() {
        NumberFieldWidget field = (NumberFieldWidget) window.numberField("n", 0, 255)
                .format(value -> String.format("%02Xh", value));

        try {
            field.parse("256");
            fail("Out of range");
        } catch (NumberFormatException e) {
            assertEquals("The number must be between 00h and FFh", e.getMessage());
        }
        try {
            field.parse("abc");
            fail("Not a number");
        } catch (NumberFormatException expected) {
            // ok
        }
    }

    @Test
    public void testNumberFieldStepStaysInRange() {
        List<Long> changes = new ArrayList<>();
        NumberFieldWidget field = (NumberFieldWidget) window.numberField("n", 0, 255).value(250)
                .onChange(changes::add);
        NumberFieldWidget wide = (NumberFieldWidget) window.numberField("wide", Long.MIN_VALUE, Long.MAX_VALUE)
                .value(Long.MAX_VALUE);

        field.userStep(10);
        field.userStep(10);
        wide.userStep(1);

        assertEquals(255, field.getValue());
        assertEquals(List.of(255L), changes);
        assertEquals(Long.MAX_VALUE, wide.getValue());
    }

    @Test
    public void testTextAreaGivesOnlyAddedText() {
        TextAreaWidget area = (TextAreaWidget) window.textArea().text("ab");

        TextAreaWidget.Update first = area.getUpdate(null);
        area.append("cd");
        TextAreaWidget.Update second = area.getUpdate(first);
        area.text("x");
        TextAreaWidget.Update third = area.getUpdate(second);

        assertTrue(first.isWhole());
        assertEquals("ab", first.getText());
        assertFalse(second.isWhole());
        assertEquals("cd", second.getText());
        assertTrue(third.isWhole());
        assertEquals("x", third.getText());
    }

    @Test
    public void testTextAreaKnowsWhatTheUserTyped() {
        List<String> changes = new ArrayList<>();
        TextAreaWidget area = (TextAreaWidget) window.textArea().onChange(changes::add);

        TextAreaWidget.Update shown = area.userEdited("typed");
        area.append("!");

        assertEquals(List.of("typed"), changes);
        assertEquals("!", area.getUpdate(shown).getText());
    }

    @Test
    public void testTextScreenWritesOnlyInside() {
        TextScreenWidget screen = (TextScreenWidget) window.textScreen(4, 2);
        TextAttributes red = TextAttributes.DEFAULT.withForeground(0xFF0000);

        screen.put(1, 0, "abcdef", red);
        screen.put(-1, 1, "xy", red);
        screen.put(9, 9, 'z', red);

        assertEquals(" abc", row(screen.snapshot(null), 0));
        assertEquals("y   ", row(screen.snapshot(null), 1));
        assertEquals(red, screen.snapshot(null).getAttributes(1, 0));
        assertEquals(TextAttributes.DEFAULT, screen.snapshot(null).getAttributes(0, 0));
    }

    @Test
    public void testTextScreenScrollsBothWays() {
        TextScreenWidget screen = (TextScreenWidget) window.textScreen(2, 3);
        screen.put(0, 0, "aa", TextAttributes.DEFAULT);
        screen.put(0, 1, "bb", TextAttributes.DEFAULT);
        screen.put(0, 2, "cc", TextAttributes.DEFAULT);

        screen.scroll(0, 2, 1, TextAttributes.DEFAULT);
        assertRows(screen, "bb", "cc", "  ");

        screen.scroll(0, 1, -1, TextAttributes.DEFAULT);
        assertRows(screen, "  ", "bb", "  ");

        screen.scroll(1, 1, 5, TextAttributes.DEFAULT);
        assertRows(screen, "  ", "  ", "  ");
    }

    @Test
    public void testTextScreenResizeClearsAndKeepsCursorInside() {
        TextScreenWidget screen = (TextScreenWidget) window.textScreen(80, 25);
        screen.put(0, 0, "text", TextAttributes.DEFAULT);
        screen.cursor(79, 24);

        screen.resize(10, 2);
        TextScreenWidget.Snapshot snapshot = screen.snapshot(null);

        assertEquals(10, snapshot.getColumns());
        assertEquals(2, snapshot.getRows());
        assertEquals("          ", row(snapshot, 0));
        assertEquals(9, snapshot.getCursorColumn());
        assertEquals(1, snapshot.getCursorRow());
        try {
            screen.resize(0, 1);
            fail("Empty screen");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    @Test
    public void testPixelScreenCopiesOnlyNewPictures() {
        PixelScreenWidget screen = (PixelScreenWidget) window.pixelScreen(2, 2);
        int[] target = new int[4];

        long frame = screen.read(-1, (w, h) -> target);
        screen.draw(new int[]{1, 2, 3, 4});
        long next = screen.read(frame, (w, h) -> target);
        long same = screen.read(next, (w, h) -> {
            throw new AssertionError("Nothing new to copy");
        });

        assertArrayEquals(new int[]{1, 2, 3, 4}, target);
        assertEquals(next, same);
        try {
            screen.draw(new int[3]);
            fail("Wrong size");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    @Test
    public void testTableTurnsPluginFailureIntoMessage() {
        TableWidget table = (TableWidget) window.table(new TableModel() {
            @Override
            public int getRowCount() {
                return 1;
            }

            @Override
            public int getColumnCount() {
                return 2;
            }

            @Override
            public String getColumnName(int column) {
                return "";
            }

            @Override
            public String getText(int row, int column) {
                return "";
            }

            @Override
            public boolean isEditable(int row, int column) {
                return true;
            }

            @Override
            public void setText(int row, int column, String text) {
                if (column == 0) {
                    throw new IllegalArgumentException("Bad value");
                }
                throw new IllegalStateException("plugin bug");
            }
        });

        try {
            table.userEdited(0, 0, "x");
            fail("Refused");
        } catch (IllegalArgumentException e) {
            assertEquals("Bad value", e.getMessage());
        }
        try {
            table.userEdited(0, 1, "x");
            fail("Failed");
        } catch (IllegalArgumentException e) {
            assertEquals("The cell cannot be changed: plugin bug", e.getMessage());
        }
    }

    private static void assertRows(TextScreenWidget screen, String... rows) {
        TextScreenWidget.Snapshot snapshot = screen.snapshot(null);
        for (int i = 0; i < rows.length; i++) {
            assertEquals("row " + i, rows[i], row(snapshot, i));
        }
    }

    private static String row(TextScreenWidget.Snapshot snapshot, int row) {
        StringBuilder text = new StringBuilder();
        for (int column = 0; column < snapshot.getColumns(); column++) {
            text.append(snapshot.getChar(column, row));
        }
        return text.toString();
    }
}
