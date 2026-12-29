/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import net.jcip.annotations.ThreadSafe;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * How emuStudio shows windows of one plugin. The options are stored in the plugin table of the computer configuration,
 * outside the settings of the plugin.
 */
@ThreadSafe
public final class WindowOptions {
    private static final String ALWAYS_ON_TOP = "alwaysOnTop";
    private static final String SHOWN_AT_STARTUP = "showAtStartup";

    private final Config config;
    private final Object lock;
    private final Runnable save;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /**
     * Creates options which are not saved.
     *
     * @param config configuration of the plugin, used by nobody else
     */
    public WindowOptions(Config config) {
        this(config, new Object(), () -> {
        });
    }

    /**
     * Creates options which are a part of a bigger configuration.
     *
     * @param config configuration of the plugin
     * @param lock   guards the whole configuration, see {@link PluginSettingsImpl}
     * @param save   called after each change while holding the lock, to save the configuration
     */
    public WindowOptions(Config config, Object lock, Runnable save) {
        this.config = Objects.requireNonNull(config);
        this.lock = Objects.requireNonNull(lock);
        this.save = Objects.requireNonNull(save);
    }

    public boolean isAlwaysOnTop() {
        return get(ALWAYS_ON_TOP);
    }

    public void setAlwaysOnTop(boolean alwaysOnTop) {
        set(ALWAYS_ON_TOP, alwaysOnTop);
    }

    /**
     * @return true if the plugin window opens with the computer
     */
    public boolean isShownAtStartup() {
        return get(SHOWN_AT_STARTUP);
    }

    public void setShownAtStartup(boolean shownAtStartup) {
        set(SHOWN_AT_STARTUP, shownAtStartup);
    }

    /**
     * @param listener called after a change, in the thread which made it
     */
    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    public void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    private boolean get(String name) {
        synchronized (lock) {
            return Boolean.TRUE.equals(config.get(name));
        }
    }

    private void set(String name, boolean value) {
        synchronized (lock) {
            if (get(name) == value) {
                return;
            }
            config.set(name, value);
            save.run();
        }
        listeners.forEach(Runnable::run);
    }
}
