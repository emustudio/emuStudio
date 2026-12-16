/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;

import java.awt.*;
import java.io.File;
import java.nio.file.Path;
import java.util.Optional;

public interface Editor {
    int MIN_FONT_ZOOM = 30;
    int MAX_FONT_ZOOM = 350;

    void newFile();

    boolean openFile();

    boolean openFile(Path fileName);

    boolean saveFile();

    boolean saveFileAs();

    boolean isDirty();


    String getSelectedText();


    Component getView();

    void grabFocus();

    float getFontSize();

    void setFontSize(float size);

    /**
     * Called when the active editor's font size changes, including tab switches.
     */
    void addFontSizeChangeListener(Runnable listener);

    /**
     * Set caret position.
     *
     * @param position position in the source code
     */
    void setPosition(SourceCodePosition position);


    Optional<File> getCurrentFile();
}
