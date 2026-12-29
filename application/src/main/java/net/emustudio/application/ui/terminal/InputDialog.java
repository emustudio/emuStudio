/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.gui2.Button;
import com.googlecode.lanterna.gui2.EmptySpace;
import com.googlecode.lanterna.gui2.GridLayout;
import com.googlecode.lanterna.gui2.Label;
import com.googlecode.lanterna.gui2.Panel;
import com.googlecode.lanterna.gui2.WindowBasedTextGUI;
import com.googlecode.lanterna.gui2.dialogs.DialogWindow;
import com.googlecode.lanterna.gui2.dialogs.MessageDialog;
import com.googlecode.lanterna.gui2.dialogs.MessageDialogBuilder;
import com.googlecode.lanterna.gui2.dialogs.MessageDialogButton;

import java.util.function.Function;

/**
 * Asks for a line of text. Enter confirms it, Escape cancels.
 */
final class InputDialog extends DialogWindow {
    private final Field field;
    private final Function<String, String> validator;
    private String result;

    /**
     * @param title       title
     * @param description text above the field; may be empty
     * @param initial     initial text
     * @param columns     width of the field
     * @param validator   returns an error message for wrong text, or null if it is right; may be null
     */
    InputDialog(String title, String description, String initial, int columns, Function<String, String> validator) {
        super(title);
        this.validator = validator;
        this.field = new Field(columns);
        field.setText(initial);
        field.setCaretPosition(initial.length());
        field.onEnter(this::confirm);

        Panel buttons = new Panel(new GridLayout(2).setHorizontalSpacing(1));
        buttons.addComponent(new Button("OK", this::confirm));
        buttons.addComponent(new Button("Cancel", this::close));

        Panel content = new Panel(new GridLayout(1).setLeftMarginSize(1).setRightMarginSize(1));
        if (!description.isEmpty()) {
            content.addComponent(new Label(description));
            content.addComponent(new EmptySpace(TerminalSize.ONE));
        }
        content.addComponent(field, GridLayout.createHorizontallyFilledLayoutData(1));
        content.addComponent(new EmptySpace(TerminalSize.ONE));
        content.addComponent(buttons, GridLayout.createLayoutData(
                GridLayout.Alignment.END, GridLayout.Alignment.CENTER, false, false
        ));
        setComponent(content);
        setCloseWindowWithEscape(true);
    }

    @Override
    public String showDialog(WindowBasedTextGUI textGUI) {
        result = null;
        super.showDialog(textGUI);
        return result;
    }

    /**
     * Shows a message, which Enter or Escape closes.
     *
     * @param textGUI text UI
     * @param title   title
     * @param message message
     */
    static void showMessage(WindowBasedTextGUI textGUI, String title, String message) {
        MessageDialog dialog = new MessageDialogBuilder()
                .setTitle(title)
                .setText(message)
                .addButton(MessageDialogButton.OK)
                .build();
        dialog.setCloseWindowWithEscape(true);
        dialog.showDialog(textGUI);
    }

    private void confirm() {
        String text = field.getText();
        String error = (validator == null) ? null : validator.apply(text);
        if (error != null) {
            showMessage(getTextGUI(), getTitle(), error);
            return;
        }
        result = text;
        close();
    }
}
