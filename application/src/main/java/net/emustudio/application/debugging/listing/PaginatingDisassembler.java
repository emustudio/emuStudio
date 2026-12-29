/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging.listing;

import net.jcip.annotations.ThreadSafe;

import java.util.*;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.Supplier;

@ThreadSafe
public class PaginatingDisassembler extends Pager {
    public final static int INSTR_PER_PAGE = 2 * 10 + 1;

    private final CallFlow callFlow; // call flow won't contain all locations, it grows only if row == middle
    private final NavigableMap<Integer, Page> bytesPerPageCache = new ConcurrentSkipListMap<>();

    private volatile int pageIndex;
    private final Supplier<Integer> getMemorySize;

    private volatile Page currentPage = new Page(0, -1, -1);
    private volatile int lastKnownCurrentLocation;
    private boolean shownByLocation; // index of the page is only approximate, so its location cannot be found again

    private volatile int instructionsPerPage = INSTR_PER_PAGE;
    private volatile int currentInstrRow = instructionsPerPage / 2;
    private volatile int instrPerHalfPage = instructionsPerPage / 2;

    PaginatingDisassembler(CallFlow callFlow, Supplier<Integer> getMemorySize) {
        this.callFlow = Objects.requireNonNull(callFlow);
        this.getMemorySize = Objects.requireNonNull(getMemorySize);
        bytesPerPageCache.put(0, currentPage);
    }

    @Override
    int getInstructionsPerPage() {
        return instructionsPerPage;
    }

    @Override
    synchronized void setInstructionsPerPage(int value) {
        if (value == instructionsPerPage) {
            return;
        }
        instructionsPerPage = value;
        currentInstrRow = instructionsPerPage / 2;
        instrPerHalfPage = instructionsPerPage / 2;
        int middleLocation = currentPage.middleLocation;
        forgetLocations();
        if (shownByLocation && pageIndex != 0) {
            currentPage.setMiddleLocation(middleLocation);
        }
    }

    private void forgetLocations() {
        // delete all pages except the current one
        bytesPerPageCache.tailMap(currentPage.index, false).clear();
        bytesPerPageCache.headMap(currentPage.index, false).clear();

        currentPage.setMiddleLocation(-1);
        currentPage.setMin(-1);
        currentPage.setMax(-1);
    }

    int getCurrentInstructionRow() {
        return currentInstrRow;
    }

    private int maxBytesPerPage() {
        return instructionsPerPage * callFlow.getLongestInstructionSize();
    }

    int getPageIndex() {
        return pageIndex;
    }

    @Override
    synchronized void pagePrevious() {
        int previousPageIndex = pageIndex - 1;
        Page tmpPage = bytesPerPageCache.get(previousPageIndex);

        if (tmpPage == null) {
            tmpPage = currentPage;
            if (tmpPage.minLocation > 0) {
                tmpPage = new Page(previousPageIndex, -1, tmpPage.minLocation);
            } else {
                return;
            }
            bytesPerPageCache.put(previousPageIndex, tmpPage);
        }
        pageIndex = previousPageIndex;
        currentPage = tmpPage;
    }

    @Override
    synchronized void pageNext() {
        int nextPageIndex = pageIndex + 1;
        Page tmpPage = bytesPerPageCache.get(nextPageIndex);
        int maxMemoryIndex = getMemorySize.get() - 1;

        if (tmpPage == null) {
            tmpPage = currentPage;
            if (!tmpPage.lastPage && tmpPage.maxLocation >= 0 && tmpPage.maxLocation + 1 < maxMemoryIndex) {
                tmpPage = new Page(nextPageIndex, tmpPage.maxLocation, -1);
            } else {
                return;
            }
            bytesPerPageCache.put(nextPageIndex, tmpPage);
        }
        pageIndex = nextPageIndex;
        currentPage = tmpPage;
    }

    @Override
    synchronized void pageCurrent() {
        pageIndex = 0;
        shownByLocation = false;

        if (!bytesPerPageCache.containsKey(0)) {
            bytesPerPageCache.put(0, new Page(0, -1, -1));
        }

        currentPage = bytesPerPageCache.get(0);
    }

    /**
     * Shows an instruction in the middle row, without moving the current instruction. Other pages continue from there.
     *
     * @param currentLocation address of the current instruction
     * @param location        address of the instruction to show; nothing happens if it is not in the memory
     */
    @Override
    synchronized void pageAt(int currentLocation, int location) {
        if (location < 0 || location >= getMemorySize.get()) {
            return;
        }
        pageCurrent();
        forgetLocations();
        lastKnownCurrentLocation = currentLocation;
        if (location == currentLocation) {
            return;
        }

        int[] instructions = {0};
        callFlow.traverseUpTo(
                Math.min(currentLocation, location), Math.max(currentLocation, location), i -> instructions[0]++
        );
        int step = Math.max(1, instructionsPerPage - 1);
        int pages = Math.max(1, (instructions[0] + step - 1) / step);

        callFlow.updateCache(location);
        shownByLocation = true;
        pageIndex = location > currentLocation ? pages : -pages;
        currentPage = new Page(pageIndex, -1, -1);
        currentPage.setMiddleLocation(location);
        bytesPerPageCache.put(pageIndex, currentPage);
    }

    @Override
    synchronized void pageFirst() {
        Map.Entry<Integer, Page> firstPage = bytesPerPageCache.firstEntry();

        pageIndex = firstPage.getKey();
        currentPage = firstPage.getValue();

        int tmpPageIndex;
        do {
            tmpPageIndex = pageIndex;
            pagePrevious();
        } while (tmpPageIndex != pageIndex);
    }

    @Override
    synchronized void pageLast() {
        Map.Entry<Integer, Page> lastPage = bytesPerPageCache.lastEntry();

        pageIndex = lastPage.getKey();
        currentPage = lastPage.getValue();

        int tmpPageIndex;
        do {
            tmpPageIndex = pageIndex;
            pageNext();
            rowToLocation(lastKnownCurrentLocation, instructionsPerPage - 1);
        } while (tmpPageIndex != pageIndex);
    }

    @Override
    boolean isRowAtCurrentInstruction(int row) {
        return (pageIndex == 0) && (currentInstrRow == row);
    }

    @Override
    synchronized int rowToLocation(int currentLocation, int row) {
        int tmpLastKnownCurrentLocation = lastKnownCurrentLocation;
        Page tmpCurrentPage = currentPage;

        if (currentLocation != tmpLastKnownCurrentLocation) {
            forgetLocations();
        }

        lastKnownCurrentLocation = currentLocation;

        int newCurrentLocation = findCurrentLocationInPage(currentLocation, tmpCurrentPage);
        boolean updateCalled = false;
        if (newCurrentLocation != currentLocation || tmpCurrentPage.middleLocation == -1) {
            tmpCurrentPage.setMiddleLocation(newCurrentLocation);
            callFlow.updateCache(currentLocation);
            updateCalled = true;
        }

        if (row == currentInstrRow) {
            if (!updateCalled) {
                // update cache always on current instruction
                callFlow.updateCache(currentLocation);
            }
            if (newCurrentLocation != currentLocation) {
                callFlow.updateCache(newCurrentLocation);
            }
            return newCurrentLocation;
        }

        int half = callFlow.getLongestInstructionSize() * instrPerHalfPage;

        if (row < instrPerHalfPage) {
            return findLocationBelowHalf(newCurrentLocation, row, half, tmpCurrentPage);
        } else {
            return findLocationAboveHalf(newCurrentLocation, row, half, tmpCurrentPage);
        }
    }

    private int findCurrentLocationInPage(int currentLocation, Page tmpCurrentPage) {
        if (tmpCurrentPage.index == 0) {
            return currentLocation;
        }

        if (tmpCurrentPage.middleLocation >= 0) {
            return tmpCurrentPage.middleLocation;
        }

        int currentPageIndex = tmpCurrentPage.index;
        if (currentPageIndex > 0) {
            return findIncreasing(currentLocation, tmpCurrentPage, currentPageIndex);
        } else {
            return findDecreasing(currentLocation, tmpCurrentPage, currentPageIndex);
        }
    }

    private int findIncreasing(int currentLocation, Page tmpPage, int currentPageIndex) {
        // currentLocation is below current page. We will traverse from the last known current location
        // to the current page's one and set it to the current page.

        while (tmpPage.index > 0 && tmpPage.middleLocation < 0) {
            // find previous page from which we will traverse to the current page
            Integer prevPageIndex = bytesPerPageCache.floorKey(tmpPage.index - 1);
            if (prevPageIndex != null) {
                tmpPage = bytesPerPageCache.get(prevPageIndex);
            } else {
                break;
            }
        }
        int from = currentLocation;
        int pages = currentPageIndex;
        if (tmpPage.middleLocation >= 0) {
            from = tmpPage.middleLocation;
            pages -= tmpPage.index;
        }
        // the last instruction of a page is also the first one of the next page
        int instructionIndex = pages * (instructionsPerPage - 1);

        List<Integer> instructions = new ArrayList<>();

        int maxBytesPP = maxBytesPerPage();
        int longestInstr = callFlow.getLongestInstructionSize();
        int guessUpTo = Math.min(getMemorySize.get() - 1, currentLocation + currentPageIndex * (maxBytesPP - longestInstr));

        int result = callFlow.traverseUpTo(from, guessUpTo, instructions::add);
        if (result == guessUpTo) {
            instructions.add(guessUpTo);
        }

        int instrCount = instructions.size();
        if (instrCount <= instructionIndex) {
            // there is not enough instructions to reach currentRow. How to deal with it? Well, we can (in order):
            // 1. return the last instruction (if exists)
            // 2. If it doesn't, then return the middleLocation of tmpPage (if exists)
            // 3. If it doesn't, then return minLocation of tmpPage (if exists).
            // 4. Otherwise... return currentLocation... (what to do??)
            if (instrCount > 0) {
                return instructions.get(instrCount - 1);
            }
            if (tmpPage.middleLocation >= 0) {
                return tmpPage.middleLocation;
            }
            if (tmpPage.minLocation >= 0) {
                return tmpPage.minLocation;
            }

            return currentLocation; // if instrSize > 0, it still belongs to the "skip" group
        }

        return instructions.get(instructionIndex);
    }

    private int findDecreasing(int currentLocation, Page tmpPage, int currentPageIndex) {
        // currentLocation is above current page. So we will traverse back by maxBytesPerPage to the last known
        // location in some adjacent page (the nearer, the better).

        while (tmpPage.index < 0 && tmpPage.middleLocation < 0) {
            Integer nextPageIndex = bytesPerPageCache.ceilingKey(tmpPage.index + 1);
            if (nextPageIndex != null) {
                tmpPage = bytesPerPageCache.get(nextPageIndex);
            } else {
                break;
            }
        }
        int to = currentLocation;
        int pages = -currentPageIndex;
        if (tmpPage.middleLocation >= 0) {
            to = tmpPage.middleLocation;
            pages += tmpPage.index;
        }
        int instructionIndex = pages * (instructionsPerPage - 1);

        List<Integer> instructions = new ArrayList<>();
        int maxBytesPP = maxBytesPerPage();
        int longestInstr = callFlow.getLongestInstructionSize();
        int from = Math.max(0, currentLocation + currentPageIndex * (maxBytesPP - longestInstr));

        int result = callFlow.traverseUpTo(from, to, instructions::add);
        if (result == to) {
            instructions.add(to);
        }

        int instrCount = instructions.size();
        if (instrCount <= instructionIndex) {
            return 0;
        }
        return instructions.get(instrCount - 1 - instructionIndex);
    }


    private int findLocationAboveHalf(int currentLocation, int row, int half, Page tmpCurrentPage) {
        int lastMemoryIndex = getMemorySize.get() - 1;
        if (lastMemoryIndex < 0) {
            return -1;
        }

        int realUpTo = Math.min(lastMemoryIndex, currentLocation + half);
        if (currentLocation > realUpTo) {
            return -1;
        }

        List<Integer> halfPage = callFlow.getLocations(currentLocation, realUpTo);
        int loadedHalfSize = halfPage.size();

        if (realUpTo < lastMemoryIndex && loadedHalfSize < instrPerHalfPage) {
            // try to fill it up (the "half" was not enough)
            callFlow.traverseForInstructionCount(realUpTo, instrPerHalfPage - loadedHalfSize + 1, halfPage::add);
            loadedHalfSize = halfPage.size();
        }

        if (halfPage.isEmpty()) {
            return -1;
        }
        halfPage.remove(0); // current instruction would be twice otherwise
        loadedHalfSize--;

        int lastInstructionIndex = instrPerHalfPage + loadedHalfSize;

        tmpCurrentPage.setLastPage(lastInstructionIndex < instructionsPerPage - 1);
        if (row > lastInstructionIndex) {
            return -1;
        }

        int rowLocation = halfPage.get(row - instrPerHalfPage - 1);
        if (row == Math.min(instructionsPerPage - 1, lastInstructionIndex)) {
            tmpCurrentPage.setMax(rowLocation);
        }

        return rowLocation;
    }

    private int findLocationBelowHalf(int currentLocation, int row, int half, Page tmpCurrentPage) {
        int realFrom = Math.max(0, currentLocation - half);

        List<Integer> halfPage = callFlow.getLocations(realFrom, currentLocation);

        int loadedHalfSize = halfPage.size();
        if (realFrom > 0 && loadedHalfSize <= instrPerHalfPage) {
            // we do not have enough instructions. This might be caused by the "half" which is not big enough,
            // or by the fact that we just don't know how much instructions back is known.
            callFlow.traverseBackForInstructionCount(
                    realFrom,
                    instrPerHalfPage - loadedHalfSize + 1,
                    loc -> halfPage.add(0, loc)
            );
            loadedHalfSize = halfPage.size();
        }

        if (!halfPage.isEmpty() && halfPage.get(loadedHalfSize - 1) == currentLocation) {
            halfPage.remove(loadedHalfSize - 1);
        }

        if (halfPage.size() > instrPerHalfPage) {
            halfPage.subList(0, halfPage.size() - instrPerHalfPage).clear();
        }

        int firstInstructionIndex = instrPerHalfPage - halfPage.size();
        if (row < firstInstructionIndex) {
            return -1;
        }

        int rowLocation = halfPage.get(row - firstInstructionIndex);
        if (row == firstInstructionIndex) {
            tmpCurrentPage.setMin(rowLocation);
        }

        return rowLocation;
    }

    void flushCache(int from, int to) {
        callFlow.flushCache(from, to + 1);
    }

    /**
     * The memory could change unnoticed, so instructions must be searched again. Any thread can call it.
     */
    void refresh() {
        callFlow.forgetWaypoints();
    }

    private static final class Page {
        private final int index;
        private volatile int minLocation;
        private volatile int maxLocation;
        private volatile int middleLocation = -1;
        private volatile boolean lastPage = false;

        Page(int index, int minLocation, int maxLocation) {
            this.index = index;
            this.minLocation = minLocation;
            this.maxLocation = maxLocation;
        }

        void setMin(int location) {
            minLocation = location;
        }

        void setMax(int location) {
            maxLocation = location;
        }

        void setMiddleLocation(int middleLocation) {
            this.middleLocation = middleLocation;
        }

        void setLastPage(boolean lastPage) {
            this.lastPage = lastPage;
        }

        @Override
        public String toString() {
            return "Page{" +
                    "index=" + index +
                    ", minLocation=" + minLocation +
                    ", maxLocation=" + maxLocation +
                    ", middleLocation=" + middleLocation +
                    ", lastPage=" + lastPage +
                    '}';
        }
    }
}
