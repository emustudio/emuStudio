/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.emulib.application.ui.Dialogs;
import org.fife.ui.rtextarea.RTextArea;

import javax.swing.*;
import java.awt.event.KeyEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

import static net.emustudio.application.gui.framework.EmuStudioGui.action;

/**
 * Source code editor menu and toolbar actions.
 */
final class EditorActions {
    private static final String ICONS = "/net/emustudio/application/gui/icons/";
    static final KeyStroke CLOSE_TAB_SHORTCUT = KeyStroke.getKeyStroke(
            RTextArea.isOSX() ? KeyEvent.VK_W : KeyEvent.VK_F4, RTextArea.getDefaultModifier());

    private EditorActions() {
    }

    static Action find(Runnable showFind) {
        Objects.requireNonNull(showFind);
        return withKeys(action("Find...", ICONS + "find.png", "Find text...", e -> showFind.run()),
                KeyStroke.getKeyStroke(KeyEvent.VK_F, RTextArea.getDefaultModifier()), KeyEvent.VK_F);
    }

    static Action replace(Runnable showReplace) {
        Objects.requireNonNull(showReplace);
        return withKeys(action("Replace...", ICONS + "replace.png", "Find/replace text...", e -> showReplace.run()),
                KeyStroke.getKeyStroke(KeyEvent.VK_R, RTextArea.getDefaultModifier()), KeyEvent.VK_R);
    }

    static Action findNext(TabbedEditor editor, Dialogs dialogs, Action findAction) {
        return findAgain("Find next", editor::findNext, dialogs, findAction, 0, KeyEvent.VK_N);
    }

    static Action findPrevious(TabbedEditor editor, Dialogs dialogs, Action findAction) {
        return findAgain("Find previous", editor::findPrevious, dialogs, findAction, KeyEvent.SHIFT_DOWN_MASK,
                KeyEvent.VK_S);
    }

    private static Action findAgain(String name, Supplier<Optional<Boolean>> search, Dialogs dialogs,
                                    Action findAction, int modifiers, int mnemonic) {
        Objects.requireNonNull(dialogs);
        Objects.requireNonNull(findAction);
        return withKeys(action(name, null, null, e -> search.get().ifPresentOrElse(found -> {
                    if (!found) dialogs.showInfo("Text was not found", name);
                }, () -> findAction.actionPerformed(e))),
                KeyStroke.getKeyStroke(RTextArea.isOSX() ? KeyEvent.VK_G : KeyEvent.VK_F3,
                        (RTextArea.isOSX() ? RTextArea.getDefaultModifier() : 0) | modifiers),
                mnemonic);
    }

    static Action newFile(Editor editor, Runnable clearCompilerOutput, Runnable updateTitle) {
        Objects.requireNonNull(editor);
        Objects.requireNonNull(clearCompilerOutput);
        Objects.requireNonNull(updateTitle);
        return withKeys(action("New tab", ICONS + "new-file.png", "New editor tab", e -> {
            editor.newFile();
            clearCompilerOutput.run();
            updateTitle.run();
        }), KeyStroke.getKeyStroke(KeyEvent.VK_T, KeyEvent.CTRL_DOWN_MASK), KeyEvent.VK_N);
    }

    static Action openFile(Editor editor, Runnable clearCompilerOutput, Runnable updateTitle) {
        Objects.requireNonNull(editor);
        Objects.requireNonNull(clearCompilerOutput);
        Objects.requireNonNull(updateTitle);
        return withKeys(action("Open...", ICONS + "open-file.png", "Open file...", e -> {
            if (editor.openFile()) {
                clearCompilerOutput.run();
                updateTitle.run();
            }
        }), KeyStroke.getKeyStroke(KeyEvent.VK_O, KeyEvent.CTRL_DOWN_MASK), KeyEvent.VK_O);
    }

    static Action saveFile(Editor editor, Runnable updateTitle) {
        Objects.requireNonNull(editor);
        Objects.requireNonNull(updateTitle);
        return withKeys(action("Save", ICONS + "save.png", "Save file", e -> {
            if (editor.saveFile()) updateTitle.run();
        }), KeyStroke.getKeyStroke(KeyEvent.VK_S, KeyEvent.CTRL_DOWN_MASK), KeyEvent.VK_S);
    }

    static Action saveFileAs(Editor editor, Runnable updateTitle) {
        Objects.requireNonNull(editor);
        Objects.requireNonNull(updateTitle);
        return withKeys(action("Save As...", null, "Save file as...", e -> {
            if (editor.saveFileAs()) updateTitle.run();
        }), null, KeyEvent.VK_A);
    }

    static Action closeTab(TabbedEditor editor, Runnable updateTitle) {
        Objects.requireNonNull(editor);
        Objects.requireNonNull(updateTitle);
        return withKeys(action("Close tab", null, "Close current editor tab", e -> {
            if (editor.closeCurrent()) updateTitle.run();
        }), CLOSE_TAB_SHORTCUT, null);
    }

    private static Action withKeys(Action action, KeyStroke accelerator, Integer mnemonic) {
        if (accelerator != null) action.putValue(Action.ACCELERATOR_KEY, accelerator);
        if (mnemonic != null) action.putValue(Action.MNEMONIC_KEY, mnemonic);
        return action;
    }
}
