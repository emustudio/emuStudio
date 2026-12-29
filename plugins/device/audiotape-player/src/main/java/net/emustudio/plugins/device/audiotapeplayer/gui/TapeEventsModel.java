/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.audiotapeplayer.gui;

import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.plugins.device.audiotapeplayer.TapeEvent;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Table with the content of the tape.
 */
@ThreadSafe
class TapeEventsModel implements TableModel {
    private static final List<String> COLUMN_NAMES = List.of("T-state", "Length", "Event", "Details");
    private static final int[] COLUMN_LENGTHS = {11, 8, 14, 0};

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
    public int getColumnCount() {
        return COLUMN_NAMES.size();
    }

    @Override
    public String getColumnName(int column) {
        return COLUMN_NAMES.get(column);
    }

    @Override
    public int getColumnLength(int column) {
        return COLUMN_LENGTHS[column];
    }

    @Override
    public boolean isNumeric(int column) {
        return column < 2;
    }

    @Override
    public String getText(int row, int column) {
        List<TapeEvent> current = events;
        return (row < current.size()) ? getText(current.get(row), column) : "";
    }

    @Override
    public Set<Style> getStyle(int row, int column) {
        return (row == currentEvent) ? Set.of(Style.HIGHLIGHT) : Set.of();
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
        lines.add(String.join("\t", COLUMN_NAMES));
        for (TapeEvent event : events) {
            List<String> texts = new ArrayList<>();
            for (int column = 0; column < COLUMN_NAMES.size(); column++) {
                texts.add(getText(event, column).replaceAll("[\t\r\n]", " "));
            }
            lines.add(String.join("\t", texts));
        }
        Files.write(file, lines);
    }
}
