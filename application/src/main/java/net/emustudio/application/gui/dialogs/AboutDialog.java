/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.gui.GuiUtils;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Window;

import static net.emustudio.application.Resources.getCopyright;
import static net.emustudio.application.Resources.getVersion;

/**
 * Tells what emuStudio is, its version and license.
 */
public final class AboutDialog {
    private static final int LINE_LENGTH = 52;

    private AboutDialog() {
    }

    /**
     * Shows the dialog and waits until the user closes it.
     *
     * @param gui makes the window
     */
    public static void show(GUI gui) {
        Window window = gui.dialog("About emuStudio");
        Panel content = window.row().grow();
        content.image(GuiUtils.icon("logo.png"));
        Panel info = content.column().grow();
        info.label("emuStudio").style(Style.BOLD);
        info.label(getCopyright());
        info.label("Version " + getVersion()).style(Style.BOLD);
        info.label("This program comes with ABSOLUTELY NO WARRANTY. This is free software, and you are welcome to "
                + "redistribute it under certain conditions; for details see").wrap(LINE_LENGTH);
        info.label("https://www.gnu.org/licenses/gpl-3.0.html");
        info.label("For more information about emuStudio, see");
        info.label("https://www.emustudio.net/");
        window.show();
    }
}
