/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.gui.GuiUtils;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Window;

/**
 * Tells that a computer is being loaded. It does not wait for the user.
 */
public final class LoadingDialog {
    private final Window window;

    public LoadingDialog(GUI gui) {
        window = gui.window("emuStudio");
        Panel title = window.row();
        title.image(GuiUtils.icon("motherboard.svg"));
        title.label("Loading computer, please wait...").style(Style.BOLD);
        window.label("If you see some errors, please see the log file.");
    }

    public void show() {
        window.show();
    }

    public void close() {
        window.close();
    }
}
