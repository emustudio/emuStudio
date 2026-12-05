/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula.api;

import net.emustudio.emulib.plugin.Context;

import javax.swing.JToolBar;
import java.awt.Window;
import java.awt.event.KeyEvent;

/** Lets a connected device handle host input in the Spectrum display. */
public interface SpectrumDisplay extends Context {
    /** Installs the input accessory during plugin initialization. */
    void setInputAccessory(InputAccessory accessory);

    @Override
    default String getName() {
        return "ZX Spectrum display";
    }

    interface InputAccessory {
        /** Adds controls when the display opens. Call releaseKeyboard when changing input modes. */
        void addControls(Window display, JToolBar toolbar, Runnable releaseKeyboard);

        /** Returns true to consume an event before it reaches the Spectrum keyboard. */
        boolean onKeyEvent(KeyEvent event);

        /** Releases held input and stops host input when the display closes. */
        void releaseInput();
    }
}
