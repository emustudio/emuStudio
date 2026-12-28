/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.altair8800.frontpanel.gui;

import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.plugin.cpu.CPU.RunState;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.cpu.intel8080.api.FrontPanelBus;
import net.emustudio.plugins.cpu.intel8080.api.FrontPanelBus.Signal;
import net.emustudio.plugins.device.altair8800.frontpanel.AddressSwitches;
import net.jcip.annotations.GuardedBy;

import java.net.URL;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Window of the front panel. The lamps follow the bus only while the window is open.
 */
public final class FrontPanelWindow {
    private static final int REFRESH_PERIOD_MS = 33;
    private static final int CASE_COLOR = 0x39749B;
    private static final int FACE_COLOR = 0x232424;
    private static final int LETTERING_COLOR = 0xF5EFE1;
    private static final int NAMEPLATE_COLOR = 0xE8E8DD;
    private static final int MARGIN = 15;
    private static final String NO_MESSAGE = " "; // keeps the place for a message
    private static final Map<Signal, String> SIGNAL_TOOLTIPS = new EnumMap<>(Map.of(
            Signal.INTE, "Interrupts are enabled",
            Signal.PROT, "Memory is protected",
            Signal.MEMR, "Memory is read",
            Signal.INP, "Input from a port",
            Signal.M1, "The first byte of an instruction is read",
            Signal.OUT, "Output to a port",
            Signal.HLTA, "The CPU is halted",
            Signal.STACK, "The address is from the stack pointer",
            Signal.WO, "Dark if memory or a port is written",
            Signal.INT, "An interrupt is accepted"
    ));

    private final MachineControl machine;
    private final FrontPanelBus bus;
    private final AddressSwitches switches;
    private final Window window;
    private final Lamp[] addressLamps = new Lamp[AddressSwitches.COUNT];
    private final Lamp[] dataLamps = new Lamp[8];
    private final Map<Signal, Lamp> statusLamps = new EnumMap<>(Signal.class);
    private final Lamp waitLamp;
    private final Toggle power;
    private final Button stop;
    private final Button run;
    private final Button step;
    private final Button reset;
    private final List<Button> pausedButtons = new ArrayList<>();
    private final List<Button> depositButtons = new ArrayList<>();
    private final Label message;

    private volatile boolean powered = true;
    private volatile boolean commandPending;
    @GuardedBy("this")
    private ScheduledExecutorService refreshing;

    public FrontPanelWindow(GUI gui, String title, MachineControl machine, FrontPanelBus bus, AddressSwitches switches) {
        this.machine = Objects.requireNonNull(machine);
        this.bus = Objects.requireNonNull(bus);
        this.switches = Objects.requireNonNull(switches);
        this.window = gui.window(title);

        Panel face = window.column().colors(CASE_COLOR, LETTERING_COLOR).margin(MARGIN).grow()
                .column().colors(FACE_COLOR, LETTERING_COLOR).margin(MARGIN).gap(6).grow();
        Panel top = face.tiles(2);
        Panel status = group(top, "Status").tiles(Signal.values().length);
        for (Signal signal : Signal.values()) {
            statusLamps.put(signal, addLamp(status, signal.name()).tooltip(SIGNAL_TOOLTIPS.get(signal)));
        }
        addLamps(group(top, "Data"), dataLamps, "D");

        Panel middle = face.row().gap(8);
        Panel control = group(middle, "Control").tiles(2);
        waitLamp = addLamp(control, "WAIT").tooltip("The CPU is stopped");
        addLamp(control, "HLDA").tooltip("The CPU gave the bus to another device. The emulated CPU never does.");
        Panel address = middle.column().gap(5).grow();
        addLamps(group(address, "Address"), addressLamps, "A");
        Panel banks = address.tiles(2);
        addSwitches(group(banks, "Sense switches · A15–A8"), 15);
        addSwitches(group(banks, "Address / data switches · A7–A0"), 7);

        Panel commands = face.tiles(9);
        power = commandGroup(commands).toggleButton("Power").on(true).onChange(this::setPower);
        Panel execution = commandGroup(commands);
        stop = execution.button("Stop", () -> submit(machine::pause));
        run = execution.button("Run", () -> submit(machine::start));
        step = commandGroup(commands).button("Single step", () -> submit(machine::step));
        Panel examine = commandGroup(commands);
        pausedButtons.add(examine.button("Examine", () -> change(() -> bus.examine(switches.getAddress())))
                .tooltip("Go to the address on the switches and show the byte there"));
        pausedButtons.add(examine.button("Examine next", () -> change(bus::examineNext))
                .tooltip("Go to the next address and show the byte there"));
        Panel deposit = commandGroup(commands);
        depositButtons.add(deposit.button("Deposit", () -> change(() -> bus.deposit(switches.getData())))
                .tooltip("Write the byte on the data switches to the shown address"));
        depositButtons.add(deposit.button("Deposit next", () -> change(() -> bus.depositNext(switches.getData())))
                .tooltip("Write the byte on the data switches to the next address"));
        Panel resets = commandGroup(commands);
        reset = resets.button("Reset", () -> submit(() -> machine.resetCpu(0)))
                .tooltip("Start again at the address 0. Memory does not change.");
        pausedButtons.add(resets.button("Clear I/O", () -> submit(machine::resetDevices)).tooltip("Reset all devices"));
        Panel protection = commandGroup(commands);
        pausedButtons.add(protection.button("Protect", () -> change(() -> bus.setWriteProtected(true)))
                .tooltip("Protect the memory from writes"));
        pausedButtons.add(protection.button("Unprotect", () -> change(() -> bus.setWriteProtected(false)))
                .tooltip("Allow writes to the memory"));
        addAuxiliary(commandGroup(commands), "Aux 1");
        addAuxiliary(commandGroup(commands), "Aux 2");

        message = face.label(NO_MESSAGE);
        face.row().colors(NAMEPLATE_COLOR, 0).image(resource("altair-8800-nameplate.png"));
        window.onClose(this::stopRefreshing);
    }

    private static Panel group(Panel parent, String caption) {
        Panel group = parent.column().gap(0);
        group.label(caption).center();
        return group;
    }

    private static Panel commandGroup(Panel commands) {
        return commands.tiles(1).gap(3);
    }

    private static Lamp addLamp(Panel panel, String label) {
        return panel.lamp(label).images(resource("lamp-off.png"), resource("lamp-on.png"));
    }

    private static void addLamps(Panel group, Lamp[] lamps, String prefix) {
        Panel panel = group.tiles(lamps.length);
        for (int bit = lamps.length - 1; bit >= 0; bit--) {
            lamps[bit] = addLamp(panel, prefix + bit);
        }
    }

    private void addSwitches(Panel group, int highestBit) {
        Panel panel = group.tiles(8);
        for (int bit = highestBit; bit > highestBit - 8; bit--) {
            int switchBit = bit;
            panel.toggleButton(Integer.toString(bit))
                    .icon(resource("switch-down.png"), resource("switch-up.png"))
                    .on((switches.getAddress() >>> bit & 1) != 0)
                    .tooltip((bit < 8 ? "Address and data switch " : "Address and sense switch ") + bit)
                    .onChange(up -> switches.set(switchBit, up));
        }
    }

    private static void addAuxiliary(Panel group, String text) {
        group.button(text, () -> {
        }).enabled(false).tooltip("No peripheral is connected to this switch");
    }

    private static URL resource(String name) {
        return FrontPanelWindow.class.getResource(name);
    }

    public void show() {
        window.show();
        startRefreshing();
    }

    public void destroy() {
        stopRefreshing();
        window.close();
    }

    private synchronized void startRefreshing() {
        if (refreshing == null) {
            bus.setCaptured(true);
            refreshing = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "altair-front-panel");
                thread.setDaemon(true);
                return thread;
            });
            refreshing.scheduleWithFixedDelay(this::refresh, 0, REFRESH_PERIOD_MS, TimeUnit.MILLISECONDS);
        }
    }

    private synchronized void stopRefreshing() {
        if (refreshing != null) {
            refreshing.shutdownNow();
            refreshing = null;
            bus.setCaptured(false);
        }
    }

    private void setPower(boolean on) {
        if (on) {
            submit(() -> machine.resetCpu(0).thenRun(() -> powered = true));
        } else {
            submit(() -> machine.pause().thenRun(() -> powered = false));
        }
    }

    private void change(Runnable action) {
        message.text(NO_MESSAGE);
        try {
            action.run();
        } catch (IllegalStateException e) {
            message.text(e.getMessage());
        }
    }

    private void submit(Supplier<CompletableFuture<Void>> command) {
        message.text(NO_MESSAGE);
        commandPending = true;
        command.get().whenComplete((ignored, failure) -> {
            commandPending = false;
            if (failure != null) {
                Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                        ? failure.getCause() : failure;
                message.text(cause.getMessage() == null ? cause.toString() : cause.getMessage());
                power.on(powered);
            }
        });
    }

    private void refresh() {
        FrontPanelBus.Sample sample = bus.sample();
        RunState state = machine.getRunState();
        boolean running = state == RunState.STATE_RUNNING;
        boolean ready = powered && !commandPending;
        boolean paused = ready && !running;
        boolean canExecute = paused && state == RunState.STATE_STOPPED_BREAK;

        showBits(addressLamps, sample.getAddress());
        showBits(dataLamps, sample.getData());
        statusLamps.forEach((signal, lamp) -> lamp.on(powered && sample.isActive(signal) != (signal == Signal.WO)));
        waitLamp.on(powered && !running);

        power.enabled(!commandPending);
        stop.enabled(ready && running);
        run.enabled(canExecute);
        step.enabled(canExecute);
        reset.enabled(ready);
        pausedButtons.forEach(button -> button.enabled(paused));
        boolean canDeposit = paused && !sample.isActive(Signal.PROT);
        depositButtons.forEach(button -> button.enabled(canDeposit));
    }

    private void showBits(Lamp[] lamps, int value) {
        for (int bit = 0; bit < lamps.length; bit++) {
            lamps[bit].on(powered && (value >>> bit & 1) != 0);
        }
    }
}
