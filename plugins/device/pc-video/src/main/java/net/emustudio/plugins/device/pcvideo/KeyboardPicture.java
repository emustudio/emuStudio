/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.ui.Area;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.Image;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;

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
import java.util.Set;
import java.util.function.Consumer;

/**
 * Picture of the IBM PC/XT keyboard with working keys. Ctrl, Shift and Alt stay pressed until the next click.
 */
final class KeyboardPicture implements KeyboardView {
    private static final int WIDTH = 888;
    private static final int HEIGHT = 270;
    private static final int EXPORT_SCALE = 2; // pictures have twice as many pixels, for displays with high resolution

    private final Image picture;
    private final Map<Integer, Consumer<Boolean>> pressedLooks = new HashMap<>(); // of keys by their make codes
    private final List<Toggle> modifiers = new ArrayList<>();

    /**
     * Adds the picture, which is hidden at first.
     *
     * @param container place for the picture
     * @param keyboard  keyboard
     * @param width     width of the picture
     */
    KeyboardPicture(Container container, XtKeyboardContext keyboard, int width) {
        picture = container.image(resource("keyboard.png"))
                .size(width, (int) Math.ceil((double) width * HEIGHT / WIDTH))
                .grow()
                .state(Image.State.HOVERED, resource("keyboard-hover.png"))
                .state(Image.State.PRESSED, resource("keyboard-pressed.png"));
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
        modifiers.forEach(modifier -> modifier.on(false));
    }

    @Override
    public void showHostKeys(Set<Integer> scanCodes) {
        pressedLooks.forEach((scanCode, look) -> look.accept(scanCodes.contains(scanCode)));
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
        Area area = Area.rectangle(x, y, width, height);
        String name = fields[6];
        if (fields[1].equals("1")) {
            Toggle modifier = picture.toggle(area, name).onChange(down -> keyboard.setOverlayKey(scanCode, down));
            modifiers.add(modifier);
            pressedLooks.put(scanCode, modifier::pressed);
        } else {
            Button key = picture.button(area, name, () -> {
            }).onPress(down -> keyboard.setOverlayKey(scanCode, down));
            pressedLooks.put(scanCode, key::pressed);
        }
    }

    private static URL resource(String name) {
        return Objects.requireNonNull(KeyboardPicture.class.getResource("keyboard/" + name), name);
    }
}
