/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ram.gui;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.memory.ram.MemoryContextImpl;
import net.emustudio.plugins.memory.ram.api.RamProgram;
import net.emustudio.plugins.memory.ram.api.RamValue;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Window with the program in the memory.
 */
public class MemoryWindow {
    public static final FileType TEXT = new FileType("Human-readable dump", "txt");
    public static final List<FileType> DUMP_TYPES = List.of(TEXT, RamProgram.IMAGE);

    private static final String TITLE_LOAD = "Load program image";
    private static final String TITLE_DUMP = "Dump memory";

    private final ApplicationApi applicationApi;
    private final MemoryContextImpl memory;
    private final Window window;
    private final Label inputs;
    private volatile List<?> shownInputs;

    public MemoryWindow(String title, ApplicationApi applicationApi, MemoryContextImpl memory) {
        this.applicationApi = Objects.requireNonNull(applicationApi);
        this.memory = Objects.requireNonNull(memory);
        this.window = applicationApi.getGUI().window(title);

        Toolbar toolbar = window.toolbar();
        toolbar.button("Load image", this::loadImage)
                .icon(MemoryWindow.class.getResource("icons/open-file.svg"))
                .shortcut(Key.ctrl('O'))
                .tooltip("Load a program image (.bram) and reset the CPU");
        toolbar.button("Dump", this::dump)
                .icon(MemoryWindow.class.getResource("icons/save.svg"))
                .shortcut(Key.ctrl('S'))
                .tooltip("Save the memory as a program image (.bram) or as text (.txt)");
        toolbar.separator();
        toolbar.button("Erase", memory::clear)
                .icon(MemoryWindow.class.getResource("icons/erase-memory.svg"))
                .tooltip("Remove the program from the memory");

        inputs = window.label("").style(Style.MUTED)
                .tooltip("Symbols which the program puts on the input tape at reset");
        Table table = window.table(new MemoryTableModel(memory)).wholeRows().grow();
        memory.addMemoryListener((from, to) -> {
            table.update();
            updateInputs();
        });
        updateInputs();
    }

    /**
     * Opens the window, or brings it to the front.
     */
    public void show() {
        window.show();
    }

    private void updateInputs() {
        List<RamValue> values = memory.getInputs();
        if (values == shownInputs) {
            return;
        }
        shownInputs = values;
        inputs.text("Input: " + (values.isEmpty()
                ? "(from the tape)"
                : values.stream().map(RamValue::toString).collect(Collectors.joining(" "))));
    }

    private void loadImage() {
        Dialogs dialogs = applicationApi.getDialogs();
        dialogs.openFile(TITLE_LOAD, null, List.of(RamProgram.IMAGE)).ifPresent(file -> {
            try {
                memory.load(RamProgram.load(file));
                MachineControl control = applicationApi.getMachineControl();
                control.setProgramStart(0);
                control.resetCpu(0);
            } catch (IOException e) {
                dialogs.showError("Cannot load " + file + ": " + e.getMessage(), TITLE_LOAD);
            }
        });
    }

    private void dump() {
        Dialogs dialogs = applicationApi.getDialogs();
        dialogs.saveFile(TITLE_DUMP, null, DUMP_TYPES).ifPresent(file -> {
            try {
                if (TEXT.matches(file)) {
                    memory.dumpText(file);
                } else {
                    memory.toProgram().save(file);
                }
            } catch (IOException e) {
                dialogs.showError("Cannot save " + file + ": " + e.getMessage(), TITLE_DUMP);
            }
        });
    }
}
