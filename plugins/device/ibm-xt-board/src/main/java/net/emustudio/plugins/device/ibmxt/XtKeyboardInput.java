/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;

import javax.swing.JComponent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Combines physical and on-screen input into a single XT key stream. */
final class XtKeyboardInput extends KeyAdapter implements VideoContext.Keyboard {
    private final XtKeyboard keyboard;
    private final Map<Integer, Integer> hostKeys = new LinkedHashMap<>();
    private final Set<Integer> mouseKeys = new LinkedHashSet<>();
    private XtKeyboardPanel panel;

    XtKeyboardInput(XtKeyboard keyboard) { this.keyboard = keyboard; }

    @Override
    public JComponent createPanel(GUI gui) {
        panel = new XtKeyboardPanel(gui, this);
        return panel.component();
    }

    @Override
    public void keyPressed(KeyEvent event) {
        int scan = XtKeyboard.scanCode(event);
        if (scan != 0) {
            boolean alreadyHeld = isHeld(scan);
            boolean repeated = hostKeys.putIfAbsent(hostKey(event, scan), scan) != null;
            if (!alreadyHeld || repeated) keyboard.enqueue(scan);
            event.consume();
        }
    }

    @Override
    public void keyReleased(KeyEvent event) {
        Integer scan = hostKeys.remove(hostKey(event, XtKeyboard.scanCode(event)));
        if (scan != null) {
            releaseIfUnheld(scan);
            event.consume();
        }
    }

    void setMouseKey(int scan, boolean down) {
        if (down) {
            boolean alreadyHeld = isHeld(scan);
            mouseKeys.add(scan);
            if (!alreadyHeld) keyboard.enqueue(scan);
        } else if (mouseKeys.remove(scan)) {
            releaseIfUnheld(scan);
        }
    }

    @Override
    public void releaseKeys() {
        Set<Integer> held = new LinkedHashSet<>(hostKeys.values());
        held.addAll(mouseKeys);
        hostKeys.clear();
        mouseKeys.clear();
        held.forEach(scan -> keyboard.enqueue(scan | 0x80));
        if (panel != null) panel.clearModifiers();
    }

    private boolean isHeld(int scan) {
        return hostKeys.containsValue(scan) || mouseKeys.contains(scan);
    }

    private void releaseIfUnheld(int scan) {
        if (!isHeld(scan)) keyboard.enqueue(scan | 0x80);
    }

    private static int hostKey(KeyEvent event, int scan) {
        int location = event.getKeyLocation();
        // A keypad key can change its host key code when Num Lock changes while it is held.
        int code = location == KeyEvent.KEY_LOCATION_NUMPAD ? scan : event.getKeyCode();
        return (code << 3) | location;
    }
}
