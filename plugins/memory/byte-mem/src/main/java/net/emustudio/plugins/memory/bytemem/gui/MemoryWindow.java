/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem.gui;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.AnnotationListener;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.CPUListener;
import net.emustudio.emulib.plugin.memory.MemoryListener;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.NumberField;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.memory.bytemem.MemoryContextImpl;
import net.emustudio.plugins.memory.bytemem.MemoryImage;
import net.emustudio.plugins.memory.bytemem.api.AddressRange;

import java.io.IOException;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Window with the cells of the memory: one page of one bank at a time, in hexadecimal or as characters. Arrows at an
 * edge of the page continue in the next row or page. Cells can be edited, found and loaded from images; the memory can be
 * dumped and erased. ROM ranges can be changed until emuStudio is closed, or saved to the settings.
 */
public class MemoryWindow {
    private static final String TITLE_LOAD = "Load memory image";
    private static final String TITLE_DUMP = "Dump memory";
    private static final String TITLE_GO_TO = "Go to address";
    private static final int VALUE_LENGTH = 9;
    private static final int LABEL_LENGTH = 28;
    private static final int ROM_LINE_LENGTH = 48;

    private final GUI gui;
    private final Dialogs dialogs;
    private final AddressDialog addressDialog;
    private final MemoryContextImpl memory;
    private final MemoryImage image;
    private final MemoryTableModel model;
    private final Annotations annotations;
    private final Optional<CPUContext> cpu;
    private final Runnable saveRom;
    private final MemoryListener listener = this::memoryChanged;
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
    private final CPUListener cpuListener = new CPUListener() {
        @Override
        public void runStateChanged(CPU.RunState state) {
            table.update();
        }

        @Override
        public void internalStateChanged() {
            table.update();
        }
    };

    private final Window window;
    private final Table table;
    private final Panel search;
    private final TextField pattern;
    private final Choice<MemorySearch.Mode> mode;
    private final Choice<ByteOrder> byteOrder;
    private final Label searchResult;
    private final TextField selectedAddress;
    private final TextField selectedDec;
    private final TextField selectedOct;
    private final TextField selectedChar;
    private final TextField selectedHex;
    private final TextField selectedBin;
    private final TextField selectedLabel;
    private final NumberField page;
    private final Label cpuBank;

    private volatile int selected = -1;
    private volatile int shownCpuBank = -1;
    private boolean searching; // UI thread only
    private byte[] foundSequence; // UI thread only
    private int foundAddress = -1; // UI thread only
    private Path directory; // UI thread only
    private boolean listening; // UI thread only

    /**
     * Creates the window.
     *
     * @param title          title
     * @param applicationApi emuStudio
     * @param memory         memory
     * @param image          loads and dumps the memory
     * @param cpu            CPU, for the current instruction; empty if the memory does not know the CPU
     * @param saveRom        saves ROM ranges of the memory to the settings
     */
    public MemoryWindow(String title, ApplicationApi applicationApi, MemoryContextImpl memory, MemoryImage image,
                        Optional<CPUContext> cpu, Runnable saveRom) {
        this.gui = applicationApi.getGUI();
        this.dialogs = applicationApi.getDialogs();
        this.addressDialog = new AddressDialog(gui, memory);
        this.memory = Objects.requireNonNull(memory);
        this.image = Objects.requireNonNull(image);
        this.annotations = applicationApi.getAnnotations();
        this.cpu = Objects.requireNonNull(cpu);
        this.saveRom = Objects.requireNonNull(saveRom);
        this.model = new MemoryTableModel(memory, annotations, cpu);
        this.window = gui.window(title).onKey(this::keyChanged);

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
        toolbar.button("Find", this::openSearch)
                .icon(MemoryWindow.class.getResource("icons/find.svg"))
                .shortcut(Key.ctrl('F'))
                .tooltip("Find bytes, text or a number, from the selected cell");
        toolbar.button("Find next", () -> find(true))
                .icon(MemoryWindow.class.getResource("icons/move-down.svg"))
                .shortcut(Key.of(Key.Code.F3));
        toolbar.button("Find previous", () -> find(false))
                .icon(MemoryWindow.class.getResource("icons/move-up.svg"))
                .shortcut(Key.of(Key.Code.F3).withShift());
        toolbar.separator();
        toolbar.toggle("ASCII")
                .icon(MemoryWindow.class.getResource("icons/ascii.svg"))
                .tooltip("Show cells as characters")
                .onChange(this::setAscii);
        toolbar.separator();
        toolbar.button("Erase", this::erase)
                .icon(MemoryWindow.class.getResource("icons/erase-memory.svg"))
                .tooltip("Set all cells to 0, in all banks; ROM is kept");
        toolbar.separator();
        toolbar.button("ROM", this::showRom)
                .icon(MemoryWindow.class.getResource("icons/read-only.svg"))
                .tooltip("Show and change read-only addresses");

        search = window.column().visible(false);
        Panel query = search.row();
        pattern = query.textField("Find:").length(24).grow()
                .tooltip("Bytes separated by spaces (3E 0A, 0x3E 10d), text, or one number (1000, 0x3E8, -5, 3.14)")
                .onEnter(text -> find(true));
        mode = query.choice("as", List.of(MemorySearch.Mode.values())).select(MemorySearch.Mode.BYTES);
        byteOrder = query.choice("", List.of(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN))
                .format(order -> (order == ByteOrder.LITTLE_ENDIAN) ? "Little endian" : "Big endian")
                .select(ByteOrder.LITTLE_ENDIAN)
                .enabled(false)
                .tooltip("Order of bytes of a number: little endian has the lowest byte first");
        mode.onChange(selectedMode -> byteOrder.enabled(selectedMode.isNumber()));
        searchResult = search.label("");

        table = window.table(model).onEdit(model::edit).grow().style(Style.MONOSPACE);
        table.onSelect(this::select);

        int banks = memory.getBanksCount();
        model.setBank(memory.getSelectedBank());
        Panel control = window.section("Memory control").row();
        page = control.numberField("Page number:", 0, model.getPageCount() - 1).onChange(value -> turnTo((int) value));
        control.label("/");
        control.label(String.valueOf(model.getPageCount())).style(Style.BOLD);
        control.numberField("Memory bank:", 0, banks - 1)
                .value(model.getBank())
                .enabled(banks > 1)
                .onChange(value -> showBank((int) value))
                .tooltip("Bank shown in the window. It does not change the bank of the CPU. Addresses from "
                        + memory.formatAddress(memory.getCommonBoundary()) + " are common to all banks.");
        control.label("/");
        control.label(String.valueOf(banks)).style(Style.BOLD);
        cpuBank = control.label("").style(Style.MUTED);

        Panel cell = window.section("Selected value").grid(2).gap(6);
        selectedAddress = valueField(cell, "Address:");
        Panel numbers = cell.row("Value:");
        selectedDec = valueField(numbers, "");
        numbers.label("(dec)");
        selectedOct = valueField(numbers, "");
        numbers.label("(oct)");
        selectedChar = valueField(cell, "Symbol:");
        numbers = cell.row(" ");
        selectedHex = valueField(numbers, "");
        numbers.label("(hex)");
        selectedBin = valueField(numbers, "");
        numbers.label("(bin)");
        selectedLabel = valueField(cell, "Label:").length(LABEL_LENGTH);

        window.onClose(this::stopListening);
    }

    /**
     * Opens the window, or brings it to the front.
     */
    public void show() {
        if (!listening) {
            memory.addMemoryListener(listener);
            annotations.addListener(annotationListener);
            cpu.ifPresent(context -> context.addCPUListener(cpuListener));
            listening = true;
        }
        showCpuBank();
        showSelected();
        table.update();
        window.show();
        table.focus();
    }

    private static TextField valueField(Panel panel, String label) {
        return panel.textField(label).length(VALUE_LENGTH).editable(false).style(Style.MONOSPACE);
    }

    private void stopListening() {
        memory.removeMemoryListener(listener);
        annotations.removeListener(annotationListener);
        cpu.ifPresent(context -> context.removeCPUListener(cpuListener));
        listening = false;
    }

    private void memoryChanged(int from, int to) {
        table.update();
        int address = shownAddress();
        if (address >= from && address <= to) {
            showSelected();
        }
        if (memory.getSelectedBank() != shownCpuBank) {
            showCpuBank();
            showSelected();
        }
    }

    private void annotationChanged(Annotation annotation) {
        table.update();
        int address = shownAddress();
        if (address >= annotation.getStart() && address < annotation.getEnd()) {
            showSelected();
        }
    }

    private boolean keyChanged(KeyEvent event) {
        Key key = event.getKey();
        if (!event.isPressed() || key.isShift() || key.isCtrl() || key.isAlt()) {
            return false;
        }
        switch (key.getCode()) {
            case LEFT:
                return moveBy(-1);
            case RIGHT:
                return moveBy(1);
            case UP:
                return moveBy(-MemoryTableModel.CELLS_IN_ROW);
            case DOWN:
                return moveBy(MemoryTableModel.CELLS_IN_ROW);
            case PAGE_UP:
                return turnBy(-1);
            case PAGE_DOWN:
                return turnBy(1);
            case ESCAPE:
                return closeSearch();
            default:
                return false;
        }
    }

    /**
     * Moves the selected cell. The first cell of the memory follows the last one.
     */
    private boolean moveBy(int cells) {
        selectCell((selected < 0) ? shownAddress() : Math.floorMod(selected + cells, memory.getSize()));
        return true;
    }

    private boolean turnBy(int pages) {
        turnTo(Math.floorMod(model.getPage() + pages, model.getPageCount()));
        return true;
    }

    /**
     * Shows a page. The selected cell stays at its place in the window, if the memory does not end before it.
     */
    private void turnTo(int newPage) {
        int address = newPage * MemoryTableModel.CELLS_IN_PAGE;
        if (selected < 0) {
            showPage(newPage);
            showSelected();
        } else {
            selectCell(Math.min(address + selected % MemoryTableModel.CELLS_IN_PAGE, memory.getSize() - 1));
        }
    }

    private void showPage(int newPage) {
        if (newPage != model.getPage()) {
            model.setPage(newPage);
            table.update();
        }
        if (page.getValue() != newPage) {
            page.value(newPage);
        }
    }

    private void select(int row, int column) {
        boolean isCell = row >= 0 && column > MemoryTableModel.COLUMN_ADDRESS && model.hasCell(model.address(row, column));
        selected = isCell ? model.address(row, column) : -1;
        showSelected();
    }

    private int shownAddress() {
        int address = selected;
        return (address < 0) ? model.address(0, 1) : address;
    }

    private void showSelected() {
        int address = shownAddress();
        int value = model.getValue(address) & 0xFF;
        selectedAddress.text(Numbers.formatHexDigits(address, memory.getAddressBits()));
        selectedDec.text(Numbers.formatUnsigned(value, 8));
        selectedOct.text(Integer.toOctalString(value));
        selectedChar.text(Numbers.formatChar(value));
        selectedHex.text(Numbers.formatHexDigits(value, 8));
        selectedBin.text(Numbers.formatBinary(value, 8));
        String labels = model.getLabels(address);
        selectedLabel.text(labels).tooltip(labels);
    }

    private void showCpuBank() {
        int bank = memory.getSelectedBank();
        shownCpuBank = bank;
        if (memory.getBanksCount() > 1) {
            cpuBank.text("CPU uses bank " + bank);
        }
    }

    private void showBank(int bank) {
        model.setBank(bank);
        model.setFound(0, 0);
        foundAddress = -1;
        table.update();
        showSelected();
    }

    private void setAscii(boolean ascii) {
        model.setAscii(ascii);
        table.update();
    }

    private void selectCell(int address) {
        showPage(address / MemoryTableModel.CELLS_IN_PAGE);
        table.select(MemoryTableModel.row(address), MemoryTableModel.column(address));
        selected = address;
        showSelected();
    }

    private void goToAddress() {
        addressDialog.askAddress(TITLE_GO_TO, "Go to", shownAddress()).ifPresent(address -> {
            selectCell(address);
            table.focus();
        });
    }

    private void openSearch() {
        showSearch();
        pattern.focus();
    }

    private void showSearch() {
        searching = true;
        search.visible(true);
    }

    private boolean closeSearch() {
        if (!searching) {
            return false;
        }
        searching = false;
        search.visible(false);
        searchResult.text("");
        model.setFound(0, 0);
        table.update();
        table.focus();
        return true;
    }

    /**
     * Finds the nearest match from the selected cell, or from the first shown one. A repeated search skips the match which
     * was found before.
     */
    private void find(boolean forward) {
        if (pattern.getText().isEmpty()) {
            openSearch();
            return;
        }
        showSearch();
        byte[] sequence;
        try {
            sequence = MemorySearch.parse(pattern.getText(), mode.getSelected().orElse(MemorySearch.Mode.BYTES),
                    byteOrder.getSelected().orElse(ByteOrder.LITTLE_ENDIAN));
        } catch (IllegalArgumentException e) {
            searchResult.text(e.getMessage()).style(Style.ERROR);
            pattern.focus();
            return;
        }
        int from = shownAddress();
        if (from == foundAddress && Arrays.equals(sequence, foundSequence)) {
            from += forward ? 1 : -1;
        }
        Optional<MemorySearch.Match> found = MemorySearch.find(memory, model.getBank(), sequence, from, forward);
        if (found.isPresent()) {
            MemorySearch.Match match = found.get();
            model.setFound(match.address, sequence.length);
            searchResult.text("Match " + match.number + " of " + match.count + " at "
                    + Numbers.formatHexDigits(match.address, memory.getAddressBits())).style();
            selectCell(match.address);
        } else {
            model.setFound(0, 0);
            searchResult.text("Not found").style(Style.ERROR);
        }
        foundSequence = sequence;
        foundAddress = found.map(match -> match.address).orElse(-1);
        table.update();
    }

    private void erase() {
        memory.clear();
    }

    private void showRom() {
        Window dialog = gui.dialog("Read-only memory");
        Label ranges = dialog.label(formatRom()).wrap(ROM_LINE_LENGTH);
        Toggle save = dialog.toggle("Save to the settings of the computer")
                .tooltip("Closing this dialog replaces ROM in the settings, so it stays after emuStudio is closed");
        Panel buttons = dialog.row();
        buttons.button("Add ROM...", () -> changeRom(true, ranges))
                .tooltip("Make addresses read-only");
        buttons.button("Remove ROM...", () -> changeRom(false, ranges))
                .tooltip("Make addresses writable");
        buttons.label("").grow();
        buttons.button("Close", dialog::close).primary();
        dialog.show();
        if (save.isOn()) {
            saveRom.run();
        }
    }

    private String formatRom() {
        List<AddressRange> ranges = memory.getReadOnlyRanges();
        return ranges.isEmpty() ? "All cells are writable."
                : ranges.stream().map(AddressRange::toString).collect(Collectors.joining(", "));
    }

    private void changeRom(boolean readOnly, Label ranges) {
        String title = readOnly ? "Add ROM" : "Remove ROM";
        String note = "The cells will be " + (readOnly ? "read-only" : "writable")
                + " until emuStudio is closed. To keep it longer, save it to the settings in the previous dialog.";
        addressDialog.askRange(title, title, note, shownAddress()).ifPresent(range -> {
            memory.setReadOnly(range, readOnly);
            ranges.text(formatRom());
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
