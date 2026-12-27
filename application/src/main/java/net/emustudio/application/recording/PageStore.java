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

import java.io.IOException;
import java.util.concurrent.CompletableFuture;

/**
 * Sealed pages of a recording, in order. Pages follow each other without gaps.
 * <p>
 * The recording calls all methods while it holds its lock.
 */
interface PageStore {

    int size();

    long getFirstIndex(int page);

    int getCount(int page);

    EncodedPage read(int page) throws IOException;

    /**
     * Adds a page. It can wait, for example if the disk is slow.
     *
     * @param page page which follows the last page
     * @throws IOException if the page cannot be kept
     */
    void append(EncodedPage page) throws IOException;

    /**
     * Forgets the first page.
     */
    void removeFirst();

    /**
     * No pages will be added.
     *
     * @return future which ends when all pages are kept
     */
    CompletableFuture<Void> finish();

    /**
     * Releases resources. Pages cannot be read then.
     */
    void close();
}
