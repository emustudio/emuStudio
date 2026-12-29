/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Label;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

/**
 * A text which the user cannot edit.
 */
@ThreadSafe
public final class LabelWidget extends AbstractWidget<Label> implements Label {
    @GuardedBy("this")
    private String text;
    @GuardedBy("this")
    private int longestLine;
    @GuardedBy("this")
    private boolean centered;
    @GuardedBy("this")
    private boolean shortened;
    @GuardedBy("this")
    private boolean explanation;

    LabelWidget(AbstractWidget<?> parent, String text) {
        super(Objects.requireNonNull(parent));
        this.text = Objects.requireNonNull(text);
    }

    @Override
    public Label text(String text) {
        Objects.requireNonNull(text);
        synchronized (this) {
            this.text = text;
        }
        changed();
        return this;
    }

    @Override
    public Label wrap(int characters) {
        if (characters < 1) {
            throw new IllegalArgumentException("A line needs at least 1 character");
        }
        synchronized (this) {
            this.longestLine = characters;
        }
        changed();
        return this;
    }

    @Override
    public Label shorten() {
        synchronized (this) {
            this.shortened = true;
        }
        layoutChanged();
        return this;
    }

    public synchronized boolean isShortened() {
        return shortened;
    }

    @Override
    public Label center() {
        synchronized (this) {
            this.centered = true;
        }
        layoutChanged();
        return this;
    }

    public synchronized boolean isCentered() {
        return centered;
    }

    /**
     * Places the label close to the widget above it, because it explains that widget. Below a check box, it starts at the
     * same place as the text of the check box.
     *
     * @return this
     */
    public LabelWidget explainAbove() {
        synchronized (this) {
            this.explanation = true;
        }
        layoutChanged();
        return this;
    }

    public synchronized boolean isExplanation() {
        return explanation;
    }

    /**
     * @return text with lines broken as the widget wants
     */
    public synchronized String getText() {
        return (longestLine == 0) ? text : wrap(text, longestLine);
    }

    /**
     * Breaks lines of a text between words.
     *
     * @param text        text
     * @param longestLine number of characters in the longest line; a longer word stays whole
     * @return text with more lines
     */
    public static String wrap(String text, int longestLine) {
        StringBuilder wrapped = new StringBuilder();
        String separator = "";
        for (String line : text.split("\n", -1)) {
            wrapped.append(separator);
            separator = "\n";
            String rest = line;
            while (rest.length() > longestLine) {
                int space = rest.lastIndexOf(' ', longestLine);
                if (space <= 0) {
                    space = rest.indexOf(' ', longestLine);
                }
                if (space <= 0) {
                    break;
                }
                wrapped.append(rest, 0, space).append('\n');
                rest = rest.substring(space + 1);
            }
            wrapped.append(rest);
        }
        return wrapped.toString();
    }
}
