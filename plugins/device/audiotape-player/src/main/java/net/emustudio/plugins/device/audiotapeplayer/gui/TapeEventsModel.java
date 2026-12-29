/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.audiotapeplayer.gui;

import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.device.audiotapeplayer.TapeEvent;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Table with the content of the tape.
 */
@ThreadSafe
class TapeEventsModel implements TableModel {
    private static final List<Column> COLUMNS = List.of(
            Column.of("T-state").length(11).numeric(), Column.of("Length").length(8).numeric(),
            Column.of("Event").length(14), Column.of("Details")
    );

    private volatile List<TapeEvent> events = List.of();
    private volatile int currentEvent = -1;

    void setEvents(List<TapeEvent> events) {
        this.events = events;
    }

    List<TapeEvent> getEvents() {
        return events;
    }

    void setCurrentEvent(int currentEvent) {
        this.currentEvent = currentEvent;
    }

    @Override
    public int getRowCount() {
        return events.size();
    }

    @Override
    public List<Column> getColumns() {
        return COLUMNS;
    }

    @Override
    public Cell getCell(int row, int column) {
        List<TapeEvent> current = events;
        Cell cell = Cell.of((row < current.size()) ? getText(current.get(row), column) : "");
        return (row == currentEvent) ? cell.style(Style.HIGHLIGHT) : cell;
    }

    private static String getText(TapeEvent event, int column) {
        switch (column) {
            case 0:
                return String.valueOf(event.tstate);
            case 1:
                return (event.length == 0) ? "" : String.valueOf(event.length);
            case 2:
                return event.type;
            default:
                return event.details;
        }
    }

    /**
     * Saves the table as text with columns separated by tabulators.
     *
     * @param file file
     * @throws IOException if the file cannot be written
     */
    void save(Path file) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add(COLUMNS.stream().map(Column::getName).collect(Collectors.joining("\t")));
        for (TapeEvent event : events) {
            List<String> texts = new ArrayList<>();
            for (int column = 0; column < COLUMNS.size(); column++) {
                texts.add(getText(event, column).replaceAll("[\t\r\n]", " "));
            }
            lines.add(String.join("\t", texts));
        }
        Files.write(file, lines);
    }
}
