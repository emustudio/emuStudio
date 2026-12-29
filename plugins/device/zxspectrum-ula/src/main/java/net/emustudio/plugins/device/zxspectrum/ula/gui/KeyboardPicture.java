/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula.gui;

import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.Image;
import net.emustudio.plugins.device.zxspectrum.ula.Keyboard;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Picture of the ZX Spectrum 48K keyboard with working keys. Shifts stay pressed until the next key is released. Keys
 * held on the host keyboard look pressed, too.
 */
final class KeyboardPicture {
    // Pictures have twice as many pixels, for displays with high resolution
    private static final int WIDTH = 898;
    private static final int HEIGHT = 326;

    private final Image picture;
    private final Keyboard keyboard;
    private final Map<Integer, String> names = new HashMap<>(); // of keys by their numbers

    /**
     * Adds the picture, which is hidden at first.
     *
     * @param container place for the picture
     * @param keyboard  keyboard
     */
    KeyboardPicture(Container container, Keyboard keyboard) {
        this.keyboard = keyboard;
        this.picture = container.image(resource("keyboard.png"))
                .size(WIDTH, HEIGHT)
                .keyImages(resource("keyboard-hover.png"), resource("keyboard-pressed.png"));
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(resource("keyboard-keys.tsv").openStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                addKey(line.split("\t", 7));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the layout of the ZX Spectrum keyboard", e);
        }
        picture.visible(false);
        keyboard.setShiftsReleasedListener(picture::releaseKeys);
        keyboard.setHostKeysListener(
                keys -> picture.pressedKeys(keys.stream().map(names::get).collect(Collectors.toSet())));
    }

    /**
     * Shows or hides the keyboard. Clicked keys are released.
     */
    void visible(boolean visible) {
        keyboard.releaseClicked();
        picture.visible(visible);
    }

    /**
     * @param fields number of the key, 1 for a shift, x, y, width, height, name
     */
    private void addKey(String[] fields) {
        int key = Integer.parseInt(fields[0]);
        int x = Integer.parseInt(fields[2]);
        int y = Integer.parseInt(fields[3]);
        int width = Integer.parseInt(fields[4]);
        int height = Integer.parseInt(fields[5]);
        String name = fields[6];
        names.put(key, name);
        if (fields[1].equals("1")) {
            picture.lockingKey(name, x, y, width, height, down -> keyboard.click(key, down));
        } else {
            picture.key(name, x, y, width, height, down -> keyboard.click(key, down));
        }
    }

    private static URL resource(String name) {
        return Objects.requireNonNull(KeyboardPicture.class.getResource("keyboard/" + name), name);
    }
}
