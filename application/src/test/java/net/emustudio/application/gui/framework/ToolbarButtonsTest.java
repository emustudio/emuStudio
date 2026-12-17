/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.framework;

import net.emustudio.application.gui.AbstractSwingTest;
import org.junit.Test;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.awt.event.ItemEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

public class ToolbarButtonsTest extends AbstractSwingTest {
    private static final String ICON = "/net/emustudio/application/gui/icons/breakpoint.png";

    @Test
    public void accessibleNameFollowsTooltipThenActionNameUntilSetExplicitly() {
        runOnEdt(() -> {
            for (Function<Action, AbstractButton> create : List.<Function<Action, AbstractButton>>of(
                    EmuStudioGui.ToolbarButton::new, EmuStudioGui.ToolbarToggleButton::new)) {
                Action action = action("Run");
                AbstractButton button = create.apply(action);
                assertToolbarStyle(button);
                assertEquals("Run", accessibleName(button));

                action.putValue(Action.NAME, "Resume");
                assertEquals("Resume", accessibleName(button));

                action.putValue(Action.SHORT_DESCRIPTION, "Resume emulation");
                assertEquals("Resume emulation", button.getToolTipText());
                assertEquals("Resume emulation", accessibleName(button));

                action.putValue(Action.SHORT_DESCRIPTION, null);
                assertEquals("Resume", accessibleName(button));

                button.getAccessibleContext().setAccessibleName("Custom control");
                button.setToolTipText("Updated description");
                assertEquals("Custom control", accessibleName(button));
            }
        });
    }

    @Test
    public void iconButtonsPublishTooltipAndIconThroughTheAction() {
        runOnEdt(() -> {
            EmuStudioGui gui = new EmuStudioGui();
            Action buttonAction = action("Step");

            AbstractButton button = gui.toolbarButton(buttonAction, ICON, "Step instruction");
            AbstractButton toggle = gui.toolbarToggleButton(event -> {}, ICON, "Toggle breakpoint");

            assertPublished(button, buttonAction, "Step instruction");
            assertPublished(toggle, toggle.getAction(), "Toggle breakpoint");
        });
    }

    @Test
    public void clicksReachConsumersAndToggleAlsoReportsItemChanges() {
        runOnEdt(() -> {
            EmuStudioGui gui = new EmuStudioGui();
            List<ActionEvent> actions = new ArrayList<>();
            List<ItemEvent> items = new ArrayList<>();
            JButton button = gui.toolbarButton(actions::add, ICON, "Open");
            JToggleButton toggle = gui.toolbarToggleButton(actions::add, items::add, ICON, "Record");

            button.doClick(0);
            toggle.doClick(0);
            toggle.doClick(0);

            assertEquals(List.of(button, toggle, toggle),
                    actions.stream().map(ActionEvent::getSource).collect(Collectors.toList()));
            assertEquals(List.of(ItemEvent.SELECTED, ItemEvent.DESELECTED),
                    items.stream().map(ItemEvent::getStateChange).collect(Collectors.toList()));
            assertFalse(toggle.isSelected());
            assertEquals("Open", accessibleName(button));
            assertEquals("Record", accessibleName(toggle));
        });
    }

    private static Action action(String name) {
        return new AbstractAction(name) {
            @Override
            public void actionPerformed(ActionEvent event) {
            }
        };
    }

    private static String accessibleName(AbstractButton button) {
        return button.getAccessibleContext().getAccessibleName();
    }

    private static void assertPublished(AbstractButton button, Action action, String tooltip) {
        assertEquals(tooltip, action.getValue(Action.SHORT_DESCRIPTION));
        assertEquals(tooltip, button.getToolTipText());
        assertEquals(tooltip, accessibleName(button));
        assertNotNull(action.getValue(Action.SMALL_ICON));
        assertNotNull(button.getIcon());
        assertToolbarStyle(button);
    }

    private static void assertToolbarStyle(AbstractButton button) {
        assertTrue(button.getHideActionText());
        assertTrue(button.isFocusable());
        assertEquals("toolBarButton", button.getClientProperty("JButton.buttonType"));
    }
}
