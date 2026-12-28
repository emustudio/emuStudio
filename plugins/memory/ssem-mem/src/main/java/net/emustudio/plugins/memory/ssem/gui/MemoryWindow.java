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
package net.emustudio.plugins.memory.ssem.gui;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.memory.ssem.MemoryContextImpl;
import net.emustudio.plugins.memory.ssem.MemoryImage;

import java.io.IOException;
import java.util.List;
import java.util.Objects;

/**
 * Window with the bits of the memory. A double click or Enter on a bit inverts it.
 */
public class MemoryWindow {
    private static final String TITLE_LOAD = "Load memory image";
    private static final String TITLE_DUMP = "Dump memory";

    private final ApplicationApi applicationApi;
    private final MemoryContextImpl memory;
    private final MemoryImage image;
    private final Window window;

    public MemoryWindow(String title, ApplicationApi applicationApi, MemoryContextImpl memory, MemoryImage image) {
        this.applicationApi = Objects.requireNonNull(applicationApi);
        this.memory = Objects.requireNonNull(memory);
        this.image = Objects.requireNonNull(image);
        this.window = applicationApi.getGUI().window(title);

        Toolbar toolbar = window.toolbar();
        toolbar.button("Load image", this::loadImage)
                .icon(MemoryWindow.class.getResource("document-open.png"))
                .shortcut(Key.ctrl('O'))
                .tooltip("Load a memory image (.bssem) and reset the CPU to its start");
        toolbar.button("Dump", this::dump)
                .icon(MemoryWindow.class.getResource("document-save.png"))
                .shortcut(Key.ctrl('S'))
                .tooltip("Save the memory as a memory image (.bssem) or as text (.txt)");
        toolbar.separator();
        toolbar.button("Erase", memory::clear)
                .icon(MemoryWindow.class.getResource("clear.png"))
                .tooltip("Set all bits to 0");

        MemoryTableModel model = new MemoryTableModel(memory);
        Table table = window.table(model).grow().tooltip("Double click or Enter on a bit inverts it");
        table.onOpen(model::toggleBit);
        memory.addMemoryListener((from, to) -> table.update());
    }

    /**
     * Opens the window, or brings it to the front.
     */
    public void show() {
        window.show();
    }

    private void loadImage() {
        Dialogs dialogs = applicationApi.getDialogs();
        dialogs.openFile(TITLE_LOAD, null, List.of(MemoryImage.IMAGE)).ifPresent(file -> {
            try {
                image.load(file);
                int entryPoint = image.getEntryPoint();
                MachineControl control = applicationApi.getMachineControl();
                control.setProgramStart(entryPoint);
                control.resetCpu(entryPoint);
            } catch (IOException e) {
                dialogs.showError("Cannot load " + file + ": " + e.getMessage(), TITLE_LOAD);
            }
        });
    }

    private void dump() {
        Dialogs dialogs = applicationApi.getDialogs();
        dialogs.saveFile(TITLE_DUMP, null, MemoryImage.DUMP_TYPES).ifPresent(file -> {
            try {
                image.dump(file);
            } catch (IOException e) {
                dialogs.showError("Cannot save " + file + ": " + e.getMessage(), TITLE_DUMP);
            }
        });
    }
}
