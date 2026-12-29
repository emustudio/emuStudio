/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.jcip.annotations.Immutable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * What is around the pixels of a screen: the picture, and its parts which the user can turn or which shine. A change
 * creates a new object.
 */
@Immutable
public final class PixelScreenLook {
    static final PixelScreenLook NONE = new PixelScreenLook(null, List.of(), List.of());

    public final ScreenBackground background; // null if there is none
    public final List<Knob> knobs;
    public final List<Lamp> lamps;

    private PixelScreenLook(ScreenBackground background, List<Knob> knobs, List<Lamp> lamps) {
        this.background = background;
        this.knobs = List.copyOf(knobs);
        this.lamps = List.copyOf(lamps);
    }

    PixelScreenLook withBackground(ScreenBackground background) {
        return new PixelScreenLook(background, knobs, lamps);
    }

    PixelScreenLook withKnob(Knob knob) {
        List<Knob> newKnobs = new ArrayList<>(knobs);
        newKnobs.add(knob);
        return new PixelScreenLook(background, newKnobs, lamps);
    }

    PixelScreenLook withValue(int index, int value) {
        List<Knob> newKnobs = new ArrayList<>(knobs);
        Knob knob = knobs.get(index);
        newKnobs.set(index, new Knob(knob.name, knob.x, knob.y, knob.radius, knob.isSwitch, value, knob.onChange));
        return new PixelScreenLook(background, newKnobs, lamps);
    }

    PixelScreenLook withLamp(Lamp lamp) {
        List<Lamp> newLamps = new ArrayList<>(lamps);
        newLamps.removeIf(old -> old.x == lamp.x && old.y == lamp.y);
        newLamps.add(lamp);
        return new PixelScreenLook(background, knobs, newLamps);
    }

    private static void checkRadius(int radius) {
        if (radius < 1) {
            throw new IllegalArgumentException("The radius must be at least 1 pixel");
        }
    }

    /**
     * A knob or a switch. A switch has only the lowest and the highest value.
     */
    @Immutable
    public static final class Knob {
        public static final int OFF = 0;
        public static final int MIDDLE = 50;
        public static final int ON = 100;

        public final String name;
        public final int x;
        public final int y;
        public final int radius;
        public final boolean isSwitch;
        public final int value;
        final IntConsumer onChange;

        Knob(String name, int x, int y, int radius, boolean isSwitch, int value, IntConsumer onChange) {
            checkRadius(radius);
            this.name = name;
            this.x = x;
            this.y = y;
            this.radius = radius;
            this.isSwitch = isSwitch;
            this.value = value;
            this.onChange = onChange;
        }
    }

    /**
     * A lamp.
     */
    @Immutable
    public static final class Lamp {
        public final int x;
        public final int y;
        public final int radius;
        public final boolean on;

        Lamp(int x, int y, int radius, boolean on) {
            checkRadius(radius);
            this.x = x;
            this.y = y;
            this.radius = radius;
            this.on = on;
        }
    }
}
