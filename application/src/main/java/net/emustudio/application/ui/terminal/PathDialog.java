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
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.gui2.ActionListBox;
import com.googlecode.lanterna.gui2.Borders;
import com.googlecode.lanterna.gui2.Button;
import com.googlecode.lanterna.gui2.GridLayout;
import com.googlecode.lanterna.gui2.Label;
import com.googlecode.lanterna.gui2.Panel;
import com.googlecode.lanterna.gui2.WindowBasedTextGUI;
import com.googlecode.lanterna.gui2.dialogs.DialogWindow;
import net.emustudio.emulib.io.FileType;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Chooses a file or a directory. The path can be typed, and Enter accepts it; a typed directory is opened when
 * choosing a file. The list below shows the directory, with only files of the given types.
 */
final class PathDialog extends DialogWindow {
    private final List<FileType> types;
    private final boolean directories;
    private final Label location = new Label("");
    private final ActionListBox entries;
    private final Field field;
    private Path directory;
    private Path result;

    /**
     * @param title       title
     * @param action      label of the button which accepts the path
     * @param start       directory to show first; null for the working directory
     * @param types       types of files to show; empty for all
     * @param directories true to choose a directory instead of a file
     * @param size        size of the list
     */
    PathDialog(String title, String action, Path start, List<FileType> types, boolean directories, TerminalSize size) {
        super(title);
        this.types = List.copyOf(types);
        this.directories = directories;
        this.field = new Field(size.getColumns());
        this.entries = new ActionListBox(size);
        field.onEnter(this::accept);

        Panel buttons = new Panel(new GridLayout(2).setHorizontalSpacing(1));
        buttons.addComponent(new Button(action, this::accept));
        buttons.addComponent(new Button("Cancel", this::close));

        Panel content = new Panel(new GridLayout(1));
        if (!types.isEmpty()) {
            content.addComponent(new Label(types.stream().map(PathDialog::describe).collect(Collectors.joining(", "))));
        }
        content.addComponent(field, GridLayout.createHorizontallyFilledLayoutData(1));
        content.addComponent(location, GridLayout.createHorizontallyFilledLayoutData(1));
        content.addComponent(entries.withBorder(Borders.singleLine()), GridLayout.createHorizontallyFilledLayoutData(1));
        content.addComponent(buttons, GridLayout.createLayoutData(
                GridLayout.Alignment.END, GridLayout.Alignment.CENTER, false, false
        ));
        setComponent(content);
        setCloseWindowWithEscape(true);

        Path first = (start == null) ? Path.of("") : start;
        open(Files.isDirectory(first) ? first : Path.of(""));
        setFocusedInteractable(field);
    }

    @Override
    public Path showDialog(WindowBasedTextGUI textGUI) {
        result = null;
        super.showDialog(textGUI);
        return result;
    }

    private void accept() {
        String text = field.getText().trim();
        if (text.isEmpty()) {
            return;
        }
        Path path = resolve(text);
        if (!directories && Files.isDirectory(path)) {
            open(path);
            return;
        }
        result = path;
        close();
    }

    private Path resolve(String text) {
        if (text.equals("~") || text.startsWith("~/") || text.startsWith("~" + File.separator)) {
            text = System.getProperty("user.home") + text.substring(1);
        }
        return directory.resolve(text).normalize();
    }

    private void open(Path newDirectory) {
        directory = newDirectory.toAbsolutePath().normalize();
        location.setText(directory.toString());
        String text = directories ? directory.toString() : withSeparator(directory);
        field.setText(text);
        field.setCaretPosition(text.length());

        entries.clearItems();
        Path parent = directory.getParent();
        if (parent != null) {
            entries.addItem("../", () -> open(parent));
        }
        List<Path> children = new ArrayList<>();
        try (Stream<Path> list = Files.list(directory)) {
            list.filter(path -> !path.getFileName().toString().startsWith("."))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase()))
                    .forEach(children::add);
        } catch (IOException | RuntimeException e) {
            entries.addItem("(cannot read the directory)", () -> {
            });
        }
        for (Path child : children) {
            if (Files.isDirectory(child)) {
                entries.addItem(child.getFileName() + "/", () -> open(child));
            }
        }
        if (!directories) {
            for (Path child : children) {
                if (Files.isRegularFile(child) && (types.isEmpty() || types.stream().anyMatch(t -> t.matches(child)))) {
                    entries.addItem(child.getFileName().toString(), () -> {
                        result = child;
                        close();
                    });
                }
            }
        }
    }

    private static String withSeparator(Path directory) {
        String text = directory.toString();
        return text.endsWith(File.separator) ? text : text + File.separator;
    }

    private static String describe(FileType type) {
        return type.getDescription() + " (" + type.getExtensions().stream()
                .map(extension -> "*." + extension)
                .collect(Collectors.joining(", ")) + ")";
    }
}
