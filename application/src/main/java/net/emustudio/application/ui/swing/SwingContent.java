/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.AbstractContainer;
import net.emustudio.application.ui.ComponentWidget;
import net.emustudio.application.ui.PanelWidget;
import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.Panel;

import javax.swing.*;

/**
 * Connects widgets with parts of emuStudio which are made directly in Swing: the main window, the source code editor, the
 * debugger table, the About dialog and the dialogs with a schema. Everything else should use only
 * {@link net.emustudio.emulib.ui.GUI}.
 */
public final class SwingContent {

    private SwingContent() {
    }

    /**
     * Adds a Swing component to a container.
     *
     * @param container container
     * @param component component; it can be in one container only
     * @return widget with the component
     * @throws UnsupportedOperationException if emuStudio runs without a graphical interface
     */
    public static ComponentWidget add(Container<?> container, JComponent component) {
        return ((AbstractContainer<?>) container).component(component);
    }

    /**
     * Shows a panel in a Swing window. Call it once for a panel, in the event dispatch thread.
     *
     * @param panel panel made by {@link net.emustudio.emulib.ui.GUI#panel()}
     * @return component which follows changes of the widgets
     */
    public static JComponent component(Panel panel) {
        ContainerView view = new ContainerView((PanelWidget) panel, new FrameScheduler());
        view.start(null);
        return view.component();
    }
}
