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
