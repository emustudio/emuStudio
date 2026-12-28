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
package net.emustudio.plugins.memory.bytemem.gui;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.memory.MemoryListener;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.memory.bytemem.MemoryContextImpl;
import net.emustudio.plugins.memory.bytemem.MemoryImage;
import net.emustudio.plugins.memory.bytemem.api.AddressRange;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Window with the cells of the memory: one bank at a time, in hexadecimal or as characters. Cells can be edited, found
 * and loaded from images; the memory can be dumped and erased. ROM ranges can be changed until emuStudio is closed.
 */
public class MemoryWindow {
    private static final String TITLE_LOAD = "Load memory image";
    private static final String TITLE_DUMP = "Dump memory";
    private static final String TITLE_GO_TO = "Go to address";
    private static final String TITLE_ROM = "ROM";

    private final Dialogs dialogs;
    private final MemoryContextImpl memory;
    private final MemoryImage image;
    private final MemoryTableModel model;
    private final MemoryListener listener = this::memoryChanged;

    private final Window window;
    private final Table table;
    private final TextField pattern;
    private final Choice<MemorySearch.Mode> mode;
    private final Label searchResult;
    private final TextField selectedAddress;
    private final TextField selectedHex;
    private final TextField selectedDec;
    private final TextField selectedOct;
    private final TextField selectedBin;
    private final TextField selectedChar;
    private final Label banks;
    private final Label rom;

    private volatile int selected = -1;
    private volatile int shownCpuBank = -1;
    private Path directory; // UI thread only
    private boolean listening; // UI thread only

    public MemoryWindow(String title, ApplicationApi applicationApi, MemoryContextImpl memory, MemoryImage image) {
        this.dialogs = applicationApi.getDialogs();
        this.memory = Objects.requireNonNull(memory);
        this.image = Objects.requireNonNull(image);
        this.model = new MemoryTableModel(memory);
        this.window = applicationApi.getGUI().window(title);

        Toolbar toolbar = window.toolbar();
        toolbar.button("Load image", this::loadImage)
                .icon(MemoryWindow.class.getResource("document-open.png"))
                .shortcut(Key.ctrl('O'))
                .tooltip("Load a binary or Intel HEX image into the memory, including ROM");
        toolbar.button("Dump", this::dump)
                .icon(MemoryWindow.class.getResource("document-save.png"))
                .shortcut(Key.ctrl('S'))
                .tooltip("Save the shown bank as Intel HEX (.hex), binary (.bin) or text (.txt)");
        toolbar.separator();
        toolbar.button("Go to", this::goToAddress)
                .icon(MemoryWindow.class.getResource("format-indent-more.png"))
                .shortcut(Key.ctrl('G'))
                .tooltip("Go to an address");
        toolbar.button("Find", this::focusSearch)
                .icon(MemoryWindow.class.getResource("edit-find.png"))
                .shortcut(Key.ctrl('F'))
                .tooltip("Find bytes or text");
        toolbar.toggle("ASCII")
                .icon(MemoryWindow.class.getResource("ascii-mode.png"))
                .tooltip("Show cells as characters")
                .onChange(this::setAscii);
        toolbar.separator();
        toolbar.button("Erase", this::erase)
                .icon(MemoryWindow.class.getResource("edit-clear.png"))
                .tooltip("Set all cells to 0, in all banks; ROM is kept");
        if (memory.getBanksCount() > 1) {
            List<Integer> bankNumbers = new ArrayList<>();
            for (int bank = 0; bank < memory.getBanksCount(); bank++) {
                bankNumbers.add(bank);
            }
            toolbar.separator();
            toolbar.choice("Bank", bankNumbers)
                    .select(memory.getSelectedBank())
                    .onChange(this::showBank)
                    .tooltip("Bank shown in the window. It does not change the bank of the CPU. Addresses from "
                            + Numbers.formatHex(memory.getCommonBoundary(), 16) + " are common to all banks.");
            model.setBank(memory.getSelectedBank());
            banks = toolbar.label("");
        } else {
            banks = null;
        }

        Panel search = window.row();
        pattern = search.textField("Find").length(24)
                .tooltip("Bytes separated by spaces (3E 0A, 0x3E 10d), or text")
                .onEnter(text -> find(true));
        mode = search.choice("as", List.of(MemorySearch.Mode.values())).select(MemorySearch.Mode.BYTES);
        search.button("Next", () -> find(true)).shortcut(Key.of(Key.Code.F3));
        search.button("Previous", () -> find(false)).shortcut(Key.of(Key.Code.F3).withShift());
        searchResult = search.label("").grow();

        table = window.table(model).grow()
                .tooltip("Hexadecimal digits are hexadecimal; other numbers can have a radix, e.g. 0x3E, 62d, 0b111110");
        table.onSelect(this::select);

        Panel cell = window.section("Selected cell").row();
        selectedAddress = cell.textField("Address").length(7).editable(false);
        selectedHex = cell.textField("Hex").length(5).editable(false);
        selectedDec = cell.textField("Dec").length(4).editable(false);
        selectedOct = cell.textField("Oct").length(4).editable(false);
        selectedBin = cell.textField("Bin").length(9).editable(false);
        selectedChar = cell.textField("Char").length(2).editable(false);

        Panel status = window.row();
        rom = status.label("").grow();
        status.button("Add ROM", () -> changeRom(true))
                .tooltip("Make addresses read-only until emuStudio is closed. Settings define ROM at start.");
        status.button("Remove ROM", () -> changeRom(false))
                .tooltip("Make addresses writable until emuStudio is closed. Settings define ROM at start.");

        window.onClose(this::stopListening);
    }

    /**
     * Opens the window, or brings it to the front.
     */
    public void show() {
        if (!listening) {
            memory.addMemoryListener(listener);
            listening = true;
        }
        showStatus();
        showSelected();
        table.update();
        window.show();
    }

    private void stopListening() {
        memory.removeMemoryListener(listener);
        listening = false;
    }

    private void memoryChanged(int from, int to) {
        table.update();
        int address = selected;
        if (address >= from && address <= to) {
            showSelected();
        }
        if (memory.getSelectedBank() != shownCpuBank) {
            showBanks();
        }
    }

    private void select(int row, int column) {
        selected = (column == MemoryTableModel.COLUMN_ADDRESS) ? -1 : MemoryTableModel.address(row, column);
        showSelected();
    }

    private void showSelected() {
        int address = selected;
        if (address < 0) {
            selectedAddress.text("");
            selectedHex.text("");
            selectedDec.text("");
            selectedOct.text("");
            selectedBin.text("");
            selectedChar.text("");
            return;
        }
        int value = model.getValue(address) & 0xFF;
        selectedAddress.text(Numbers.formatHex(address, 16));
        selectedHex.text(Numbers.formatHex(value, 8));
        selectedDec.text(Numbers.formatUnsigned(value, 8));
        selectedOct.text(Integer.toOctalString(value));
        selectedBin.text(Numbers.formatBinary(value, 8));
        selectedChar.text(Numbers.formatChar(value));
    }

    private void showStatus() {
        showBanks();
        List<AddressRange> ranges = memory.getReadOnlyRanges();
        String text = "ROM: " + (ranges.isEmpty() ? "none" : ranges.stream()
                .map(AddressRange::toString).collect(Collectors.joining(", ")));
        rom.text(text).tooltip(text);
    }

    private void showBanks() {
        int cpuBank = memory.getSelectedBank();
        shownCpuBank = cpuBank;
        if (banks != null) {
            banks.text("CPU uses bank " + cpuBank);
        }
    }

    private void showBank(int bank) {
        model.setBank(bank);
        model.setFound(0, 0);
        table.update();
        showSelected();
    }

    private void setAscii(boolean ascii) {
        model.setAscii(ascii);
        table.update();
    }

    private void selectCell(int address) {
        table.select(MemoryTableModel.row(address), MemoryTableModel.column(address));
        selected = address;
        showSelected();
    }

    private void goToAddress() {
        readAddress("Address:", TITLE_GO_TO, Math.max(selected, 0)).ifPresent(this::selectCell);
    }

    private Optional<Integer> readAddress(String message, String title, int initial) {
        String text = Numbers.formatHex(initial, 16);
        while (true) {
            Optional<String> answer = dialogs.readString(message, title, text);
            if (answer.isEmpty()) {
                return Optional.empty();
            }
            text = answer.get().trim();
            try {
                int address = Numbers.parseInt(text);
                if (address >= 0 && address < MemoryContextImpl.SIZE) {
                    return Optional.of(address);
                }
            } catch (NumberFormatException ignored) {
                // asked again below
            }
            dialogs.showError("Address must be from 0x0000 to 0xFFFF", title);
        }
    }

    private void focusSearch() {
        pattern.focus();
    }

    private void find(boolean forward) {
        byte[] sequence;
        try {
            sequence = MemorySearch.parse(pattern.getText(), mode.getSelected().orElse(MemorySearch.Mode.BYTES));
        } catch (IllegalArgumentException e) {
            searchResult.text(e.getMessage()).style(Style.ERROR);
            return;
        }
        int from = (selected < 0) ? (forward ? 0 : -1) : (forward ? selected + 1 : selected - 1);
        int address = MemorySearch.find(memory, model.getBank(), sequence, from, forward);
        if (address < 0) {
            model.setFound(0, 0);
            searchResult.text("Not found").style(Style.ERROR);
        } else {
            model.setFound(address, sequence.length);
            searchResult.text("Found at " + Numbers.formatHex(address, 16)).style();
            selectCell(address);
        }
        table.update();
    }

    private void erase() {
        memory.clear();
    }

    private void changeRom(boolean readOnly) {
        String what = readOnly ? "ROM" : "RAM";
        int initial = Math.max(selected, 0);
        Optional<Integer> from = readAddress("First address of the new " + what + ":", TITLE_ROM, initial);
        if (from.isEmpty()) {
            return;
        }
        Optional<Integer> to = readAddress("Last address of the new " + what + ":", TITLE_ROM, from.get());
        if (to.isEmpty()) {
            return;
        }
        if (from.get() > to.get()) {
            dialogs.showError("The first address must not be after the last one", TITLE_ROM);
            return;
        }
        memory.setReadOnly(new AddressRange(from.get(), to.get()), readOnly);
        showStatus();
        table.update();
    }

    private void loadImage() {
        Optional<Path> chosen = dialogs.openFile(TITLE_LOAD, directory, MemoryImage.IMAGE_TYPES);
        if (chosen.isEmpty()) {
            return;
        }
        Path file = chosen.get();
        directory = file.toAbsolutePath().getParent();
        int address = 0;
        if (!MemoryImage.hasAddresses(file)) {
            Optional<Integer> answer = readAddress("Address of the image:", TITLE_LOAD, 0);
            if (answer.isEmpty()) {
                return;
            }
            address = answer.get();
        }
        int bank = model.getBank();
        if (memory.getBanksCount() > 1) {
            Optional<Integer> answer = dialogs.choose("Bank of the image:", TITLE_LOAD,
                    IntStream.range(0, memory.getBanksCount()).boxed().collect(Collectors.toList()), bank);
            if (answer.isEmpty()) {
                return;
            }
            bank = answer.get();
        }
        try {
            image.load(file, bank, address);
        } catch (IOException e) {
            dialogs.showError("Cannot load " + file + ": " + e.getMessage(), TITLE_LOAD);
        }
    }

    private void dump() {
        dialogs.saveFile(TITLE_DUMP, directory, MemoryImage.DUMP_TYPES).ifPresent(file -> {
            directory = file.toAbsolutePath().getParent();
            try {
                image.dump(file, model.getBank());
            } catch (IOException e) {
                dialogs.showError("Cannot save " + file + ": " + e.getMessage(), TITLE_DUMP);
            }
        });
    }
}
