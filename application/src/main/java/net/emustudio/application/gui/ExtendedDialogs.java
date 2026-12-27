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
package net.emustudio.application.gui;

import net.emustudio.emulib.ui.Dialogs;

import java.awt.*;
import java.util.Optional;

/**
 * Dialogs with shortcuts used by emuStudio itself.
 */
public interface ExtendedDialogs extends Dialogs {

    default void setParent(Component component) {

    }

    default void showError(String message) {
        showError(message, "Error");
    }

    default void showInfo(String message) {
        showInfo(message, "Information");
    }

    default Answer ask(String message) {
        return ask(message, "Confirmation");
    }

    default Optional<String> readString(String message, String title) {
        return readString(message, title, "");
    }
}
