/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
