/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import java.awt.*;
import java.io.File;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;

public interface Editor {
    int MIN_ZOOM = 30;
    int MAX_ZOOM = 350;

    void newFile();

    boolean openFile();

    boolean openFile(Path fileName);

    boolean saveFile();

    boolean saveFileAs();

    boolean isDirty();


    String getSelectedText();


    Component getView();

    void grabFocus();

    /**
     * @return size of the text in percents of the default size
     */
    int getZoom();

    /**
     * @param percents size of the text in percents of the default size; it is limited to {@link #MIN_ZOOM} and
     *                 {@link #MAX_ZOOM}
     */
    void setZoom(int percents);

    /**
     * @param listener called when {@link #getZoom()} changes, also because another file is edited
     */
    void addZoomListener(Runnable listener);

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
