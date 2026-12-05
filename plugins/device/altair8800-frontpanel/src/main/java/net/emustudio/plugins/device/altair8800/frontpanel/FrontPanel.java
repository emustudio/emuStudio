/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.altair8800.frontpanel;

import net.emustudio.application.api.MachineControl;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.plugin.cpu.CPU.RunState;
import net.emustudio.plugins.cpu.intel8080.api.Bus8080;
import net.emustudio.plugins.cpu.intel8080.api.Bus8080.Signal;

import javax.swing.*;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

final class FrontPanel {
    private final GUI gui;
    private final JPanel component;
    private final MachineControl control;
    private final Bus8080 bus;
    private final DeviceImpl device;
    private final Theme theme;
    private final JLabel[] address = new JLabel[16];
    private final JLabel[] data = new JLabel[8];
    private final EnumMap<Signal, JLabel> status = new EnumMap<>(Signal.class);
    private final Icon litLamp;
    private final Icon unlitLamp;
    private final Icon switchDown = new ToggleIcon(false);
    private final Icon switchUp = new ToggleIcon(true);
    private final List<AbstractButton> pausedControls = new ArrayList<>();
    private final JLabel message;
    private final JButton run;
    private final JButton stop;
    private final JButton step;
    private final JButton reset;
    private final JButton deposit;
    private final JButton depositNext;
    private final JToggleButton power;
    private final JLabel waitLamp;
    private final JLabel resetLamp;
    private boolean powered = true;
    private boolean commandPending;
    private long resetUntil = System.nanoTime();

    FrontPanel(GUI gui, MachineControl control, Bus8080 bus, DeviceImpl device, Theme theme) {
        this.gui = gui;
        this.control = control;
        this.bus = bus;
        this.device = device;
        this.theme = theme;
        litLamp = new LampIcon(true);
        unlitLamp = new LampIcon(false);
        waitLamp = lamp();
        resetLamp = theme == Theme.STYLIZED ? lamp() : null;
        message = gui.label(" ");
        message.setForeground(theme.lettering);

        power = new JToggleButton("Power", true);
        power.addActionListener(event -> {
            boolean turnOn = power.isSelected();
            if (turnOn) submit(this::resetCpu, () -> powered = true);
            else submit(control::pause, () -> powered = false);
        });
        run = button("Run", control::start);
        stop = button("Stop", control::pause);
        step = button("Single step", control::step);
        reset = button("Reset", this::resetCpu);
        deposit = button("Deposit", () -> deposit(0));
        depositNext = button("Deposit next", () -> deposit(1));

        component = gui.panel("insets 15, fill", "[grow,fill]", "[grow,fill]");
        component.setBackground(theme.caseColor);
        JPanel face = gui.panel("insets 17 14 13 14, gap 0 6, wrap 1", "[grow,fill]", "");
        face.setBackground(theme.face);
        component.add(face);
        if (theme == Theme.STYLIZED) face.add(stylizedTitle());

        JPanel topLamps = grid(2);
        topLamps.add(statusLamps());
        topLamps.add(bitLamps("Data", "D", data));
        face.add(topLamps);

        JPanel addressLamps = gui.panel("insets 0, gap 8 0", "[][grow,fill]", "");
        addressLamps.setOpaque(false);
        addressLamps.add(controlLamps(), "aligny top");
        JPanel addressColumn = gui.panel("insets 0, gap 0 5, wrap 1", "[grow,fill]", "");
        addressColumn.setOpaque(false);
        addressColumn.add(bitLamps("Address", "A", address));
        addressColumn.add(bitSwitches());
        addressLamps.add(addressColumn);
        face.add(addressLamps);
        face.add(commandSwitches());
        face.add(message);
        if (theme == Theme.ORIGINAL) face.add(originalNameplate());

        Timer timer = new Timer(32, event -> refresh());
        component.addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                if (component.isShowing()) {
                    refresh();
                    timer.start();
                } else {
                    timer.stop();
                }
            }
        });
        refresh();
    }

    JPanel component() {
        return component;
    }

    private JLabel stylizedTitle() {
        JLabel title = gui.labelBold("MITS  ALTAIR 8800");
        title.setForeground(theme.lettering);
        title.setFont(title.getFont().deriveFont(22f));
        return title;
    }

    private JLabel originalNameplate() {
        JLabel nameplate = new JLabel(GUI.loadIcon("altair-8800-nameplate.png", FrontPanel.class));
        nameplate.getAccessibleContext().setAccessibleName("MITS Altair 8800 Computer");
        nameplate.setOpaque(true);
        nameplate.setBackground(new Color(0xE8E8DD));
        return nameplate;
    }

    private JPanel statusLamps() {
        JPanel lamps = grid(Signal.values().length);
        for (Signal signal : Signal.values()) {
            JLabel lamp = lamp();
            status.put(signal, lamp);
            lamps.add(group(signal.name(), lamp));
        }
        return group("Status", lamps);
    }

    private JPanel controlLamps() {
        JPanel lamps = grid(resetLamp == null ? 2 : 4);
        lamps.add(group("WAIT", waitLamp));
        lamps.add(group("HLDA", lamp()));
        if (resetLamp != null) {
            lamps.add(group("RESET", resetLamp));
            lamps.add(group("HOLD", lamp()));
        }
        return group("Control", lamps);
    }

    private JPanel bitLamps(String name, String prefix, JLabel[] bits) {
        JPanel lamps = grid(bits.length);
        for (int bit = bits.length - 1; bit >= 0; bit--) {
            bits[bit] = lamp();
            lamps.add(group(prefix + bit, bits[bit]));
        }
        return group(name, lamps);
    }

    private JPanel bitSwitches() {
        JPanel banks = grid(2);
        banks.add(switchBank("Sense switches · A15–A8", 15));
        banks.add(switchBank("Address / data switches · A7–A0", 7));
        return banks;
    }

    private JPanel switchBank(String name, int highestBit) {
        JPanel toggles = grid(8);
        int switches = device.getAddressSwitches();
        for (int bit = highestBit; bit > highestBit - 8; bit--) {
            int position = bit;
            JToggleButton toggle = new JToggleButton(Integer.toString(bit), (switches & (1 << bit)) != 0);
            toggle.setMargin(new Insets(4, 2, 4, 2));
            toggle.getAccessibleContext().setAccessibleName("Address switch " + bit);
            toggle.setIcon(switchDown);
            toggle.setSelectedIcon(switchUp);
            toggle.setHorizontalTextPosition(SwingConstants.CENTER);
            toggle.setVerticalTextPosition(SwingConstants.BOTTOM);
            toggle.addActionListener(event -> device.setAddressBit(position, toggle.isSelected()));
            toggles.add(toggle);
        }
        return group(name, toggles);
    }

    private JPanel commandSwitches() {
        JPanel commands = grid(9);
        JButton examine = pausedButton("Examine", () -> {
            int location = device.getAddressSwitches();
            return control.mutate(() -> bus.examine(location));
        });
        JButton examineNext = pausedButton("Examine next",
                () -> control.mutate(() -> bus.examine(bus.getInstructionLocation() + 1)));
        commands.add(switchGroup(power));
        commands.add(switchGroup(stop, run));
        commands.add(switchGroup(step));
        commands.add(switchGroup(examine, examineNext));
        commands.add(switchGroup(deposit, depositNext));
        commands.add(switchGroup(reset, pausedButton("Clear I/O", control::clearDevices)));
        commands.add(switchGroup(pausedButton("Protect", () -> control.mutate(() -> bus.setWriteProtected(true))),
                pausedButton("Unprotect", () -> control.mutate(() -> bus.setWriteProtected(false)))));
        commands.add(switchGroup(auxiliary("Aux 1")));
        commands.add(switchGroup(auxiliary("Aux 2")));
        return commands;
    }

    private JButton auxiliary(String name) {
        JButton button = gui.button(name);
        button.setEnabled(false);
        button.setToolTipText("No peripheral is connected to this switch");
        return button;
    }

    private CompletableFuture<?> deposit(int offset) {
        int value = device.getAddressSwitches() & 0xFF;
        return control.mutate(() -> bus.deposit(bus.getInstructionLocation() + offset, value));
    }

    private CompletableFuture<?> resetCpu() {
        resetUntil = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(180);
        return control.resetCpuOnly(0);
    }

    private JButton button(String name, Supplier<CompletableFuture<?>> command) {
        JButton button = gui.button(name);
        button.addActionListener(event -> submit(command, () -> { }));
        return button;
    }

    private JButton pausedButton(String name, Supplier<CompletableFuture<?>> command) {
        JButton button = button(name, command);
        pausedControls.add(button);
        return button;
    }

    private void submit(Supplier<CompletableFuture<?>> command, Runnable success) {
        commandPending = true;
        message.setText(" ");
        command.get().whenComplete((ignored, failure) -> SwingUtilities.invokeLater(() -> {
            if (failure == null) {
                success.run();
            } else {
                Throwable cause = failure instanceof CompletionException ? failure.getCause() : failure;
                message.setText(cause.getMessage() == null ? cause.toString() : cause.getMessage());
            }
            commandPending = false;
            refresh();
        }));
        refresh();
    }

    private void refresh() {
        Bus8080.Sample sample = bus.sample();
        RunState state = control.getRunState();
        boolean running = state == RunState.STATE_RUNNING || control.isTimedRunning();
        boolean ready = !commandPending && !control.isBusy();
        boolean paused = powered && ready && !running;
        boolean canExecute = paused && state == RunState.STATE_STOPPED_BREAK;
        renderBits(address, sample.address);
        renderBits(data, sample.data);
        status.forEach((signal, lamp) -> setLit(lamp, sample.isAsserted(signal)));
        setLit(waitLamp, !running);
        if (resetLamp != null) setLit(resetLamp, System.nanoTime() - resetUntil < 0);
        power.setSelected(powered);
        power.setEnabled(ready);
        run.setEnabled(canExecute);
        step.setEnabled(canExecute);
        stop.setEnabled(powered && running && !commandPending);
        reset.setEnabled(powered && ready);
        pausedControls.forEach(button -> button.setEnabled(paused));
        boolean canDeposit = paused && !sample.isAsserted(Signal.PROT);
        deposit.setEnabled(canDeposit);
        depositNext.setEnabled(canDeposit);
    }

    private void renderBits(JLabel[] lamps, int bits) {
        for (int bit = 0; bit < lamps.length; bit++) {
            setLit(lamps[bit], (bits & (1 << bit)) != 0);
        }
    }

    private JLabel lamp() {
        JLabel lamp = gui.label("");
        lamp.setIcon(unlitLamp);
        lamp.setHorizontalAlignment(SwingConstants.CENTER);
        lamp.setPreferredSize(new Dimension(24, 21));
        return lamp;
    }

    private void setLit(JLabel lamp, boolean lit) {
        lamp.setIcon(powered && lit ? litLamp : unlitLamp);
    }

    private JPanel group(String name, JComponent content) {
        JPanel group = gui.panel("insets 0, gap 0, wrap 1", "[grow,fill]", "[top][grow,fill]");
        group.setOpaque(false);
        JLabel caption = gui.label(name);
        caption.setForeground(theme.lettering);
        caption.setHorizontalAlignment(SwingConstants.CENTER);
        if (content instanceof JLabel) caption.setLabelFor(content);
        group.add(caption);
        group.add(content);
        return group;
    }

    private JPanel grid(int columns) {
        JPanel panel = gui.panel("insets 0, gap 4 0", "[grow,fill,sg cell]".repeat(columns), "[grow,fill]");
        panel.setOpaque(false);
        return panel;
    }

    private JPanel switchGroup(AbstractButton... buttons) {
        JPanel panel = gui.panel("insets 0, gap 0 3, wrap 1",
                "[grow,fill]", "[grow,fill,sg switch]".repeat(buttons.length));
        panel.setOpaque(false);
        for (AbstractButton button : buttons) {
            button.setMargin(new Insets(4, 4, 4, 4));
            panel.add(button);
        }
        return panel;
    }

    enum Theme {
        ORIGINAL(0x39749B, 0x232424, 0xF5EFE1, 0xC42728, 0x5D2727),
        STYLIZED(0x101923, 0x213040, 0xE2EBF5, 0xFFC356, 0x614A32);

        final Color caseColor;
        final Color face;
        final Color lettering;
        final Color lit;
        final Color unlit;

        Theme(int caseColor, int face, int lettering, int lit, int unlit) {
            this.caseColor = new Color(caseColor);
            this.face = new Color(face);
            this.lettering = new Color(lettering);
            this.lit = new Color(lit);
            this.unlit = new Color(unlit);
        }

        static Theme fromSetting(String name) {
            return "stylized".equalsIgnoreCase(name) ? STYLIZED : ORIGINAL;
        }
    }

    private final class LampIcon implements Icon {
        private final boolean lit;

        LampIcon(boolean lit) {
            this.lit = lit;
        }

        @Override public int getIconWidth() { return 16; }
        @Override public int getIconHeight() { return 16; }

        @Override
        public void paintIcon(Component component, Graphics graphics, int x, int y) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(theme.caseColor.darker());
                g.fillOval(x, y, 16, 16);
                g.setColor(lit ? theme.lit.brighter() : theme.unlit);
                g.fillOval(x + 2, y + 2, 12, 12);
                if (lit) {
                    g.setColor(theme.lit.brighter().brighter());
                    g.fillOval(x + 4, y + 4, 5, 5);
                }
            } finally {
                g.dispose();
            }
        }
    }

    private static final class ToggleIcon implements Icon {
        private final boolean up;

        ToggleIcon(boolean up) {
            this.up = up;
        }

        @Override public int getIconWidth() { return 16; }
        @Override public int getIconHeight() { return 20; }

        @Override
        public void paintIcon(Component component, Graphics graphics, int x, int y) {
            graphics.setColor(Color.DARK_GRAY);
            graphics.fillOval(x + 1, y + 3, 14, 14);
            graphics.setColor(up ? new Color(0xE2B480) : Color.LIGHT_GRAY);
            graphics.fillRoundRect(x + 5, y + (up ? 0 : 8), 6, 12, 3, 3);
        }
    }
}
