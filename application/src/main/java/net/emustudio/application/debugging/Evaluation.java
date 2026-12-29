/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging;

import net.jcip.annotations.Immutable;

import java.util.Objects;

/**
 * Value of an expression as a text, or a short description of an error.
 */
@Immutable
public final class Evaluation {
    public static final Evaluation BLANK = new Evaluation("", false);

    private final String text;
    private final boolean error;

    private Evaluation(String text, boolean error) {
        this.text = Objects.requireNonNull(text);
        this.error = error;
    }

    static Evaluation value(String text) {
        return new Evaluation(text, false);
    }

    static Evaluation error(String message) {
        return new Evaluation("error: " + message, true);
    }

    public String getText() {
        return text;
    }

    public boolean isError() {
        return error;
    }

    @Override
    public String toString() {
        return text;
    }
}
