/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging.view;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.debugging.Format;
import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.application.ui.ButtonWidget;
import net.emustudio.application.ui.ChoiceWidget;
import net.emustudio.application.ui.Display;
import net.emustudio.application.ui.PanelWidget;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.TableWidget;
import net.emustudio.application.ui.WindowWidget;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.Assert.*;
import static org.mockito.Mockito.mock;

public class WatchesViewTest {
    private List<String> saved;
    private WindowWidget window;
    private TableWidget table;

    @Before
    public void setUp() {
        window = (WindowWidget) new PluginWindows(mock(Display.class)).window("Watches");
    }

    @Test
    public void testFormatIsAFunctionAroundTheExpression() {
        show("10 + 5", "hex(200, 16)", "state");
        table.userSelected(0, 1);
        assertEquals(Format.DEFAULT, selectedFormat());

        choose(Format.BINARY);
        assertEquals("00001111", table.getText(0, 1));
        choose(Format.DECIMAL);
        assertEquals("15", table.getText(0, 1));

        table.userSelected(1, 1);
        assertEquals(Format.HEXADECIMAL, selectedFormat());
        choose(Format.OCTAL);
        assertEquals("000310o", table.getText(1, 1));
        assertEquals(List.of("dec(10 + 5)", "oct(200, 16)", "state"), saved);
        choose(Format.DEFAULT);
        assertEquals(List.of("dec(10 + 5)", "200", "state"), saved);

        table.userSelected(2, 0);
        assertFalse(format().isEnabled());
    }

    @Test
    public void testSelectedWatchIsMovedAndRemoved() {
        show("1", "2", "3");
        assertFalse(button("Up").isEnabled());
        assertFalse(button("Down").isEnabled());
        assertFalse(button("Remove").isEnabled());

        table.userSelected(0, 0);
        assertFalse(button("Up").isEnabled());
        button("Down").userPressed();
        button("Down").userPressed();
        assertEquals(List.of("2", "3", "1"), saved);
        assertEquals(2, table.getSelectedRow());
        assertFalse(button("Down").isEnabled());

        button("Up").userPressed();
        assertEquals(List.of("2", "1", "3"), saved);
        button("Remove").userPressed();
        assertEquals(List.of("2", "3"), saved);
        List<String> shown = IntStream.range(0, table.getRowCount())
                .mapToObj(row -> table.getText(row, 0))
                .collect(Collectors.toList());
        assertEquals(List.of("2", "3"), shown);
    }

    private void show(String... expressions) {
        WatchesView view = new WatchesView(new DebuggingImpl(new AnnotationStore()), Runnable::run,
                List.of(expressions), changed -> saved = changed);
        view.build(window);
        table = (TableWidget) window.getChildren().get(1);
    }

    private void choose(Format format) {
        format().userSelected(format().getItems().indexOf(format));
    }

    private Format selectedFormat() {
        return format().getItems().get(format().getSelectedIndex());
    }

    @SuppressWarnings("unchecked")
    private ChoiceWidget<Format> format() {
        return (ChoiceWidget<Format>) controls().filter(ChoiceWidget.class::isInstance).findFirst().orElseThrow();
    }

    private ButtonWidget button(String text) {
        return controls()
                .filter(ButtonWidget.class::isInstance)
                .map(ButtonWidget.class::cast)
                .filter(button -> button.getText().equals(text))
                .findFirst()
                .orElseThrow();
    }

    private Stream<AbstractWidget<?>> controls() {
        return ((PanelWidget) window.getChildren().get(2)).getChildren().stream();
    }
}
