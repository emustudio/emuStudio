/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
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
