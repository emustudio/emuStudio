/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Widget;

import java.util.Objects;

/**
 * Editor of a source code. It is only for emuStudio itself, and only a terminal can show it; the graphical interface has
 * its own editor.
 */
public final class EditorWidget extends AbstractWidget<EditorWidget> implements Widget<EditorWidget> {
    private final EditorText text = new EditorText();
    private Runnable onChange = () -> {
    };

    EditorWidget(AbstractWidget<?> parent) {
        super(Objects.requireNonNull(parent));
        text.onChange(() -> {
            changed();
            onChange.run();
        });
    }

    /**
     * @return edited text; use it only in the UI thread
     */
    public EditorText getText() {
        return text;
    }

    /**
     * @param action called in the UI thread after the text, the caret or the selection changes
     * @return this
     */
    public EditorWidget onChange(Runnable action) {
        this.onChange = Objects.requireNonNull(action);
        return this;
    }
}
