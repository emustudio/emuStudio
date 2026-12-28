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
package net.emustudio.plugins.device.zxspectrum.display;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUListener;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.plugin.memory.MemoryListener;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Screen and keyboard of the ZX Spectrum 48K: the part of the ULA which draws the picture, reads the keyboard and
 * interrupts the CPU after each frame.
 * <p>
 * Frames follow the cycles of the CPU. If the CPU does not count cycles, they follow the real time while the CPU runs.
 */
@ThreadSafe
public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    public static final String BORDER_SIZE = "border_size";
    public static final int DEFAULT_BORDER_SIZE = 32;
    public static final int MAX_BORDER_SIZE = 128;
    static final long FRAME_MILLIS = 20;
    static final long REDRAW_DELAY_MILLIS = 10;
    private static final long MIN_DRAW_NANOS = 15_000_000;
    private static final byte[] EMPTY_BUS = new byte[0];
    private static final String KEYS_HELP = "Shift = CAPS SHIFT, Ctrl or Alt = SYMBOL SHIFT, Backspace = DELETE, " +
            "arrows = CAPS SHIFT + 5 - 8";

    private final Keyboard keyboard = new Keyboard();
    private final FrameClock clock = new FrameClock(this::frame);
    private final AtomicBoolean redrawPending = new AtomicBoolean();
    private final MemoryListener memoryListener = this::memoryChanged;
    private final CPUListener cpuListener = new CPUListener() {
        @Override
        public void runStateChanged(CPU.RunState state) {
            if (state != CPU.RunState.STATE_RUNNING) {
                requestRedraw();
            }
        }

        @Override
        public void internalStateChanged() {
            requestRedraw();
        }
    };

    private volatile ContextZ80 cpu;
    private volatile MemoryContext<Byte> memory;
    private volatile Screen screen;
    private volatile ScheduledExecutorService scheduler;
    private volatile boolean portAttached;
    private long lastDrawNanos; // thread which calls frame() only

    private Window window; // UI thread only
    private PixelScreen pixelScreen; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        int borderSize = settings.getInt(BORDER_SIZE).orElse(DEFAULT_BORDER_SIZE);
        if (borderSize < 0 || borderSize > MAX_BORDER_SIZE) {
            throw new PluginInitializationException(
                    BORDER_SIZE + " must be 0 - " + MAX_BORDER_SIZE + ", but is " + borderSize);
        }
        ContextPool pool = applicationApi.getContextPool();
        ContextZ80 newCpu = pool.getOrThrow(ContextZ80.class);
        MemoryContext<Byte> newMemory = pool.getOrThrow(MemoryContext.class);
        if (newMemory.getCellType() != Byte.class) {
            throw new PluginInitializationException("The memory must have cells of type Byte");
        }

        Screen newScreen = new Screen(newMemory, borderSize);
        if (!newCpu.attachDevice(Port.NUMBER, new Port(keyboard, newScreen))) {
            throw new PluginInitializationException(
                    "Port " + Numbers.formatHex(Port.NUMBER, 8) + " of the CPU is used by another device");
        }
        cpu = newCpu;
        memory = newMemory;
        screen = newScreen;
        portAttached = true;
        scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "zxspectrum-display");
            thread.setDaemon(true);
            return thread;
        });

        newCpu.addCPUListener(cpuListener);
        newMemory.addMemoryListener(memoryListener);
        if (newCpu.isPassedCyclesSupported()) {
            newCpu.addPassedCyclesListener(clock);
        } else {
            LOGGER.warn("The CPU does not count cycles, so frames follow the real time while the CPU runs");
            scheduler.scheduleAtFixedRate(this::frameIfRunning, FRAME_MILLIS, FRAME_MILLIS, TimeUnit.MILLISECONDS);
        }
    }

    @Override
    public void reset() {
        clock.reset();
        Screen current = screen;
        if (current != null) {
            current.reset();
            requestRedraw();
        }
    }

    @Override
    public void destroy() {
        ContextZ80 currentCpu = cpu;
        if (currentCpu != null) {
            if (portAttached) {
                portAttached = false;
                currentCpu.detachDevice(Port.NUMBER);
            }
            currentCpu.removeCPUListener(cpuListener);
            currentCpu.removePassedCyclesListener(clock);
        }
        MemoryContext<Byte> currentMemory = memory;
        if (currentMemory != null) {
            currentMemory.removeMemoryListener(memoryListener);
        }
        ScheduledExecutorService currentScheduler = scheduler;
        if (currentScheduler != null) {
            currentScheduler.shutdownNow();
        }
        Screen currentScreen = screen;
        if (currentScreen != null) {
            currentScreen.attach(null);
        }
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return applicationApi.getRunMode().isGui();
    }

    @Override
    public void showGUI() {
        Screen current = screen;
        if (current == null || !isGuiSupported()) {
            return;
        }
        if (window == null) {
            window = applicationApi.getGUI().window(getDescriptor().getTitle());
            pixelScreen = window.pixelScreen(current.getWidth(), current.getHeight())
                    .grow()
                    .tooltip(KEYS_HELP)
                    .onKey(keyboard::keyChanged);
            window.onKey(keyboard::keyChanged).onClose(() -> {
                current.attach(null);
                keyboard.releaseAll();
            });
        }
        current.attach(pixelScreen);
        window.show();
        pixelScreen.focus();
        current.redraw();
    }

    Keyboard getKeyboard() {
        return keyboard;
    }

    Screen getScreen() {
        return screen;
    }

    private void frameIfRunning() {
        ContextZ80 current = cpu;
        if (current != null && current.getRunState() == CPU.RunState.STATE_RUNNING) {
            frame();
        }
    }

    private void frame() {
        Screen current = screen;
        cpu.signalInterrupt(EMPTY_BUS);
        current.nextFrame();
        if (current.isAttached()) {
            long now = System.nanoTime();
            if (now - lastDrawNanos >= MIN_DRAW_NANOS) {
                lastDrawNanos = now;
                current.redraw();
            } else {
                requestRedraw();
            }
        }
    }

    private void memoryChanged(int from, int to) {
        Screen current = screen;
        if (current != null && current.isAttached() && to >= Screen.BITMAP_START && from <= Screen.END
                && cpu.getRunState() != CPU.RunState.STATE_RUNNING) {
            requestRedraw();
        }
    }

    private void requestRedraw() {
        Screen current = screen;
        ScheduledExecutorService currentScheduler = scheduler;
        if (current == null || currentScheduler == null || !current.isAttached()
                || !redrawPending.compareAndSet(false, true)) {
            return;
        }
        try {
            currentScheduler.schedule(() -> {
                redrawPending.set(false);
                current.redraw();
            }, REDRAW_DELAY_MILLIS, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
            redrawPending.set(false);
        }
    }
}
