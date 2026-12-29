/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.recording;

import net.jcip.annotations.Immutable;

import java.util.List;

/**
 * Decoded page of a recording. The values of all registers at its beginning are known, so it does not need other pages.
 */
@Immutable
public final class Page {
    private final long firstIndex;
    private final long[] start;
    private final List<Step> steps;

    /**
     * @param firstIndex index of the first step
     * @param start      values of registers before the first step, before its gap
     * @param steps      steps
     */
    Page(long firstIndex, long[] start, List<Step> steps) {
        this.firstIndex = firstIndex;
        this.start = start.clone();
        this.steps = List.copyOf(steps);
    }

    public long getFirstIndex() {
        return firstIndex;
    }

    public List<Step> getSteps() {
        return steps;
    }

    /**
     * @param position position of a step in the page
     * @return values of registers just before the step
     */
    public long[] getStateBefore(int position) {
        long[] state = start.clone();
        for (int i = 0; i < position; i++) {
            steps.get(i).getGap().applyTo(state);
            steps.get(i).getChanges().applyTo(state);
        }
        steps.get(position).getGap().applyTo(state);
        return state;
    }

    /**
     * @param position position of a step in the page
     * @return values of registers just after the step
     */
    public long[] getStateAfter(int position) {
        long[] state = getStateBefore(position);
        steps.get(position).getChanges().applyTo(state);
        return state;
    }

    /**
     * @param position position of the first step to keep
     * @return page without the steps before the position
     */
    Page from(int position) {
        if (position == 0) {
            return this;
        }
        long[] state = getStateAfter(position - 1);
        return new Page(firstIndex + position, state, steps.subList(position, steps.size()));
    }

    long[] getStart() {
        return start.clone();
    }
}
