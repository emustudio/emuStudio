/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import org.fife.rsta.ui.search.SearchListener;

import java.awt.*;
import java.io.File;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;

public interface Editor extends SearchListener {

    void newFile();

    boolean openFile();

    boolean openFile(Path fileName);

    boolean saveFile();

    boolean saveFileAs();

    boolean isDirty();


    Optional<Boolean> findNext();

    Optional<Boolean> findPrevious();

    void clearMarkedOccurences();


    Component getView();

    void grabFocus();

    /**
     * Set caret position. A line or column past the end moves the caret to the end.
     *
     * @param line   line, from 1 (if -1 does nothing)
     * @param column column, from 0, in Unicode code points (if -1 only sets the line)
     */
    void setPosition(int line, int column);

    /**
     * Sets what opens an included file when the user clicks its path with Ctrl.
     *
     * @param opener receives the included file, resolved against the directory of the edited file
     */
    void setIncludeOpener(Consumer<Path> opener);


    Optional<File> getCurrentFile();
}
