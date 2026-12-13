/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.actions.editor;

import org.fife.ui.rtextarea.RTextArea;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.Objects;

import static net.emustudio.application.gui.framework.EmuStudioGui.loadIcon;

public class FindAction extends AbstractAction {
    private final Runnable showFind;

    public FindAction(Runnable showFind) {
        super("Find...", loadIcon("/net/emustudio/application/gui/icons/find.png"));
        this.showFind = Objects.requireNonNull(showFind);

        putValue(SHORT_DESCRIPTION, "Find text...");
        putValue(ACCELERATOR_KEY, KeyStroke.getKeyStroke(KeyEvent.VK_F, RTextArea.getDefaultModifier()));
        putValue(MNEMONIC_KEY, KeyEvent.VK_F);
    }

    @Override
    public void actionPerformed(ActionEvent e) {
        showFind.run();
    }
}
