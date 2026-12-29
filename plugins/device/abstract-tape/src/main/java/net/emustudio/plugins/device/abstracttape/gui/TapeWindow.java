/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.abstracttape.gui;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.abstracttape.AbstractTapeContextImpl;
import net.emustudio.plugins.device.abstracttape.api.TapeSymbol;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Window with the cells of the tape. If the tape is editable, the user can change the symbols. Windows of all tapes dock
 * next to each other.
 */
@ThreadSafe
public class TapeWindow {
    private static final String SYMBOL_HELP = "A number, or a string. Write a string which looks like a number in quotes: '5'";
    private static final String DOCK_GROUP = "abstract-tape";
    private static final String TITLE_OPEN = "Load tape";
    private static final String TITLE_SAVE = "Save tape";

    private final AbstractTapeContextImpl tape;
    private final Dialogs dialogs;
    private final Window window;
    private final Table table;
    private final List<Button> editButtons;

    @GuardedBy("this")
    private String title;
    @GuardedBy("this")
    private int head = -1;
    @GuardedBy("this")
    private boolean editable = true; // new buttons are enabled

    public TapeWindow(ApplicationApi applicationApi, AbstractTapeContextImpl tape) {
        this.tape = Objects.requireNonNull(tape);
        this.dialogs = applicationApi.getDialogs();
        this.title = tape.getTitle();
        this.window = applicationApi.getGUI().window(title).dock(DOCK_GROUP);

        Toolbar toolbar = window.toolbar();
        Button add = toolbar.button("Add", this::addSymbol)
                .icon(TapeWindow.class.getResource("icons/move-down.svg"))
                .tooltip("Add a symbol after the last one");
        Button insert = toolbar.button("Insert", this::insertSymbol)
                .icon(TapeWindow.class.getResource("icons/move-up.svg"))
                .tooltip("Insert a symbol before the selected cell");
        Button remove = toolbar.button("Remove", this::removeSymbol)
                .icon(TapeWindow.class.getResource("icons/remove.svg"))
                .tooltip("Remove the selected cell; the next symbols move to the left");
        Button clear = toolbar.button("Clear", tape::clear)
                .icon(TapeWindow.class.getResource("icons/clear.svg"))
                .tooltip("Remove all symbols");
        toolbar.separator();
        Button open = toolbar.button("Load", this::load)
                .icon(TapeWindow.class.getResource("icons/open-file.svg"))
                .shortcut(Key.ctrl('O'))
                .tooltip("Load the tape from a text file with one symbol per line");
        toolbar.button("Save", this::save)
                .icon(TapeWindow.class.getResource("icons/save.svg"))
                .shortcut(Key.ctrl('S'))
                .tooltip("Save the tape to a text file with one symbol per line");
        this.editButtons = List.of(add, insert, remove, clear, open);

        TapeTableModel model = new TapeTableModel(tape);
        this.table = window.table(model).onEdit(model::edit).grow().tooltip(SYMBOL_HELP);
        tape.addChangeListener(this::tapeChanged);
        tapeChanged();
    }

    /**
     * Opens the window, or brings it to the front.
     */
    public void show() {
        window.show();
    }

    private void tapeChanged() {
        String newTitle = tape.getTitle();
        int newHead = tape.getHeadPosition();
        boolean newEditable = tape.isEditable();
        boolean titleChanged;
        boolean headChanged;
        boolean editableChanged;
        synchronized (this) {
            titleChanged = !newTitle.equals(title);
            headChanged = newHead != head;
            editableChanged = newEditable != editable;
            title = newTitle;
            head = newHead;
            editable = newEditable;
        }
        if (titleChanged) {
            window.title(newTitle);
        }
        if (editableChanged) {
            for (Button button : editButtons) {
                button.enabled(newEditable);
            }
        }
        table.update();
        if (headChanged && tape.isHighlightHeadPosition()) {
            table.select(newHead, TapeTableModel.COLUMN_SYMBOL);
        }
    }

    private void addSymbol() {
        readSymbol("Add symbol").ifPresent(tape::append);
    }

    private void insertSymbol() {
        int position = selectedPosition();
        readSymbol("Insert symbol").ifPresent(symbol -> tape.insertAt(position, symbol));
    }

    private void removeSymbol() {
        tape.deleteAt(selectedPosition());
    }

    private int selectedPosition() {
        int row = table.getSelectedRow();
        return (row < 0) ? tape.getHeadPosition() : row;
    }

    private Optional<TapeSymbol> readSymbol(String dialogTitle) {
        return dialogs.readString(SYMBOL_HELP, dialogTitle, "").map(TapeSymbol::guess).filter(symbol -> {
            if (symbol.isEmpty()) {
                return false;
            }
            if (!tape.getAcceptedTypes().contains(symbol.type)) {
                dialogs.showError("The tape does not accept " + symbol.type.name().toLowerCase(Locale.ROOT) + "s", dialogTitle);
                return false;
            }
            return true;
        });
    }

    private void load() {
        dialogs.openFile(TITLE_OPEN, null, List.of()).ifPresent(file -> {
            try {
                tape.load(file);
            } catch (IOException e) {
                dialogs.showError("Cannot load " + file + ": " + e.getMessage(), TITLE_OPEN);
            }
        });
    }

    private void save() {
        dialogs.saveFile(TITLE_SAVE, null, List.of()).ifPresent(file -> {
            try {
                tape.save(file);
            } catch (IOException e) {
                dialogs.showError("Cannot save " + file + ": " + e.getMessage(), TITLE_SAVE);
            }
        });
    }
}
