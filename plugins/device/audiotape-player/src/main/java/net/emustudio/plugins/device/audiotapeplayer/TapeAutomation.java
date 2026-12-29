/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.audiotapeplayer;

import net.emustudio.emulib.emulation.PassedCyclesListener;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Performs prepared steps with the tape player, one after another. Delays and playing take the time of the emulated CPU,
 * so the result does not depend on the speed of the emulation.
 */
@ThreadSafe
public class TapeAutomation implements PassedCyclesListener {
    private static final Logger LOGGER = LoggerFactory.getLogger(TapeAutomation.class);
    private static final long TSTATES_PER_SECOND = 1000L * TapeSignal.TSTATES_PER_MS;

    private final TapePlayer player;

    private volatile AutomationEvent current; // null if the automation does not run
    private volatile Runnable changeListener = () -> {
    };

    @GuardedBy("this")
    private List<AutomationEvent> events = List.of();
    @GuardedBy("this")
    private int index;
    @GuardedBy("this")
    private long delay;

    /**
     * Creates the automation, which does not run yet.
     *
     * @param player tape player
     */
    TapeAutomation(TapePlayer player) {
        this.player = Objects.requireNonNull(player);
    }

    /**
     * Sets a listener of the current step. It can be called by any thread, also by the one which executes instructions.
     *
     * @param listener listener
     */
    public void setChangeListener(Runnable listener) {
        changeListener = Objects.requireNonNull(listener);
    }

    /**
     * Starts the steps from the first one. If the automation is running, it is stopped before.
     *
     * @param newEvents steps
     */
    public void play(List<AutomationEvent> newEvents) {
        stop();
        synchronized (this) {
            events = List.copyOf(newEvents);
            index = 0;
            performEvents();
        }
        changeListener.run();
    }

    /**
     * Stops the automation, and the tape if it was started by the current step.
     */
    public void stop() {
        synchronized (this) {
            AutomationEvent event = current;
            if (event == null) {
                return;
            }
            current = null;
            if (event.getType() == AutomationEvent.Type.PLAY) {
                player.stop();
            }
        }
        changeListener.run();
    }

    @Override
    public void passedCycles(long tstates) {
        if (current == null) {
            return;
        }
        synchronized (this) {
            AutomationEvent event = current;
            if (event == null) {
                return;
            }
            if (event.getType() == AutomationEvent.Type.DELAY) {
                delay -= tstates;
                if (delay > 0) {
                    return;
                }
            } else if (player.getState() == TapePlayer.State.PLAYING) {
                return;
            }
            index++;
            performEvents();
        }
        changeListener.run();
    }

    // Performs steps up to the first one which takes some time
    @GuardedBy("this")
    private void performEvents() {
        for (; index < events.size(); index++) {
            AutomationEvent event = events.get(index);
            LOGGER.info("Tape automation, step {}: {}", index + 1, event);
            try {
                if (takesTime(event)) {
                    current = event;
                    return;
                }
            } catch (IOException | InvalidPathException e) {
                LOGGER.error("Tape automation stopped, cannot load {}", event.getParameter(), e);
                current = null;
                return;
            }
        }
        LOGGER.info("Tape automation finished");
        current = null;
    }

    @GuardedBy("this")
    private boolean takesTime(AutomationEvent event) throws IOException {
        switch (event.getType()) {
            case LOAD_TAPE:
                player.load(DeviceImpl.inMedia(Path.of(event.getParameter())));
                return false;
            case DELAY:
                delay = Long.parseLong(event.getParameter()) * TSTATES_PER_SECOND;
                return delay > 0;
            case PLAY:
                player.play();
                return player.getState() == TapePlayer.State.PLAYING;
            case STOP:
                player.stop();
                return false;
            default:
                player.eject();
                return false;
        }
    }

    public boolean isRunning() {
        return current != null;
    }

    /**
     * Returns the step which is being performed.
     *
     * @return one of the objects given to {@link #play(List)}; empty if the automation does not run
     */
    public Optional<AutomationEvent> getCurrent() {
        return Optional.ofNullable(current);
    }
}
