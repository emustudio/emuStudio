/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula.api;

import javax.swing.JToolBar;
import java.awt.Window;
import java.awt.event.KeyEvent;

/** Lets a device on the Spectrum bus handle host input in the display window. */
public interface SpectrumInputAccessory {
    /** Adds controls when the display opens. Call releaseKeyboard when changing input modes. */
    void addControls(Window display, JToolBar toolbar, Runnable releaseKeyboard);

    /** Returns true to consume an event before it reaches the Spectrum keyboard. */
    boolean onKeyEvent(KeyEvent event);

    /** Releases held input and stops host input when the display closes. */
    void releaseInput();
}
