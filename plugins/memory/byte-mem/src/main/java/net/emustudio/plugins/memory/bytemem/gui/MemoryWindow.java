/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem.gui;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.AnnotationListener;
import net.emustudio.emulib.application.annotations.Annotations;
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

/**
 * Window with the cells of the memory: one bank at a time, in hexadecimal or as characters. Cells can be edited, found
 * and loaded from images; the memory can be dumped and erased. ROM ranges can be changed until emuStudio is closed.
 * Labels and comments color their cells.
 */
public class MemoryWindow {
    private static final String TITLE_LOAD = "Load memory image";
    private static final String TITLE_DUMP = "Dump memory";
    private static final String TITLE_GO_TO = "Go to address";

    private final Dialogs dialogs;
    private final AddressDialog addressDialog;
    private final MemoryContextImpl memory;
    private final MemoryImage image;
    private final MemoryTableModel model;
    private final MemoryListener listener = this::memoryChanged;
    private final Annotations annotations;
    private final AnnotationListener annotationListener = new AnnotationListener() {
        @Override
        public void added(Annotation annotation) {
            annotationChanged(annotation);
        }

        @Override
        public void removed(Annotation annotation) {
            annotationChanged(annotation);
        }
    };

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
    private final TextField selectedLabel;
    private final Label banks;
    private final Label rom;

    private volatile int selected = -1;
    private volatile int shownCpuBank = -1;
    private Path directory; // UI thread only
    private boolean listening; // UI thread only

    public MemoryWindow(String title, ApplicationApi applicationApi, MemoryContextImpl memory, MemoryImage image) {
        this.dialogs = applicationApi.getDialogs();
        this.addressDialog = new AddressDialog(applicationApi.getGUI(), memory);
        this.memory = Objects.requireNonNull(memory);
        this.image = Objects.requireNonNull(image);
        this.annotations = applicationApi.getAnnotations();
        this.model = new MemoryTableModel(memory, annotations);
        this.window = applicationApi.getGUI().window(title);

        Toolbar toolbar = window.toolbar();
        toolbar.button("Load image", this::loadImage)
                .icon(MemoryWindow.class.getResource("icons/open-file.svg"))
                .shortcut(Key.ctrl('O'))
                .tooltip("Load a binary or Intel HEX image into the memory, including ROM");
        toolbar.button("Dump", this::dump)
                .icon(MemoryWindow.class.getResource("icons/save.svg"))
                .shortcut(Key.ctrl('S'))
                .tooltip("Save the shown bank as " + image.getDumpTypes().stream()
                        .map(type -> type.getDescription() + " (." + type.getExtensions().get(0) + ")")
                        .collect(Collectors.joining(", ")));
        toolbar.separator();
        toolbar.button("Go to", this::goToAddress)
                .icon(MemoryWindow.class.getResource("icons/goto-address.svg"))
                .shortcut(Key.ctrl('G'))
                .tooltip("Go to an address");
        toolbar.button("Find", this::focusSearch)
                .icon(MemoryWindow.class.getResource("icons/find.svg"))
                .shortcut(Key.ctrl('F'))
                .tooltip("Find bytes or text");
        toolbar.toggle("ASCII")
                .icon(MemoryWindow.class.getResource("icons/ascii.svg"))
                .tooltip("Show cells as characters")
                .onChange(this::setAscii);
        toolbar.separator();
        toolbar.button("Erase", this::erase)
                .icon(MemoryWindow.class.getResource("icons/erase-memory.svg"))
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
                            + memory.formatAddress(memory.getCommonBoundary()) + " are common to all banks.");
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
        selectedLabel = cell.textField("Label").length(16).editable(false)
                .tooltip("Labels of the address in the compiled program");

        Panel status = window.row();
        rom = status.label("").grow();
        status.button("Add ROM...", () -> changeRom(true))
                .tooltip("Make addresses read-only until emuStudio is closed. Settings define ROM at start.");
        status.button("Remove ROM...", () -> changeRom(false))
                .tooltip("Make addresses writable until emuStudio is closed. Settings define ROM at start.");

        window.onClose(this::stopListening);
    }

    /**
     * Opens the window, or brings it to the front.
     */
    public void show() {
        if (!listening) {
            memory.addMemoryListener(listener);
            annotations.addListener(annotationListener);
            listening = true;
        }
        showStatus();
        showSelected();
        table.update();
        window.show();
    }

    private void stopListening() {
        memory.removeMemoryListener(listener);
        annotations.removeListener(annotationListener);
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

    private void annotationChanged(Annotation annotation) {
        table.update();
        int address = selected;
        if (address >= annotation.getStart() && address < annotation.getEnd()) {
            showSelected();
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
            selectedLabel.text("");
            return;
        }
        int value = model.getValue(address) & 0xFF;
        selectedAddress.text(memory.formatAddress(address));
        selectedHex.text(Numbers.formatHex(value, 8));
        selectedDec.text(Numbers.formatUnsigned(value, 8));
        selectedOct.text(Integer.toOctalString(value));
        selectedBin.text(Numbers.formatBinary(value, 8));
        selectedChar.text(Numbers.formatChar(value));
        selectedLabel.text(model.getLabels(address));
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
        addressDialog.askAddress(TITLE_GO_TO, "Go to", Math.max(selected, 0)).ifPresent(this::selectCell);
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
            searchResult.text("Found at " + memory.formatAddress(address)).style();
            selectCell(address);
        }
        table.update();
    }

    private void erase() {
        memory.clear();
    }

    private void changeRom(boolean readOnly) {
        String title = readOnly ? "Add ROM" : "Remove ROM";
        String note = "The cells will be " + (readOnly ? "read-only" : "writable")
                + " until emuStudio is closed. Settings define ROM at start.";
        addressDialog.askRange(title, title, note, Math.max(selected, 0)).ifPresent(range -> {
            memory.setReadOnly(range, readOnly);
            showStatus();
            table.update();
        });
    }

    private void loadImage() {
        Optional<Path> chosen = dialogs.openFile(TITLE_LOAD, directory, MemoryImage.IMAGE_TYPES);
        if (chosen.isEmpty()) {
            return;
        }
        Path file = chosen.get();
        directory = file.toAbsolutePath().getParent();
        boolean askAddress = !MemoryImage.hasAddresses(file);
        AddressDialog.ImagePlace place = new AddressDialog.ImagePlace(model.getBank(), 0);
        if (askAddress || memory.getBanksCount() > 1) {
            Optional<AddressDialog.ImagePlace> answer = addressDialog.askImagePlace(TITLE_LOAD,
                    file.getFileName().toString(), askAddress, memory.getBanksCount(), place.bank);
            if (answer.isEmpty()) {
                return;
            }
            place = answer.get();
        }
        try {
            image.load(file, place.bank, place.address);
        } catch (IOException e) {
            dialogs.showError("Cannot load " + file + ": " + e.getMessage(), TITLE_LOAD);
        }
    }

    private void dump() {
        dialogs.saveFile(TITLE_DUMP, directory, image.getDumpTypes()).ifPresent(file -> {
            directory = file.toAbsolutePath().getParent();
            try {
                image.dump(file, model.getBank());
            } catch (IOException e) {
                dialogs.showError("Cannot save " + file + ": " + e.getMessage(), TITLE_DUMP);
            }
        });
    }
}
