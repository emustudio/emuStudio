/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.gui.GuiUtils;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Window;

/**
 * Shows progress of the automatic emulation. The user can stop the emulation, but cannot close the window.
 */
public final class AutoDialog {
    private final Window window;
    private final Label action;
    private final Button stop;

    public AutoDialog(GUI gui, MachineControl machineControl) {
        window = gui.window("emuStudio").closable(false);
        Panel title = window.row();
        title.image(GuiUtils.icon("motherboard.svg"));
        title.label("Running automatic emulation, please wait...").style(Style.BOLD);
        action = window.label("Initializing...");
        Panel buttons = window.row();
        buttons.label("").grow();
        stop = buttons.button("Stop", machineControl::stop).enabled(false);
    }

    public void show() {
        window.show();
    }

    public void close() {
        window.close();
    }

    /**
     * Sets the action which is shown.
     *
     * @param text       text of the action
     * @param enableStop whether the user can stop the emulation now
     */
    public void setAction(String text, boolean enableStop) {
        action.text(text);
        stop.enabled(enableStop);
    }
}
