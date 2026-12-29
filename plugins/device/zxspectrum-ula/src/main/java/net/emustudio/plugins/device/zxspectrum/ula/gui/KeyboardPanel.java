/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula.gui;

import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.plugins.device.zxspectrum.ula.Keyboard;

/**
 * Keys of the ZX Spectrum which the user can click. Pressed keys are highlighted, also those of the host keyboard.
 */
final class KeyboardPanel {
    private static final int KEYS_IN_ROW = 10;

    private final Panel panel;
    private final Keyboard keyboard;
    private final Runnable afterClick;
    private final Toggle[] keys = new Toggle[Keyboard.HALF_ROWS * Keyboard.KEYS_IN_HALF_ROW];

    /**
     * Adds the keys, which are hidden at first.
     *
     * @param container  place for the keys
     * @param keyboard   keyboard
     * @param afterClick called after each click
     */
    KeyboardPanel(Container container, Keyboard keyboard, Runnable afterClick) {
        this.panel = container.tiles(KEYS_IN_ROW).gap(1);
        this.keyboard = keyboard;
        this.afterClick = afterClick;
        addKeys("1  !\nEDIT", "2  @\nCAPS L.", "3  #\nTRUE V.", "4  $\nINV. V.", "5  %\n\u2190", "6  &\n\u2193",
                "7  '\n\u2191", "8  (\n\u2192", "9  )\nGRAPH", "0  _\nDELETE");
        addKeys("Q  <=\nPLOT", "W  <>\nDRAW", "E  >=\nREM", "R  <\nRUN", "T  >\nRAND", "Y  AND\nRETURN", "U  OR\nIF",
                "I  AT\nINPUT", "O  ;\nPOKE", "P  \"\nPRINT");
        addKeys("A  STOP\nNEW", "S  NOT\nSAVE", "D  STEP\nDIM", "F  TO\nFOR", "G  THEN\nGOTO", "H  \u2191\nGOSUB",
                "J  -\nLOAD", "K  +\nLIST", "L  =\nLET");
        addKey(Keyboard.ENTER, "ENTER");
        addKey(Keyboard.CAPS_SHIFT, "CAPS\nSHIFT");
        addKeys("Z  :\nCOPY", "X  \u00a3\nCLEAR", "C  ?\nCONT", "V  /\nCLS", "B  *\nBORDER", "N  ,\nNEXT",
                "M  .\nPAUSE");
        addKey(Keyboard.SYMBOL_SHIFT, "SYM.\nSHIFT");
        addKey(Keyboard.SPACE, "SPACE");
        visible(false);
        keyboard.setChangeListener(this::update);
    }

    /**
     * Shows or hides the keys. Clicked keys are released.
     */
    void visible(boolean visible) {
        keyboard.releaseClicked();
        panel.visible(visible);
    }

    private void addKeys(String... texts) {
        for (String text : texts) {
            addKey(Keyboard.key(text.charAt(0)), text);
        }
    }

    private void addKey(int key, String text) {
        keys[key] = panel.toggleButton(text).onChange(on -> {
            keyboard.click(key);
            update(); // the button has changed, but the key can be pressed still
            afterClick.run();
        });
    }

    // Called by any thread
    private void update() {
        for (int key = 0; key < keys.length; key++) {
            keys[key].on(keyboard.isPressed(key));
        }
    }
}
