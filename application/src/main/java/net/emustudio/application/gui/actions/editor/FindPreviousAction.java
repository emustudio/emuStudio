/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.actions.editor;

import net.emustudio.application.gui.editor.TabbedEditor;
import net.emustudio.emulib.application.ui.Dialogs;
import org.fife.ui.rtextarea.RTextArea;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.Objects;

public class FindPreviousAction extends AbstractAction {

    private final TabbedEditor editor;
    private final Dialogs dialogs;
    private final Action findAction;

    public FindPreviousAction(TabbedEditor editor, Dialogs dialogs, Action findAction) {
        super("Find previous");
        this.editor = Objects.requireNonNull(editor);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.findAction = Objects.requireNonNull(findAction);

        putValue(ACCELERATOR_KEY, KeyStroke.getKeyStroke(RTextArea.isOSX() ? KeyEvent.VK_G : KeyEvent.VK_F3,
                (RTextArea.isOSX() ? RTextArea.getDefaultModifier() : 0) | KeyEvent.SHIFT_DOWN_MASK));
        putValue(MNEMONIC_KEY, KeyEvent.VK_S);
    }

    @Override
    public void actionPerformed(ActionEvent actionEvent) {
        editor.findPrevious().ifPresentOrElse(found -> {
            if (!found) {
                dialogs.showInfo("Text was not found", "Find previous");
            }
        }, () -> findAction.actionPerformed(actionEvent));
    }
}
