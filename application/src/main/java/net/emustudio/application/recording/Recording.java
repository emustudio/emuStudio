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

import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

/**
 * Recorded instructions, kept in pages of {@value #PAGE_SIZE} instructions. Every page can be read on its own.
 * <p>
 * While the recording is live, the emulation thread adds steps. Reading does not change the machine.
 */
@ThreadSafe
public final class Recording {
    public static final int PAGE_SIZE = 250;
    private static final Logger LOGGER = LoggerFactory.getLogger(Recording.class);

    private final RecordingHeader header;
    private final PageStore store;
    private final String description;
    private final long keepFirst;
    private final long keepLast;
    private final String warning;
    private final CompletableFuture<Void> stopped = new CompletableFuture<>();
    private volatile boolean paused;

    private volatile String name;
    @GuardedBy("this")
    private PageCodec.Writer current;
    @GuardedBy("this")
    private long endIndex;
    // Written while locked; read without the lock, so that the UI does not wait for a slow disk
    private volatile boolean live;
    private volatile String failure;
    private volatile long stepCount;

    private Recording(String name, RecordingHeader header, PageStore store, String description, long keepFirst,
                      long keepLast, String warning, boolean live) {
        this.name = Objects.requireNonNull(name);
        this.header = Objects.requireNonNull(header);
        this.store = Objects.requireNonNull(store);
        this.description = Objects.requireNonNull(description);
        this.keepFirst = keepFirst;
        this.keepLast = keepLast;
        this.warning = warning;
        this.live = live;
        int pages = store.size();
        this.endIndex = pages == 0 ? 0 : store.getFirstIndex(pages - 1) + store.getCount(pages - 1);
        this.stepCount = endIndex - getFirstIndex();
        if (!live) {
            stopped.complete(null);
        }
    }

    /**
     * @param keepFirst the recording stops after this number of steps
     * @param keepLast  only this number of the latest steps is visible
     * @return recording to which steps are added
     */
    static Recording live(String name, RecordingHeader header, PageStore store, String description, long keepFirst,
                          long keepLast) {
        return new Recording(name, header, store, description, keepFirst, keepLast, null, true);
    }

    static Recording finished(String name, RecordingHeader header, PageStore store, String description, String warning) {
        return new Recording(name, header, store, description, Long.MAX_VALUE, Long.MAX_VALUE, warning, false);
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = Objects.requireNonNull(name);
    }

    public RecordingHeader getHeader() {
        return header;
    }

    /**
     * @return what is recorded, for example "last 1,000 instructions"
     */
    public String getDescription() {
        return description;
    }

    /**
     * @return warning for the user, for example that the file is cut off
     */
    public Optional<String> getWarning() {
        return Optional.ofNullable(warning);
    }

    /**
     * @return why the recording stopped before it was asked to
     */
    public Optional<String> getFailure() {
        return Optional.ofNullable(failure);
    }

    public boolean isLive() {
        return live;
    }

    public boolean isPaused() {
        return paused;
    }

    void setPaused(boolean paused) {
        this.paused = paused;
    }

    /**
     * @return future which ends when the recording is stopped and all its pages are kept
     */
    public CompletableFuture<Void> whenStopped() {
        return stopped;
    }

    /**
     * @return index of the first visible step
     */
    public synchronized long getFirstIndex() {
        long first;
        if (store.size() > 0) {
            first = store.getFirstIndex(0);
        } else {
            first = current != null ? current.getFirstIndex() : endIndex;
        }
        return Math.max(first, endIndex - keepLast);
    }

    /**
     * @return index after the last step
     */
    public synchronized long getEndIndex() {
        return endIndex;
    }

    /**
     * @return number of visible steps; it does not wait while the last page is kept
     */
    public long getStepCount() {
        return stepCount;
    }

    public synchronized int getPageCount() {
        return store.size() + (current != null ? 1 : 0);
    }

    /**
     * @param page number of a page, from 0
     * @return visible steps of the page
     * @throws IOException if the page cannot be read
     */
    public synchronized Page getPage(int page) throws IOException {
        Page decoded;
        if (page < store.size()) {
            decoded = PageCodec.decode(store.read(page), header.getRegisters().size());
        } else if (page == store.size() && current != null) {
            decoded = PageCodec.decode(current.toPage(), header.getRegisters().size());
        } else {
            throw new IndexOutOfBoundsException("There is no page " + page);
        }
        long first = getFirstIndex();
        return decoded.getFirstIndex() < first ? decoded.from((int) (first - decoded.getFirstIndex())) : decoded;
    }

    /**
     * @param index index of a visible step
     * @return number of the page with the step
     */
    public synchronized int getPageOf(long index) {
        if (index < getFirstIndex() || index >= endIndex) {
            throw new IndexOutOfBoundsException("Step " + index + " is not in the recording");
        }
        if (current != null && index >= current.getFirstIndex()) {
            return store.size();
        }
        int low = 0;
        int high = store.size() - 1;
        while (low < high) {
            int middle = (low + high + 1) >>> 1;
            if (store.getFirstIndex(middle) <= index) {
                low = middle;
            } else {
                high = middle - 1;
            }
        }
        return low;
    }

    /**
     * Finds the latest step before the given one which wrote to the memory at the address.
     *
     * @param address address of a memory cell
     * @param before  index of a step; the search starts just before it
     * @return index of the step which wrote to the address
     * @throws IOException if a page cannot be read
     */
    public OptionalLong findPreviousWrite(int address, long before) throws IOException {
        long index = before - 1;
        while (true) {
            Page page;
            synchronized (this) {
                if (index < getFirstIndex()) {
                    return OptionalLong.empty();
                }
                page = getPage(getPageOf(Math.min(index, endIndex - 1)));
            }
            List<Step> steps = page.getSteps();
            for (int i = (int) Math.min(steps.size() - 1, index - page.getFirstIndex()); i >= 0; i--) {
                for (Step.Write write : steps.get(i).getWrites()) {
                    if (write.contains(address)) {
                        return OptionalLong.of(steps.get(i).getIndex());
                    }
                }
            }
            index = page.getFirstIndex() - 1;
        }
    }

    /**
     * Saves visible steps to a file.
     *
     * @param path the file
     * @throws IOException           if the file cannot be written
     * @throws IllegalStateException if the recording is live
     */
    public void save(Path path) throws IOException {
        int pages;
        long first;
        synchronized (this) {
            if (live) {
                throw new IllegalStateException("Stop the recording first");
            }
            pages = getPageCount();
            first = getFirstIndex();
        }
        FilePageStore.write(path, header, page -> encodedVisible(page, first), pages);
    }

    private synchronized EncodedPage encodedVisible(int page, long first) throws IOException {
        EncodedPage encoded = page < store.size() ? store.read(page) : current.toPage();
        if (encoded.getFirstIndex() >= first) {
            return encoded;
        }
        Page visible = getPage(page);
        PageCodec.Writer writer = new PageCodec.Writer(visible.getFirstIndex(), visible.getStart());
        visible.getSteps().forEach(writer::add);
        return writer.toPage();
    }

    /**
     * Adds a step. Only the emulation thread calls it.
     *
     * @param step  the step; its index must be {@link #getEndIndex()}
     * @param start values of registers before the step and before its gap
     * @return false if the recording does not take more steps
     */
    synchronized boolean add(Step step, long[] start) {
        if (!live) {
            return false;
        }
        if (step.getIndex() != endIndex) {
            throw new IllegalArgumentException("Step " + step.getIndex() + " does not follow step " + (endIndex - 1));
        }
        if (current == null) {
            current = new PageCodec.Writer(endIndex, start);
        }
        current.add(step);
        endIndex++;
        try {
            if (current.getCount() == PAGE_SIZE) {
                EncodedPage page = current.toPage();
                current = null;
                store.append(page);
            }
        } catch (IOException e) {
            fail(e.getMessage());
            return false;
        }
        // Every kept page has a visible step
        while (store.size() > 0 && store.getFirstIndex(0) + store.getCount(0) <= endIndex - keepLast) {
            store.removeFirst();
        }
        stepCount = endIndex - getFirstIndex();
        if (endIndex >= keepFirst) {
            stop();
            return false;
        }
        return true;
    }

    /**
     * The recording stops because of an error.
     *
     * @param message message for the user
     */
    synchronized void fail(String message) {
        if (live) {
            failure = message;
            stop();
        }
    }

    /**
     * Stops the recording. No steps are added then.
     *
     * @return future which ends when all pages are kept
     */
    synchronized CompletableFuture<Void> stop() {
        if (!live) {
            return stopped;
        }
        live = false;
        paused = false;
        EncodedPage last = current != null ? current.toPage() : null;
        // A file is written by another thread; the partial page stays readable until it is there
        CompletableFuture.runAsync(() -> {
            try {
                if (last != null) {
                    synchronized (this) {
                        current = null;
                        store.append(last);
                    }
                }
                store.finish().join();
                stopped.complete(null);
            } catch (Exception e) {
                Throwable cause = e instanceof CompletionException && e.getCause() != null ? e.getCause() : e;
                synchronized (this) {
                    if (failure == null) {
                        failure = cause.getMessage();
                    }
                }
                stopped.completeExceptionally(cause);
            }
        });
        return stopped;
    }

    /**
     * Releases resources. The recording cannot be read then.
     */
    void close() {
        try {
            stop().get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            LOGGER.warn("Recording {} did not stop properly", getName(), e);
        }
        store.close();
    }

    @Override
    public String toString() {
        return getName();
    }
}
