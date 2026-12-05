/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.altair8800.frontpanel;

import net.emustudio.application.api.MachineControl;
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

final class FrontPanel extends JPanel {
    private final MachineControl control;
    private final Bus8080 bus;
    private final DeviceImpl device;
    private final Theme theme;
    private final Lamp[] address = new Lamp[16];
    private final Lamp[] data = new Lamp[8];
    private final EnumMap<Signal, Lamp> status = new EnumMap<>(Signal.class);
    private final List<AbstractButton> pausedControls = new ArrayList<>();
    private final JLabel message = new JLabel(" ");
    private final JButton run;
    private final JButton stop;
    private final JButton step;
    private final JButton reset;
    private final JButton deposit;
    private final JButton depositNext;
    private final JToggleButton power;
    private Lamp waitLamp;
    private Lamp resetLamp;
    private boolean powered = true;
    private boolean commandPending;
    private long resetUntil = System.nanoTime();

    FrontPanel(MachineControl control, Bus8080 bus, DeviceImpl device, Theme theme) {
        super(new BorderLayout());
        this.control = control;
        this.bus = bus;
        this.device = device;
        this.theme = theme;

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

        setBackground(theme.caseColor);
        setBorder(BorderFactory.createEmptyBorder(15, 15, 15, 15));
        JPanel face = new JPanel(new GridBagLayout());
        face.setBackground(theme.face);
        face.setBorder(BorderFactory.createEmptyBorder(14, 14, 10, 14));
        add(face, BorderLayout.CENTER);

        GridBagConstraints row = new GridBagConstraints();
        row.gridx = 0;
        row.gridy = GridBagConstraints.RELATIVE;
        row.weightx = 1;
        row.fill = GridBagConstraints.HORIZONTAL;
        row.insets = new Insets(3, 0, 3, 0);
        if (theme == Theme.STYLIZED) face.add(title(), row);
        JPanel topLamps = grid(2);
        topLamps.add(statusLamps());
        topLamps.add(bitLamps("Data", "D", data));
        face.add(topLamps, row);
        JPanel addressLamps = new JPanel(new BorderLayout(8, 0));
        addressLamps.setOpaque(false);
        JPanel controlColumn = new JPanel(new BorderLayout());
        controlColumn.setOpaque(false);
        controlColumn.add(controlLamps(), BorderLayout.NORTH);
        addressLamps.add(controlColumn, BorderLayout.WEST);
        JPanel addressColumn = new JPanel(new BorderLayout(0, 5));
        addressColumn.setOpaque(false);
        addressColumn.add(bitLamps("Address", "A", address), BorderLayout.NORTH);
        addressColumn.add(bitSwitches(), BorderLayout.CENTER);
        addressLamps.add(addressColumn, BorderLayout.CENTER);
        face.add(addressLamps, row);
        face.add(commandSwitches(), row);
        message.setForeground(theme.lettering);
        face.add(message, row);
        if (theme == Theme.ORIGINAL) face.add(title(), row);

        Timer timer = new Timer(32, event -> refresh());
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                if (isShowing()) {
                    refresh();
                    timer.start();
                } else {
                    timer.stop();
                }
            }
        });
        refresh();
    }

    private JLabel title() {
        JLabel title = label("MITS  ALTAIR 8800");
        title.setHorizontalAlignment(SwingConstants.LEADING);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 22f));
        if (theme == Theme.ORIGINAL) {
            title.setOpaque(true);
            title.setForeground(theme.face);
            title.setBackground(theme.lettering);
            title.setBorder(BorderFactory.createEmptyBorder(3, 10, 4, 10));
        }
        return title;
    }

    private JPanel statusLamps() {
        JPanel lamps = grid(Signal.values().length);
        for (Signal signal : Signal.values()) {
            Lamp lamp = new Lamp();
            status.put(signal, lamp);
            lamps.add(group(signal.name(), lamp));
        }
        return group("Status", lamps);
    }

    private JPanel controlLamps() {
        JPanel lamps = grid(theme == Theme.ORIGINAL ? 2 : 4);
        waitLamp = new Lamp();
        lamps.add(group("WAIT", waitLamp));
        lamps.add(group("HLDA", new Lamp()));
        if (theme == Theme.STYLIZED) {
            resetLamp = new Lamp();
            lamps.add(group("RESET", resetLamp));
            lamps.add(group("HOLD", new Lamp()));
        }
        return group("Control", lamps);
    }

    private JPanel bitLamps(String name, String prefix, Lamp[] bits) {
        JPanel lamps = grid(bits.length);
        for (int bit = bits.length - 1; bit >= 0; bit--) {
            bits[bit] = new Lamp();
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
            toggle.setIcon(new ToggleIcon(false));
            toggle.setSelectedIcon(new ToggleIcon(true));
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
        JButton button = new JButton(name);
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
        JButton button = new JButton(name);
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
        status.forEach((signal, lamp) -> lamp.setLit(powered && sample.isAsserted(signal)));
        waitLamp.setLit(powered && !running);
        if (resetLamp != null) resetLamp.setLit(powered && System.nanoTime() - resetUntil < 0);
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

    private void renderBits(Lamp[] lamps, int bits) {
        for (int bit = 0; bit < lamps.length; bit++) {
            lamps[bit].setLit(powered && (bits & (1 << bit)) != 0);
        }
    }

    private JPanel group(String name, JComponent content) {
        JPanel group = new JPanel(new BorderLayout());
        group.setOpaque(false);
        JLabel caption = label(name);
        if (content instanceof Lamp) caption.setLabelFor(content);
        group.add(caption, BorderLayout.NORTH);
        group.add(content, BorderLayout.CENTER);
        return group;
    }

    private static JPanel grid(int columns) {
        JPanel panel = new JPanel(new GridLayout(1, columns, 4, 0));
        panel.setOpaque(false);
        return panel;
    }

    private static JPanel switchGroup(AbstractButton... buttons) {
        JPanel panel = new JPanel(new GridLayout(buttons.length, 1, 0, 3));
        panel.setOpaque(false);
        for (AbstractButton button : buttons) {
            button.setMargin(new Insets(4, 4, 4, 4));
            panel.add(button);
        }
        return panel;
    }

    private JLabel label(String text) {
        JLabel label = new JLabel(text, SwingConstants.CENTER);
        label.setForeground(theme.lettering);
        return label;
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

    private final class Lamp extends JComponent {
        private boolean lit;

        Lamp() {
            setPreferredSize(new Dimension(24, 21));
        }

        void setLit(boolean lit) {
            if (this.lit != lit) {
                this.lit = lit;
                repaint();
            }
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int x = (getWidth() - 12) / 2;
                int y = (getHeight() - 12) / 2;
                g.setColor(theme.caseColor.darker());
                g.fillOval(x - 2, y - 2, 16, 16);
                g.setColor(lit ? theme.lit.brighter() : theme.unlit);
                g.fillOval(x, y, 12, 12);
                if (lit) {
                    g.setColor(theme.lit.brighter().brighter());
                    g.fillOval(x + 2, y + 2, 5, 5);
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
