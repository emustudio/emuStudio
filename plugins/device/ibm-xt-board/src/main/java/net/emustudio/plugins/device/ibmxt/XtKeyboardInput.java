/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;

import java.awt.event.KeyEvent;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Combines physical and on-screen input into a single XT key stream. */
final class XtKeyboardInput implements XtKeyboardContext {
    private XtKeyboard keyboard;
    private final Map<Integer, Integer> hostKeys = new LinkedHashMap<>();
    private final Set<Integer> overlayKeys = new LinkedHashSet<>();

    synchronized void attach(XtKeyboard keyboard) {
        hostKeys.clear();
        overlayKeys.clear();
        this.keyboard = keyboard;
    }

    @Override
    public String getName() {
        return "IBM XT keyboard";
    }

    @Override
    public synchronized void keyPressed(KeyEvent event) {
        if (keyboard == null) return;
        int scan = XtKeyboard.scanCode(event);
        if (scan != 0) {
            boolean alreadyHeld = isHeld(scan);
            boolean repeated = hostKeys.putIfAbsent(hostKey(event, scan), scan) != null;
            if (!alreadyHeld || repeated) keyboard.enqueue(scan);
            event.consume();
        }
    }

    @Override
    public synchronized void keyReleased(KeyEvent event) {
        Integer scan = hostKeys.remove(hostKey(event, XtKeyboard.scanCode(event)));
        if (scan != null) {
            releaseIfUnheld(scan);
            event.consume();
        }
    }

    @Override
    public synchronized void setOverlayKey(int scan, boolean down) {
        if (keyboard == null) return;
        if (down) {
            boolean alreadyHeld = isHeld(scan);
            overlayKeys.add(scan);
            if (!alreadyHeld) keyboard.enqueue(scan);
        } else if (overlayKeys.remove(scan)) {
            releaseIfUnheld(scan);
        }
    }

    @Override
    public synchronized void releaseKeys() {
        if (keyboard == null) return;
        Set<Integer> held = new LinkedHashSet<>(hostKeys.values());
        held.addAll(overlayKeys);
        hostKeys.clear();
        overlayKeys.clear();
        held.forEach(scan -> keyboard.enqueue(scan | 0x80));
    }

    private boolean isHeld(int scan) {
        return hostKeys.containsValue(scan) || overlayKeys.contains(scan);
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
