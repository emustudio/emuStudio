/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88tap.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Media controls and absolute I/O ports of the Altair paper tape device.
 */
public interface PaperTapeContext extends DeviceContext<Integer, Integer> {
    @Override
    default Class<Integer> getReadType() {
        return Integer.class;
    }

    @Override
    default Class<Integer> getWriteType() {
        return Integer.class;
    }

    void attachReader(Path path) throws IOException;

    void detachReader();

    void rewindReader();

    void attachPunch(Path path) throws IOException;

    void detachPunch();

    Optional<Path> getReaderPath();

    Optional<Path> getPunchPath();

    int getReaderPosition();

    int getReaderLength();
}
