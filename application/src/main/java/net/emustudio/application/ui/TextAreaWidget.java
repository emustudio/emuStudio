/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.TextArea;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * More lines of text, which scroll.
 */
@ThreadSafe
public final class TextAreaWidget extends AbstractWidget<TextArea> implements TextArea {
    private volatile Consumer<String> onChange;

    @GuardedBy("this")
    private final StringBuilder text = new StringBuilder();
    @GuardedBy("this")
    private long replacements;
    @GuardedBy("this")
    private boolean editable;

    TextAreaWidget(AbstractWidget<?> parent) {
        super(Objects.requireNonNull(parent));
    }

    @Override
    public TextArea text(String text) {
        Objects.requireNonNull(text);
        synchronized (this) {
            this.text.setLength(0);
            this.text.append(text);
            replacements++;
        }
        changed();
        return this;
    }

    @Override
    public TextArea append(String text) {
        Objects.requireNonNull(text);
        if (text.isEmpty()) {
            return this;
        }
        synchronized (this) {
            this.text.append(text);
        }
        changed();
        return this;
    }

    @Override
    public synchronized String getText() {
        return text.toString();
    }

    @Override
    public TextArea editable(boolean editable) {
        synchronized (this) {
            this.editable = editable;
        }
        changed();
        return this;
    }

    @Override
    public TextArea onChange(Consumer<String> action) {
        this.onChange = action;
        return this;
    }

    public synchronized boolean isEditable() {
        return editable;
    }

    /**
     * Returns what a view must draw to show the current text.
     *
     * @param known what the view shows; null if it shows nothing yet
     * @return the whole text if it was replaced since then, otherwise the text added at the end
     */
    public synchronized Update getUpdate(Update known) {
        if (known == null || known.replacements != replacements || known.length > text.length()) {
            return new Update(true, text.toString(), replacements, text.length());
        }
        return new Update(false, text.substring(known.length), replacements, text.length());
    }

    /**
     * The user edited the text.
     *
     * @param newText whole new text
     * @return what the view shows now
     */
    public Update userEdited(String newText) {
        Update update;
        synchronized (this) {
            if (text.toString().equals(newText)) {
                return new Update(false, "", replacements, text.length());
            }
            text.setLength(0);
            text.append(newText);
            update = new Update(false, "", replacements, text.length());
        }
        Consumer<String> action = onChange;
        if (action != null) {
            call(() -> action.accept(newText));
        }
        return update;
    }

    /**
     * A change of the text, for a view.
     */
    public static final class Update {
        private final boolean whole;
        private final String text;
        private final long replacements;
        private final int length;

        Update(boolean whole, String text, long replacements, int length) {
            this.whole = whole;
            this.text = text;
            this.replacements = replacements;
            this.length = length;
        }

        /**
         * @return true if the text replaces everything, false if it is added at the end
         */
        public boolean isWhole() {
            return whole;
        }

        public String getText() {
            return text;
        }
    }
}
