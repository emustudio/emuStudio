/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem.gui;

import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.memory.bytemem.MemoryContextImpl;
import net.jcip.annotations.ThreadSafe;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * One page (256 cells) of one bank, as the CPU would see it if the bank was selected: 16 rows with 16 cells after the
 * address of the row. Cells show hexadecimal values or characters. Found cells, the current instruction, labels, ROM and
 * banked cells have their own background, in this order; colors of comments are mixed into it. ROM cells cannot be edited.
 * If the memory ends inside the last page, the rest of the page is empty.
 */
@ThreadSafe
public class MemoryTableModel implements TableModel {
    public static final int CELLS_IN_ROW = 16;
    public static final int ROWS_IN_PAGE = 16;
    public static final int CELLS_IN_PAGE = ROWS_IN_PAGE * CELLS_IN_ROW;
    public static final int COLUMN_ADDRESS = 0;

    private static final Pattern HEX_DIGITS = Pattern.compile("[0-9a-fA-F]{1,2}");
    private static final Pattern LINE_BREAK = Pattern.compile("\\s*\\R\\s*");
    private static final Set<Style> CELL_STYLE = Set.of();
    private static final Set<Style> FOUND_STYLE = Set.of(Style.HIGHLIGHT);
    private static final Set<Style> INSTRUCTION_STYLE = Set.of(Style.HIGHLIGHT, Style.ERROR, Style.MUTED);
    private static final Set<Style> LABEL_STYLE = Set.of(Style.HIGHLIGHT, Style.MUTED);
    private static final Set<Style> ROM_STYLE = Set.of(Style.HIGHLIGHT, Style.ERROR);
    private static final Set<Style> BANKED_STYLE = Set.of(Style.HIGHLIGHT, Style.WARNING);

    private final MemoryContextImpl memory;
    private final Annotations annotations;
    private final Optional<CPUContext> cpu;
    private volatile int page;
    private volatile int bank;
    private volatile boolean ascii;
    private volatile long found = -1; // address << 32 | length

    /**
     * Creates the model.
     *
     * @param memory      memory
     * @param annotations annotations of the memory, for labels and comments
     * @param cpu         CPU, for the current instruction; empty if the memory does not know the CPU
     */
    public MemoryTableModel(MemoryContextImpl memory, Annotations annotations, Optional<CPUContext> cpu) {
        this.memory = Objects.requireNonNull(memory);
        this.annotations = Objects.requireNonNull(annotations);
        this.cpu = Objects.requireNonNull(cpu);
    }

    /**
     * Returns the address of a cell in the shown page.
     *
     * @param row    row
     * @param column column of the cell (1 - 16)
     * @return address
     */
    public int address(int row, int column) {
        return page * CELLS_IN_PAGE + row * CELLS_IN_ROW + column - 1;
    }

    /**
     * @param address address
     * @return row of the address in its page
     */
    public static int row(int address) {
        return address % CELLS_IN_PAGE / CELLS_IN_ROW;
    }

    /**
     * @param address address
     * @return column of the address
     */
    public static int column(int address) {
        return address % CELLS_IN_ROW + 1;
    }

    /**
     * Parses the value of a cell. One or two digits are hexadecimal, as cells show them; other numbers are parsed by
     * {@link Numbers#parseInt(String)}, so {@code 65d} and {@code 0b1000001} work too. In the ASCII view, one character
     * is its code.
     *
     * @param text  text
     * @param ascii true in the ASCII view
     * @return value
     * @throws IllegalArgumentException if the text is not a value of a byte
     */
    public static byte parseValue(String text, boolean ascii) {
        if (ascii && text.length() == 1) {
            char character = text.charAt(0);
            if (character > 0xFF) {
                throw new IllegalArgumentException("Character " + character + " does not fit in a byte");
            }
            return (byte) character;
        }
        String trimmed = text.trim();
        if (!ascii && HEX_DIGITS.matcher(trimmed).matches()) {
            return (byte) Integer.parseInt(trimmed, 16);
        }
        int value;
        try {
            value = Numbers.parseInt(trimmed);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("'" + text + "' is not a number, e.g. 3E, 0x3E or 62d");
        }
        if (value < Byte.MIN_VALUE || value > 0xFF) {
            throw new IllegalArgumentException("Value " + trimmed + " does not fit in a byte (-128 - 255)");
        }
        return (byte) value;
    }

    /**
     * @return shown page
     */
    public int getPage() {
        return page;
    }

    /**
     * Shows another page.
     *
     * @param page page
     * @throws IndexOutOfBoundsException if the page does not exist
     */
    public void setPage(int page) {
        if (page < 0 || page >= getPageCount()) {
            throw new IndexOutOfBoundsException("Page " + page + " does not exist");
        }
        this.page = page;
    }

    /**
     * @return number of pages in a bank
     */
    public int getPageCount() {
        return (memory.getSize() + CELLS_IN_PAGE - 1) / CELLS_IN_PAGE;
    }

    /**
     * @return shown bank
     */
    public int getBank() {
        return bank;
    }

    /**
     * Shows another bank.
     *
     * @param bank bank
     * @throws IndexOutOfBoundsException if the bank does not exist
     */
    public void setBank(int bank) {
        if (bank < 0 || bank >= memory.getBanksCount()) {
            throw new IndexOutOfBoundsException("Bank " + bank + " does not exist");
        }
        this.bank = bank;
    }

    /**
     * @return true if cells show characters
     */
    public boolean isAscii() {
        return ascii;
    }

    /**
     * Shows characters, or hexadecimal values.
     *
     * @param ascii true for characters
     */
    public void setAscii(boolean ascii) {
        this.ascii = ascii;
    }

    /**
     * Highlights found cells.
     *
     * @param address first cell
     * @param length  number of cells; 0 removes the highlight
     */
    public void setFound(int address, int length) {
        this.found = (length <= 0) ? -1 : ((long) address << 32) | length;
    }

    /**
     * Reads a cell of the shown bank.
     *
     * @param address address
     * @return value
     */
    public byte getValue(int address) {
        return memory.peekBank(bank, address);
    }

    /**
     * @param address address
     * @return true if the memory has the address
     */
    public boolean hasCell(int address) {
        return address < memory.getSize();
    }

    /**
     * @param address address
     * @return names of the labels of the address, separated by commas; empty if it has none
     */
    public String getLabels(int address) {
        return find(address, Annotations.Kind.LABEL).map(Annotation::getText).distinct().collect(Collectors.joining(", "));
    }

    @Override
    public int getRowCount() {
        return ROWS_IN_PAGE;
    }

    @Override
    public int getColumnCount() {
        return CELLS_IN_ROW + 1;
    }

    @Override
    public String getColumnName(int column) {
        return (column == COLUMN_ADDRESS) ? "" : Numbers.formatHexDigits(column - 1, 8);
    }

    @Override
    public int getColumnLength(int column) {
        return (column == COLUMN_ADDRESS) ? getText(0, column).length() : 2;
    }

    @Override
    public String getText(int row, int column) {
        if (column == COLUMN_ADDRESS) {
            int address = address(row, 1);
            return hasCell(address) ? Numbers.formatHexDigits(address, memory.getAddressBits()) : "";
        }
        int address = address(row, column);
        if (!hasCell(address)) {
            return "";
        }
        byte value = getValue(address);
        return ascii ? Numbers.formatChar(value) : Numbers.formatHexDigits(value, 8);
    }

    @Override
    public Set<Style> getStyle(int row, int column) {
        int address = address(row, column);
        if (column == COLUMN_ADDRESS || !hasCell(address)) {
            return CELL_STYLE;
        }
        long found = this.found;
        if (found >= 0 && address >= (found >>> 32) && address < (found >>> 32) + (int) found) {
            return FOUND_STYLE;
        }
        if (isCurrentInstruction(address)) {
            return INSTRUCTION_STYLE;
        }
        if (hasLabel(address)) {
            return LABEL_STYLE;
        }
        if (memory.isReadOnly(address)) {
            return ROM_STYLE;
        }
        return isBanked(address) ? BANKED_STYLE : CELL_STYLE;
    }

    @Override
    public List<Integer> getMarks(int row, int column) {
        int address = address(row, column);
        if (column == COLUMN_ADDRESS || !hasCell(address)) {
            return List.of();
        }
        List<Integer> colors = new ArrayList<>();
        find(address, Annotations.Kind.COMMENT).forEach(comment -> annotations.getColor(comment).ifPresent(colors::add));
        return colors;
    }

    @Override
    public String getTooltip(int row, int column) {
        int address = address(row, column);
        if (column == COLUMN_ADDRESS || !hasCell(address)) {
            return "";
        }
        List<String> lines = new ArrayList<>();
        if (isCurrentInstruction(address)) {
            lines.add("Current instruction");
        }
        String labels = getLabels(address);
        if (!labels.isEmpty()) {
            lines.add("Label: " + labels);
        }
        find(address, Annotations.Kind.COMMENT)
                .map(comment -> LINE_BREAK.matcher(comment.getText().trim()).replaceAll(" "))
                .filter(text -> !text.isEmpty())
                .distinct()
                .forEach(text -> lines.add("Annotation: " + text));
        if (memory.isReadOnly(address)) {
            lines.add("Read-only memory");
        }
        if (isBanked(address)) {
            lines.add("Banked memory");
        }
        return String.join("\n", lines);
    }

    @Override
    public boolean isEditable(int row, int column) {
        int address = address(row, column);
        return column != COLUMN_ADDRESS && hasCell(address) && !memory.isReadOnly(address);
    }

    @Override
    public void setText(int row, int column, String text) {
        if (!isEditable(row, column)) {
            throw new IllegalArgumentException("The cell is read-only");
        }
        memory.writeBank(bank, address(row, column), parseValue(text, ascii));
    }

    private boolean isBanked(int address) {
        return address < memory.getCommonBoundary();
    }

    // The CPU and annotations know only addresses of the selected bank
    private boolean isMapped(int address) {
        return !isBanked(address) || bank == memory.getSelectedBank();
    }

    private boolean isCurrentInstruction(int address) {
        return cpu.isPresent() && cpu.get().getInstructionLocation() == address && isMapped(address);
    }

    private boolean hasLabel(int address) {
        return has(address, Annotations.Kind.LABEL);
    }

    private boolean has(int address, Annotations.Kind kind) {
        return isMapped(address) && annotations.contains(address, kind);
    }

    private Stream<Annotation> find(int address, Annotations.Kind kind) {
        if (!has(address, kind)) {
            return Stream.empty();
        }
        return annotations.get(address).stream().filter(annotation -> annotation.getKind() == kind);
    }
}
