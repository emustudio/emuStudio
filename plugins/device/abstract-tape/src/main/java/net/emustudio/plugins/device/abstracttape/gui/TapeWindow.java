/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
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
 * Window with the cells of the tape. If the tape is editable, the user can change the symbols.
 */
@ThreadSafe
public class TapeWindow {
    private static final String SYMBOL_HELP = "A number, or a string. Write a string which looks like a number in quotes: '5'";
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
    private boolean editable;

    public TapeWindow(ApplicationApi applicationApi, AbstractTapeContextImpl tape) {
        this.tape = Objects.requireNonNull(tape);
        this.dialogs = applicationApi.getDialogs();
        this.title = tape.getTitle();
        this.window = applicationApi.getGUI().window(title);

        Toolbar toolbar = window.toolbar();
        Button add = toolbar.button("Add", this::addSymbol)
                .icon(TapeWindow.class.getResource("go-down.png"))
                .tooltip("Add a symbol after the last one");
        Button insert = toolbar.button("Insert", this::insertSymbol)
                .icon(TapeWindow.class.getResource("go-up.png"))
                .tooltip("Insert a symbol before the selected cell");
        Button remove = toolbar.button("Remove", this::removeSymbol)
                .tooltip("Remove the selected cell; the next symbols move to the left");
        Button clear = toolbar.button("Clear", tape::clear)
                .icon(TapeWindow.class.getResource("clear.png"))
                .tooltip("Remove all symbols");
        toolbar.separator();
        Button open = toolbar.button("Load", this::load)
                .icon(TapeWindow.class.getResource("document-open.png"))
                .shortcut(Key.ctrl('O'))
                .tooltip("Load the tape from a text file with one symbol per line");
        toolbar.button("Save", this::save)
                .icon(TapeWindow.class.getResource("document-save.png"))
                .shortcut(Key.ctrl('S'))
                .tooltip("Save the tape to a text file with one symbol per line");
        this.editButtons = List.of(add, insert, remove, clear, open);

        this.table = window.table(new TapeTableModel(tape)).grow().tooltip(SYMBOL_HELP);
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
