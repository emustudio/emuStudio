/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Dialogs;

import java.awt.*;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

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

    /**
     * An item offered by {@link #choose(String, String, List, Object, Function)}. Dialogs show it by its text.
     */
    final class Choice<T> {
        private final T item;
        private final String text;

        private Choice(T item, String text) {
            this.item = item;
            this.text = text;
        }

        /**
         * Prepares items for a dialog.
         *
         * @param items   items
         * @param initial item selected at first
         * @param format  returns the text of an item
         * @param <T>     type of items
         * @return choices, in the same order
         * @throws IllegalArgumentException if the initial item is not among the items
         */
        public static <T> List<Choice<T>> of(List<T> items, T initial, Function<? super T, String> format) {
            if (!items.contains(initial)) {
                throw new IllegalArgumentException("The initial item is not among the items: " + initial);
            }
            return items.stream().map(item -> new Choice<>(item, format.apply(item))).collect(Collectors.toList());
        }

        public T getItem() {
            return item;
        }

        @Override
        public String toString() {
            return text;
        }
    }
}
