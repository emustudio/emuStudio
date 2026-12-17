/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

import net.emustudio.emulib.application.ui.GUI;
import org.junit.Before;
import org.junit.Test;

import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.stream.Stream;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeFalse;

public class DialogsTest {
    private final GUI gui = niceMock(GUI.class);

    @Before
    public void prepareGui() {
        assumeFalse(GraphicsEnvironment.isHeadless());
        expect(gui.panel(anyString(), anyString(), anyString())).andStubAnswer(JPanel::new);
        expect(gui.label(anyString())).andStubAnswer(() -> new JLabel((String) getCurrentArgument(0)));
        expect(gui.button(anyString())).andStubAnswer(() -> new JButton((String) getCurrentArgument(0)));
        expect(gui.scrollPane(anyObject(Component.class))).andStubAnswer(() -> new JScrollPane(getCurrentArgument(0)));
        replay(gui);
    }

    @Test
    public void statusRefreshShowsTheStackAndBusyFlag() throws Exception {
        NumericCoprocessor chip = new NumericCoprocessor();
        SwingUtilities.invokeAndWait(() -> {
            StatusDialog dialog = new StatusDialog(null, gui, chip);
            try {
                JTable stack = descendants(dialog).filter(JTable.class::isInstance)
                        .map(JTable.class::cast).findFirst().orElseThrow();
                assertEquals("Empty", stack.getValueAt(0, 2));
                chip.escape(0xd9, 0xe8, 0, -1, 0); // FLD1
                dialog.setVisible(true);
                assertTrue(hasLabel(dialog, "Busy"));
                chip.advance(100);
                dialog.setVisible(true);
                assertTrue(hasLabel(dialog, "Idle"));
                assertEquals("3FFF 8000000000000000", stack.getValueAt(0, 1));
                assertEquals("Valid", stack.getValueAt(0, 2));
                assertFalse(stack.isCellEditable(0, 1));
            } finally {
                dialog.dispose();
            }
        });
    }

    private static boolean hasLabel(Container container, String text) {
        return descendants(container).filter(JLabel.class::isInstance)
                .map(JLabel.class::cast).anyMatch(label -> text.equals(label.getText()));
    }

    private static Stream<Component> descendants(Container container) {
        return Arrays.stream(container.getComponents()).flatMap(component -> component instanceof Container
                ? Stream.concat(Stream.of(component), descendants((Container) component)) : Stream.of(component));
    }
}
