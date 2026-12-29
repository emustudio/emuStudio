/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.gui;

import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;

/**
 * Explains errors to the user. Messages of some file errors are only the path of the file.
 */
final class ErrorText {

    private ErrorText() {
    }

    static String of(Exception e) {
        if (e instanceof FileAlreadyExistsException) {
            return "the file already exists";
        } else if (e instanceof AccessDeniedException) {
            return "access to " + ((AccessDeniedException) e).getFile() + " is denied";
        } else if (e instanceof NoSuchFileException) {
            return ((NoSuchFileException) e).getFile() + " does not exist";
        } else if (e instanceof FileSystemException && ((FileSystemException) e).getReason() != null) {
            return ((FileSystemException) e).getReason();
        }
        return (e.getMessage() == null) ? e.toString() : e.getMessage();
    }
}
