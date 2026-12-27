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

import net.jcip.annotations.NotThreadSafe;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

@NotThreadSafe
final class MemoryPageStore implements PageStore {
    private final List<EncodedPage> pages = new ArrayList<>();

    @Override
    public int size() {
        return pages.size();
    }

    @Override
    public long getFirstIndex(int page) {
        return pages.get(page).getFirstIndex();
    }

    @Override
    public int getCount(int page) {
        return pages.get(page).getCount();
    }

    @Override
    public EncodedPage read(int page) {
        return pages.get(page);
    }

    @Override
    public void append(EncodedPage page) {
        pages.add(page);
    }

    @Override
    public void removeFirst() {
        pages.remove(0);
    }

    @Override
    public CompletableFuture<Void> finish() {
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public void close() {
        pages.clear();
    }
}
