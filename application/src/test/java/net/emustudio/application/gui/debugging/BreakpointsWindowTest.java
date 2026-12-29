/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugging;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.application.ui.AbstractContainer;
import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.application.ui.ButtonWidget;
import net.emustudio.application.ui.Display;
import net.emustudio.application.ui.ExtendedDialogs;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.TableWidget;
import net.emustudio.application.ui.WindowWidget;
import net.emustudio.emulib.application.annotations.Annotations;
import org.junit.Before;
import org.junit.Test;

import javax.swing.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class BreakpointsWindowTest {
    private final AnnotationStore annotations = new AnnotationStore();
    private final EmulationController controller = mock(EmulationController.class);
    private final ExtendedDialogs dialogs = mock(ExtendedDialogs.class);
    private final List<WindowWidget> shown = new ArrayList<>();
    private TableWidget table;

    @Before
    public void setUp() throws Exception {
        Display display = mock(Display.class);
        when(display.canShowWindows()).thenReturn(true);
        doAnswer(call -> shown.add(call.getArgument(0))).when(display).show(any());
        SwingUtilities.invokeAndWait(() -> new BreakpointsWindow(
                new PluginWindows(display), annotations, new AnnotationOwners(Map.of(7L, "Plugin")), controller, dialogs,
                address -> String.format("%04X", address), 0x100, () -> {
        }, SwingUtilities::invokeLater).show());
        table = find(shown.get(0), TableWidget.class).get(0);
    }

    @Test
    public void testListFollowsBreakpointsAndKeepsSelection() throws Exception {
        annotations.setUserBreakpoint(0x20, true);
        settle();
        table.userSelected(0, 0);

        annotations.setUserBreakpoint(0x10, true);
        settle();

        assertEquals(List.of("0010", "0020"), addresses());
        assertEquals(1, table.getSelectedRow());
    }

    @Test
    public void testRemovingSelectsTheNeighbour() throws Exception {
        annotations.setUserBreakpoint(0x10, true);
        annotations.setUserBreakpoint(0x20, true);
        settle();
        table.userSelected(1, 0);

        press("Remove");

        assertEquals(List.of("0010"), addresses());
        assertEquals(0, table.getSelectedRow());
        press("Remove");
        assertEquals(List.of(), addresses());
        assertFalse(button("Remove").isEnabled());
        assertFalse(button("Jump").isEnabled());
    }

    @Test
    public void testBreakpointOfPluginCannotBeRemoved() throws Exception {
        annotations.forPlugin(7).add(0x30, 0x31, Annotations.Kind.BREAKPOINT, "trap");
        settle();

        table.userSelected(0, 0);

        assertFalse(button("Remove").isEnabled());
        assertTrue(button("Jump").isEnabled());
    }

    @Test
    public void testAddRefusesAddressOutOfAddressSpace() throws Exception {
        when(dialogs.readInteger(anyString(), anyString(), anyInt())).thenReturn(Optional.of(0x100), Optional.of(0xFF));

        press("Add...");
        assertEquals(List.of(), addresses());
        verify(dialogs).showError("The address must be from 0 to 00FF.", "Add breakpoint");

        press("Add...");
        assertEquals(List.of("00FF"), addresses());
    }

    @Test
    public void testFailedJumpIsReported() throws Exception {
        when(controller.setInstructionLocation(0x10))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("CPU is running")));
        annotations.setUserBreakpoint(0x10, true);
        settle();
        table.userSelected(0, 0);

        press("Jump");

        verify(dialogs).showError("Cannot jump: CPU is running", "Breakpoints");
    }

    private List<String> addresses() {
        List<String> addresses = new ArrayList<>();
        for (int row = 0; row < table.getRowCount(); row++) {
            addresses.add(table.getCell(row, 0).getText());
        }
        return addresses;
    }

    private ButtonWidget button(String text) {
        return find(shown.get(0), ButtonWidget.class).stream()
                .filter(button -> button.getText().equals(text))
                .collect(Collectors.toList()).get(0);
    }

    private void press(String text) throws Exception {
        SwingUtilities.invokeAndWait(button(text)::userPressed);
        settle();
    }

    /**
     * Waits for the refresh which a change of annotations scheduled.
     */
    private static void settle() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
        });
    }

    private static <T> List<T> find(AbstractContainer<?> root, Class<T> type) {
        List<T> found = new ArrayList<>();
        for (AbstractWidget<?> child : root.getChildren()) {
            if (type.isInstance(child)) {
                found.add(type.cast(child));
            } else if (child instanceof AbstractContainer) {
                found.addAll(find((AbstractContainer<?>) child, type));
            }
        }
        return found;
    }
}
