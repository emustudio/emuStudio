/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.TextField;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * A field with one line of text.
 */
@ThreadSafe
public final class TextFieldWidget extends AbstractWidget<TextField> implements TextField {
    private final String label;
    private volatile Consumer<String> onChange;
    private volatile Consumer<String> onEnter;

    @GuardedBy("this")
    private String text = "";
    @GuardedBy("this")
    private boolean editable = true;
    @GuardedBy("this")
    private int length;

    TextFieldWidget(AbstractWidget<?> parent, String label) {
        super(Objects.requireNonNull(parent));
        this.label = Objects.requireNonNull(label);
    }

    @Override
    public TextField text(String text) {
        Objects.requireNonNull(text);
        synchronized (this) {
            this.text = text;
        }
        changed();
        return this;
    }

    @Override
    public synchronized String getText() {
        return text;
    }

    @Override
    public TextField editable(boolean editable) {
        synchronized (this) {
            this.editable = editable;
        }
        changed();
        return this;
    }

    @Override
    public TextField length(int characters) {
        if (characters < 1) {
            throw new IllegalArgumentException("The length must be at least 1");
        }
        synchronized (this) {
            this.length = characters;
        }
        layoutChanged();
        return this;
    }

    @Override
    public TextField onChange(Consumer<String> action) {
        this.onChange = action;
        return this;
    }

    @Override
    public TextField onEnter(Consumer<String> action) {
        this.onEnter = action;
        changed();
        return this;
    }

    /**
     * Tells whether Enter does something in the field.
     *
     * @return true if there is a callback
     */
    public boolean hasEnterAction() {
        return onEnter != null;
    }

    public String getLabel() {
        return label;
    }

    public synchronized boolean isEditable() {
        return editable;
    }

    /**
     * @return usual number of characters; 0 if not set
     */
    public synchronized int getLength() {
        return length;
    }

    /**
     * The user edited the text.
     *
     * @param text new text
     */
    public void userEdited(String text) {
        synchronized (this) {
            if (this.text.equals(text)) {
                return;
            }
            this.text = text;
        }
        Consumer<String> action = onChange;
        if (action != null) {
            call(() -> action.accept(text));
        }
    }

    /**
     * The user pressed Enter.
     */
    public void userEnter() {
        Consumer<String> action = onEnter;
        if (action != null) {
            String current = getText();
            call(() -> action.accept(current));
        }
    }
}
