/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.recording;

import net.jcip.annotations.Immutable;

/**
 * Page in the form which is kept in memory and in files.
 */
@Immutable
final class EncodedPage {
    private final long firstIndex;
    private final int count;
    private final byte[] data;

    EncodedPage(long firstIndex, int count, byte[] data) {
        this.firstIndex = firstIndex;
        this.count = count;
        this.data = data;
    }

    long getFirstIndex() {
        return firstIndex;
    }

    long getEndIndex() {
        return firstIndex + count;
    }

    int getCount() {
        return count;
    }

    /**
     * @return the data; callers must not change them
     */
    byte[] getData() {
        return data;
    }
}
