/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.audiotapeplayer;

import net.emustudio.emulib.emulation.PassedCyclesListener;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Plays a tape. The tape moves only when the CPU runs, by as many T-states as the CPU needed.
 */
@ThreadSafe
public class TapePlayer implements PassedCyclesListener {

    /**
     * State of the player.
     */
    public enum State {
        EMPTY,
        STOPPED,
        PLAYING
    }

    private final Consumer<Byte> earLine;
    private final Runnable releaseEarLine;

    private volatile State state = State.EMPTY;
    private volatile Path path;
    private volatile List<TapeEvent> events = List.of();
    private volatile int currentEvent = -1;
    private volatile int progress;
    private volatile Runnable changeListener = () -> {
    };

    @GuardedBy("this")
    private TapeSignal signal;
    @GuardedBy("this")
    private long position;
    @GuardedBy("this")
    private int nextEdge;

    /**
     * Creates the player without a tape.
     *
     * @param earLine        receives the level of the signal, 0 or 1
     * @param releaseEarLine called when the tape stops, so that it does not affect the line any more
     */
    TapePlayer(Consumer<Byte> earLine, Runnable releaseEarLine) {
        this.earLine = Objects.requireNonNull(earLine);
        this.releaseEarLine = Objects.requireNonNull(releaseEarLine);
    }

    /**
     * Sets a listener of the state, the progress and the current event. It can be called by any thread, also by the one
     * which executes instructions.
     *
     * @param listener listener
     */
    public void setChangeListener(Runnable listener) {
        changeListener = Objects.requireNonNull(listener);
    }

    /**
     * Inserts a tape instead of the current one.
     *
     * @param newPath TAP or TZX file
     * @throws IOException if the file cannot be read, or it is not a valid tape image. The current tape stays.
     */
    public void load(Path newPath) throws IOException {
        TapeSignal newSignal = TapeSignal.load(newPath);
        synchronized (this) {
            stopPlaying();
            signal = newSignal;
            path = newPath;
            events = newSignal.getEvents();
            rewind();
            state = State.STOPPED;
        }
        changeListener.run();
    }

    /**
     * Plays the tape from the beginning. Nothing happens if it plays already, or if there is no tape.
     */
    public void play() {
        synchronized (this) {
            if (state != State.STOPPED) {
                return;
            }
            rewind();
            state = State.PLAYING;
        }
        changeListener.run();
    }

    /**
     * Stops the tape.
     */
    public void stop() {
        synchronized (this) {
            if (state != State.PLAYING) {
                return;
            }
            stopPlaying();
        }
        changeListener.run();
    }

    /**
     * Stops the tape and takes it out.
     */
    public void eject() {
        synchronized (this) {
            if (state == State.EMPTY) {
                return;
            }
            stopPlaying();
            signal = null;
            path = null;
            events = List.of();
            rewind();
            state = State.EMPTY;
        }
        changeListener.run();
    }

    @GuardedBy("this")
    private void rewind() {
        position = 0;
        nextEdge = 0;
        progress = 0;
        currentEvent = -1;
    }

    @GuardedBy("this")
    private void stopPlaying() {
        if (state == State.PLAYING) {
            state = State.STOPPED;
            releaseEarLine.run();
        }
    }

    @Override
    public void passedCycles(long tstates) {
        if (state != State.PLAYING) {
            return;
        }
        boolean changed;
        synchronized (this) {
            if (state != State.PLAYING) {
                return;
            }
            position += tstates;
            while (nextEdge < signal.getEdgeCount() && signal.getTime(nextEdge) <= position) {
                earLine.accept(signal.getLevel(nextEdge));
                nextEdge++;
            }
            changed = updateProgress();
            if (position >= signal.getLength()) {
                stopPlaying();
                changed = true;
            }
        }
        if (changed) {
            changeListener.run();
        }
    }

    @GuardedBy("this")
    private boolean updateProgress() {
        int newEvent = currentEvent;
        while (newEvent + 1 < events.size() && events.get(newEvent + 1).tstate <= position) {
            newEvent++;
        }
        int newProgress = (int) Math.min(100, position * 100 / signal.getLength());
        boolean changed = newEvent != currentEvent || newProgress != progress;
        currentEvent = newEvent;
        progress = newProgress;
        return changed;
    }

    public State getState() {
        return state;
    }

    /**
     * Returns the file with the inserted tape.
     *
     * @return file, or empty if there is no tape
     */
    public Optional<Path> getTape() {
        return Optional.ofNullable(path);
    }

    /**
     * Returns what is on the inserted tape.
     *
     * @return events sorted by time; empty if there is no tape
     */
    public List<TapeEvent> getEvents() {
        return events;
    }

    /**
     * Returns the event at the position of the tape.
     *
     * @return index of the event; -1 at the beginning
     */
    public int getCurrentEvent() {
        return currentEvent;
    }

    /**
     * Returns the played part of the tape.
     *
     * @return percents, 0 - 100
     */
    public int getProgress() {
        return progress;
    }
}
