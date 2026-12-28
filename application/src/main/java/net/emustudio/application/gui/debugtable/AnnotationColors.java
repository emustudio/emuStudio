/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugtable;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.emulib.application.annotations.Annotation;

import java.awt.*;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * Colors which mark annotated rows of the debugger.
 */
final class AnnotationColors {
    private static final double STRENGTH = 0.2;
    // The text must stay readable, whatever colors the user picks
    private static final double MAX_STRENGTH = 0.45;

    private AnnotationColors() {
    }

    /**
     * @return color which the user chose, or an automatic one
     */
    static Color of(Annotation annotation, AnnotationStore annotations) {
        return annotations.getColor(annotation).orElseGet(() -> automatic(annotation.getStart(), annotation.getEnd()));
    }

    /**
     * @param start first address
     * @param end   address after the last one
     * @return always the same color for the same range; close ranges have different colors
     */
    static Color automatic(int start, int end) {
        int hue = Math.floorMod((start * 31 + end) * 0x9E3779B9, 360);
        return Color.getHSBColor(hue / 360f, 0.55f, 0.78f);
    }

    /**
     * Mixes a background with colors of all annotations. Each color has the same weight, in any order; more annotations
     * make the result stronger.
     */
    static Color tint(Color background, List<Color> colors) {
        if (colors.isEmpty()) {
            return background;
        }
        double strength = Math.min(MAX_STRENGTH, 1 - Math.pow(1 - STRENGTH, colors.size()));
        return new Color(
                mix(background, colors, strength, Color::getRed),
                mix(background, colors, strength, Color::getGreen),
                mix(background, colors, strength, Color::getBlue)
        );
    }

    private static int mix(Color background, List<Color> colors, double strength, ToIntFunction<Color> channel) {
        double average = colors.stream().mapToInt(channel).average().orElseThrow();
        return (int) Math.round(channel.applyAsInt(background) * (1 - strength) + average * strength);
    }
}
