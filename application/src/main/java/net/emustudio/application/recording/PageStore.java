/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
     * @throws IOException if the page cannot be kept; the store does not have it then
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
