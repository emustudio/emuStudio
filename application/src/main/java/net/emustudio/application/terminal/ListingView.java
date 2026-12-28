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
package net.emustudio.application.terminal;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.debugging.Evaluation;
import net.emustudio.application.ui.ExtendedDialogs;
import net.emustudio.application.debugging.listing.DebugListing;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TableModel;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.Immutable;
import net.jcip.annotations.ThreadSafe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * Debugger listing: instructions around the current one, with breakpoints and the columns of the debugger.
 * <p>
 * The listing is read and paged only in the worker thread of the screen. The table shows a snapshot of the page, so
 * the UI thread never evaluates anything. While the CPU runs, the table is empty.
 */
@ThreadSafe
final class ListingView {
    private static final int MAX_COLUMN_LENGTH = 24;
    private static final String BREAKPOINT = "*";

    private final DebugListing listing;
    private final AnnotationStore annotations;
    private final ExtendedDialogs dialogs;
    private final Executor worker;
    private final List<String> names = new ArrayList<>();
    private final int breakpointColumns;
    private final int commentColumn;
    private final int[] widest;
    private final List<Button> pageButtons = new ArrayList<>();
    private final Object dirtyLock = new Object();
    @GuardedBy("dirtyLock")
    private int dirtyFrom = Integer.MAX_VALUE;
    @GuardedBy("dirtyLock")
    private int dirtyTo = -1;

    private volatile Page page;
    private boolean running; // only in the worker
    private Table table;

    ListingView(DebugListing listing, AnnotationStore annotations, ExtendedDialogs dialogs, Executor worker) {
        this.listing = Objects.requireNonNull(listing);
        this.annotations = Objects.requireNonNull(annotations);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.worker = Objects.requireNonNull(worker);
        for (int column = 0; column < listing.getColumnCount(); column++) {
            names.add(listing.getColumnName(column));
        }
        this.breakpointColumns = listing.isBreakpointSupported() ? 1 : 0;
        this.commentColumn = listing.getCommentColumn();
        this.widest = new int[names.size()];
        for (int column = 0; column < widest.length; column++) {
            widest[column] = names.get(column).length();
        }
        this.page = Page.empty(widest);
    }

    void build(Container<?> container) {
        table = container.table(new Model()).grow().onOpen(this::opened);
        String hint = (breakpointColumns > 0) ? "Enter toggles a breakpoint" : "";
        if (commentColumn >= 0) {
            hint += (hint.isEmpty() ? "Enter" : ", or") + " edits a comment in its column";
        }
        if (!hint.isEmpty()) {
            table.tooltip(hint);
        }

        Panel pages = container.row();
        pageButtons.add(pages.button("First", () -> page(listing::firstPage, false)).tooltip("First page"));
        pageButtons.add(pages.button("Prev", () -> page(listing::previousPage, false)).tooltip("Previous page"));
        pageButtons.add(pages.button("Current", () -> page(listing::currentPage, true))
                .tooltip("Page with the current instruction"));
        pageButtons.add(pages.button("Next", () -> page(listing::nextPage, false)).tooltip("Next page"));
        pageButtons.add(pages.button("Last", () -> page(listing::lastPage, false)).tooltip("Last page"));
        if (!listing.hasCpu()) {
            pageButtons.forEach(button -> button.enabled(false));
        }
    }

    /**
     * Remembers that the memory changed; the next {@link #refresh(boolean)} decodes the instructions there again. Any
     * thread can call it.
     */
    void memoryChanged(int from, int to) {
        synchronized (dirtyLock) {
            dirtyFrom = Math.min(dirtyFrom, from);
            dirtyTo = Math.max(dirtyTo, to);
        }
    }

    /**
     * Worker thread only.
     */
    void setRunning(boolean running) {
        this.running = running;
        pageButtons.forEach(button -> button.enabled(!running && listing.hasCpu()));
        if (running) {
            page = Page.empty(page.lengths);
            table.update();
        }
    }

    /**
     * Worker thread only.
     */
    void currentPage() {
        listing.currentPage();
    }

    /**
     * Worker thread only.
     */
    int guessPreviousInstructionLocation() {
        return listing.guessPreviousInstructionLocation();
    }

    /**
     * Reads the page again. Worker thread only.
     *
     * @param followCurrent selects the current instruction, so the view scrolls to it
     */
    void refresh(boolean followCurrent) {
        if (running) {
            return;
        }
        int from;
        int to;
        synchronized (dirtyLock) {
            from = dirtyFrom;
            to = dirtyTo;
            dirtyFrom = Integer.MAX_VALUE;
            dirtyTo = -1;
        }
        if (from <= to) {
            listing.memoryChanged(from, to);
        }
        Page newPage = read();
        page = newPage;
        table.update();
        if (followCurrent && newPage.currentRow >= 0) {
            int column = Math.max(0, Math.min(table.getSelectedColumn(), names.size() - 1));
            table.select(newPage.currentRow, column);
        }
    }

    private Page read() {
        int rows = listing.getRowCount();
        int columns = names.size();
        int[] locations = new int[rows];
        String[] addresses = new String[rows];
        String[][] texts = new String[rows][columns];
        boolean[][] errors = new boolean[rows][columns];
        for (int row = 0; row < rows; row++) {
            locations[row] = listing.getLocationAt(row);
            addresses[row] = (locations[row] < 0) ? "" : listing.formatAddress(locations[row]);
            for (int column = 0; column < columns; column++) {
                Object value = (locations[row] < 0) ? null : listing.getValueAt(row, column);
                if (value instanceof Boolean) {
                    texts[row][column] = ((Boolean) value) ? BREAKPOINT : "";
                } else if (value instanceof Evaluation) {
                    texts[row][column] = ((Evaluation) value).getText();
                    errors[row][column] = ((Evaluation) value).isError();
                } else {
                    texts[row][column] = "";
                }
                widest[column] = Math.max(widest[column], Math.min(MAX_COLUMN_LENGTH, texts[row][column].length()));
            }
        }
        int currentRow = -1;
        for (int row = 0; row < rows && currentRow < 0; row++) {
            if (listing.isRowAtCurrentInstruction(row)) {
                currentRow = row;
            }
        }
        int[] lengths = widest.clone();
        for (int column = 0; column < columns; column++) {
            if (column < breakpointColumns) {
                lengths[column] = BREAKPOINT.length();
            } else if (column == commentColumn) {
                lengths[column] = 0;
            }
        }
        return new Page(locations, addresses, texts, errors, currentRow, lengths);
    }

    private void page(Runnable move, boolean followCurrent) {
        worker.execute(() -> {
            if (!running) {
                move.run();
                refresh(followCurrent);
            }
        });
    }

    private void opened(int row, int column) {
        Page shown = page;
        if (row < 0 || row >= shown.locations.length || shown.locations[row] < 0) {
            return;
        }
        int location = shown.locations[row];
        if (column == commentColumn) {
            String initial = annotations.getUserComment(location).orElse("");
            dialogs.readString("Your comment at " + shown.addresses[row] + ":", "Comment", initial)
                    .ifPresent(text -> annotations.setUserComment(location, text));
        } else if (breakpointColumns > 0) {
            annotations.setUserBreakpoint(location, !annotations.contains(location, Annotations.Kind.BREAKPOINT));
        }
    }

    @Immutable
    private static final class Page {
        final int[] locations;
        final String[] addresses;
        final String[][] texts;
        final boolean[][] errors;
        final int currentRow;
        final int[] lengths;

        Page(int[] locations, String[] addresses, String[][] texts, boolean[][] errors, int currentRow,
             int[] lengths) {
            this.locations = locations;
            this.addresses = addresses;
            this.texts = texts;
            this.errors = errors;
            this.currentRow = currentRow;
            this.lengths = lengths;
        }

        static Page empty(int[] lengths) {
            return new Page(new int[0], new String[0], new String[0][], new boolean[0][], -1,
                    Arrays.copyOf(lengths, lengths.length));
        }
    }

    private final class Model implements TableModel {

        @Override
        public int getRowCount() {
            return page.locations.length;
        }

        @Override
        public int getColumnCount() {
            return names.size();
        }

        @Override
        public String getColumnName(int column) {
            return names.get(column);
        }

        @Override
        public int getColumnLength(int column) {
            return page.lengths[column];
        }

        // The page may change after the table read the number of rows; rows which are gone are empty.
        @Override
        public String getText(int row, int column) {
            Page shown = page;
            return (row < shown.texts.length) ? shown.texts[row][column] : "";
        }

        @Override
        public Set<Style> getStyle(int row, int column) {
            Page shown = page;
            Set<Style> style = EnumSet.noneOf(Style.class);
            if (row >= shown.texts.length) {
                return style;
            }
            if (row == shown.currentRow) {
                style.add(Style.HIGHLIGHT);
            }
            if (column < breakpointColumns) {
                if (!shown.texts[row][column].isEmpty()) {
                    style.add(Style.ERROR);
                }
            } else {
                style.add(Style.MONOSPACE);
                if (shown.errors[row][column]) {
                    style.add(Style.ERROR);
                }
            }
            return style;
        }
    }
}
