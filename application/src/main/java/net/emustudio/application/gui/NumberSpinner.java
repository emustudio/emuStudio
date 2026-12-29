/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import net.emustudio.emulib.number.Numbers;

import javax.swing.*;
import javax.swing.text.DefaultFormatterFactory;
import java.text.ParseException;

/**
 * Spinner with whole numbers. The user can write them in every format of {@link Numbers}, e.g. {@code 0x1F}.
 */
public final class NumberSpinner extends JSpinner {

    public NumberSpinner(int value, int min, int max) {
        super(new SpinnerNumberModel(value, min, max, 1));
        ((DefaultEditor) getEditor()).getTextField().setFormatterFactory(new DefaultFormatterFactory(
                new JFormattedTextField.AbstractFormatter() {
                    @Override
                    public Object stringToValue(String text) throws ParseException {
                        try {
                            int number = Numbers.parseInt(text.trim());
                            if (number >= min && number <= max) {
                                return number;
                            }
                        } catch (NumberFormatException ignored) {
                            // the last number is shown again
                        }
                        throw new ParseException(text, 0);
                    }

                    @Override
                    public String valueToString(Object value) {
                        return String.valueOf(value);
                    }
                }
        ));
    }

    public int getNumber() {
        return (Integer) getValue();
    }
}
