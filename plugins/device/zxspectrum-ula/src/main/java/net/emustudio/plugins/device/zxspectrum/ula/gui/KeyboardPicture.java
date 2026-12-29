/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula.gui;

import net.emustudio.emulib.ui.Area;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.Image;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.plugins.device.zxspectrum.ula.Keyboard;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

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
    private final Map<Integer, Consumer<Boolean>> pressedLooks = new HashMap<>(); // of keys by their numbers
    private final List<Toggle> shifts = new ArrayList<>();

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
                .state(Image.State.HOVERED, resource("keyboard-hover.png"))
                .state(Image.State.PRESSED, resource("keyboard-pressed.png"));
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
        keyboard.setShiftsReleasedListener(() -> shifts.forEach(shift -> shift.on(false)));
        keyboard.setHostKeysListener(
                keys -> pressedLooks.forEach((key, look) -> look.accept(keys.contains(key))));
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
        Area area = Area.rectangle(x, y, width, height);
        String name = fields[6];
        if (fields[1].equals("1")) {
            Toggle shift = picture.toggle(area, name).onChange(down -> keyboard.click(key, down));
            shifts.add(shift);
            pressedLooks.put(key, shift::pressed);
        } else {
            Button button = picture.button(area, name, () -> {
            }).onPress(down -> keyboard.click(key, down));
            pressedLooks.put(key, button::pressed);
        }
    }

    private static URL resource(String name) {
        return Objects.requireNonNull(KeyboardPicture.class.getResource("keyboard/" + name), name);
    }
}
