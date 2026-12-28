/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Widget;

import javax.swing.*;
import java.util.Objects;

/**
 * A Swing component inside other widgets. It is only for emuStudio itself, for parts which cannot be described by common
 * widgets, e.g. the source code editor.
 */
public final class ComponentWidget extends AbstractWidget<ComponentWidget> implements Widget<ComponentWidget> {
    private final JComponent component;

    ComponentWidget(AbstractWidget<?> parent, JComponent component) {
        super(Objects.requireNonNull(parent));
        this.component = Objects.requireNonNull(component);
    }

    public JComponent getComponent() {
        return component;
    }
}
