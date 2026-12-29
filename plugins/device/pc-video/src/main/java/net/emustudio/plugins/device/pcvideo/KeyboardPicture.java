/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.Image;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Picture of the IBM PC/XT keyboard with working keys. Ctrl, Shift and Alt stay pressed until the next click.
 */
final class KeyboardPicture implements KeyboardView {
    private static final int WIDTH = 898;
    private static final int HEIGHT = 280;
    private static final int EXPORT_SCALE = 2; // pictures have twice as many pixels, for displays with high resolution

    private final Image picture;

    KeyboardPicture(Container container, XtKeyboardContext keyboard) {
        picture = container.image(resource("keyboard.png"))
                .size(WIDTH, HEIGHT)
                .keyImages(resource("keyboard-hover.png"), resource("keyboard-pressed.png"));
        URL layout = resource("keyboard-keys.tsv");
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(layout.openStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                addKey(line.split("\t", 7), keyboard);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the layout of the XT keyboard", e);
        }
        picture.visible(false);
    }

    @Override
    public void visible(boolean visible) {
        picture.visible(visible);
    }

    @Override
    public void clearModifiers() {
        picture.releaseKeys();
    }

    /**
     * @param fields XT make code, 1 for a modifier, x, y, width, height, name
     */
    private void addKey(String[] fields, XtKeyboardContext keyboard) {
        int scanCode = Integer.parseInt(fields[0]);
        int x = Integer.parseInt(fields[2]) * EXPORT_SCALE;
        int y = Integer.parseInt(fields[3]) * EXPORT_SCALE;
        int width = Integer.parseInt(fields[4]) * EXPORT_SCALE;
        int height = Integer.parseInt(fields[5]) * EXPORT_SCALE;
        String name = fields[6];
        if (fields[1].equals("1")) {
            picture.lockingKey(name, x, y, width, height, down -> keyboard.setOverlayKey(scanCode, down));
        } else {
            picture.key(name, x, y, width, height, down -> keyboard.setOverlayKey(scanCode, down));
        }
    }

    private static URL resource(String name) {
        return Objects.requireNonNull(KeyboardPicture.class.getResource("keyboard/" + name), name);
    }
}
