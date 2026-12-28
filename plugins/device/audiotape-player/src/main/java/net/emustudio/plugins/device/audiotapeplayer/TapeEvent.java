/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.audiotapeplayer;

import net.jcip.annotations.Immutable;

import java.util.Objects;

/**
 * Something recorded on the tape, e.g. a pilot tone or a header of a program.
 */
@Immutable
public final class TapeEvent {
    public final long tstate;
    public final int length;
    public final String type;
    public final String details;

    /**
     * Creates the event.
     *
     * @param tstate  time from the beginning of the tape, in T-states
     * @param length  length of the first pulse in T-states; 0 if the event has no signal
     * @param type    type of the event
     * @param details details; can be empty
     */
    TapeEvent(long tstate, int length, String type, String details) {
        this.tstate = tstate;
        this.length = length;
        this.type = Objects.requireNonNull(type);
        this.details = Objects.requireNonNull(details);
    }
}
