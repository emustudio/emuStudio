/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugging;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.debugging.ValueType;
import org.junit.Test;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class StatusPanelTest {
    private final DebuggingImpl debugging = new DebuggingImpl(new AnnotationStore());
    private long value = 0x1F;

    @Test
    public void testRegistersAreGridWithoutPrefixAndAlternateOnesAreInTab() throws Exception {
        debugging.register(Symbol.value("a", "Register", ValueType.number(8), () -> value));
        debugging.addStatusEntry("Registers", "A", "a");
        debugging.addStatusEntry("Registers", "Decimal", "dec(a)");
        debugging.addStatusEntry("Alternate registers", "A'", "a");
        debugging.addStatusEntry("Flags", "C", "dec(a & 1)");
        debugging.finishInitialization();

        SwingUtilities.invokeAndWait(() -> {
            StatusPanel panel = new StatusPanel(true, debugging.getStatusEntries(), null);

            assertEquals(List.of("1F", "31", "1F"), fields(panel));
            JTabbedPane tabs = find(panel, JTabbedPane.class).get(0);
            assertEquals("Registers", tabs.getTitleAt(0));
            assertEquals("Alternate registers", tabs.getTitleAt(1));
            assertEquals(List.of("1F"), fields((Container) tabs.getComponentAt(1)));

            value = 2;
            panel.refresh();
            assertEquals(List.of("02", "2", "02"), fields(panel));

            panel.setRunning(true);
            assertEquals(List.of("", "", ""), fields(panel));
        });
    }

    @Test
    public void testLabelsStayWholeAndAlignedWhenTheirTextGetsWider() throws Exception {
        debugging.register(Symbol.value("a", "Register", ValueType.number(8), () -> value));
        debugging.addStatusEntry("Registers", "A", "a");
        debugging.addStatusEntry("Registers", "INTE", "a");
        debugging.finishInitialization();

        SwingUtilities.invokeAndWait(() -> {
            StatusPanel panel = new StatusPanel(true, debugging.getStatusEntries(), null);
            List<JLabel> labels = find(panel, JLabel.class);
            // As on a screen with another scale
            labels.forEach(label -> label.setFont(label.getFont().deriveFont(label.getFont().getSize() * 2f)));

            JLabel widest = labels.get(1);
            int textWidth = widest.getFontMetrics(widest.getFont()).stringWidth("INTE");
            labels.forEach(label -> assertTrue(label.getPreferredSize().width >= textWidth));
            assertEquals(labels.get(0).getPreferredSize().width, widest.getPreferredSize().width);
        });
    }

    /**
     * @return texts of register fields; fields which only fill the last row are not focusable
     */
    private static List<String> fields(Container container) {
        return find(container, JTextField.class).stream()
                .filter(Component::isFocusable)
                .map(JTextField::getText)
                .collect(Collectors.toList());
    }

    private static <T> List<T> find(Container container, Class<T> type) {
        List<T> found = new ArrayList<>();
        for (Component component : container.getComponents()) {
            if (type.isInstance(component)) {
                found.add(type.cast(component));
            }
            if (component instanceof Container) {
                found.addAll(find((Container) component, type));
            }
        }
        return found;
    }
}
