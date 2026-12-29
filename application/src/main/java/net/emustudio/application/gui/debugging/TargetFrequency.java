/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugging;

import net.emustudio.emulib.plugin.cpu.AbstractCPU;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.TextField;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Field with the target frequency of the CPU. A CPU which supports only some frequencies offers them in a list.
 */
public final class TargetFrequency {
    private final CPU cpu;
    private final CPUContext cpuContext;
    private final Dialogs dialogs;
    private final List<Double> supported;

    private Choice<Double> choice;
    private TextField field;
    private double shown = Double.NaN;

    public TargetFrequency(CPU cpu, CPUContext cpuContext, Dialogs dialogs) {
        this.cpu = Objects.requireNonNull(cpu);
        this.cpuContext = Objects.requireNonNull(cpuContext);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.supported = cpu.getDescriptor().getSetting(AbstractCPU.FREQUENCY_SETTING).stream()
                .flatMap(setting -> setting.getChoices().stream())
                .map(value -> ((Number) value).doubleValue())
                .collect(Collectors.toList());
    }

    /**
     * Adds the field without a label, unless the CPU cannot change its frequency.
     *
     * @return true if the field was added
     */
    public boolean build(Container<?> container) {
        if (Double.isNaN(cpuContext.getTargetFrequencyKHz())) {
            return false;
        }
        if (supported.isEmpty()) {
            field = container.textField("")
                    .tooltip("Frequency in kHz, MHz or GHz, or unlimited. Press Enter to apply it.");
            field.onEnter(this::apply);
        } else {
            choice = container.choice("", supported).format(TargetFrequency::format).tooltip("Frequency of the CPU");
            choice.onChange(this::apply);
        }
        refresh();
        return true;
    }

    /**
     * Shows the current frequency if a plugin changed it. A text which the user is editing is kept otherwise.
     */
    public void refresh() {
        double current = cpuContext.getTargetFrequencyKHz();
        if (Double.compare(current, shown) != 0) {
            show(current);
        }
    }

    private void show(double kHz) {
        shown = kHz;
        if (field != null) {
            field.text(format(kHz));
        } else if (choice != null) {
            List<Double> items = new ArrayList<>(supported);
            if (!items.contains(kHz)) {
                items.add(kHz);
            }
            choice.items(items).select(kHz);
        }
    }

    private void apply(String text) {
        try {
            apply(parse(text));
        } catch (NumberFormatException e) {
            reject("'" + text.strip() + "' is not a frequency. Enter, for example, 2 MHz, 500 kHz or unlimited.");
        }
    }

    private void apply(double kHz) {
        try {
            if (Double.compare(kHz, cpuContext.getTargetFrequencyKHz()) != 0) {
                cpu.setTargetFrequencyKHz(kHz);
            }
            show(cpuContext.getTargetFrequencyKHz());
        } catch (IllegalArgumentException | UnsupportedOperationException e) {
            reject(e.getMessage());
        }
    }

    private void reject(String message) {
        show(cpuContext.getTargetFrequencyKHz());
        dialogs.showError(message, "CPU frequency");
    }

    /**
     * @param text frequency with an optional unit kHz, MHz or GHz; kHz if it is missing. "unlimited" is infinity.
     * @return frequency in kHz
     * @throws NumberFormatException if the text is not a frequency
     */
    static double parse(String text) {
        String value = text.strip().toLowerCase(Locale.ROOT);
        if (value.equals("unlimited")) {
            return Double.POSITIVE_INFINITY;
        }
        int exponent = 0;
        if (value.endsWith("ghz")) {
            exponent = 6;
        } else if (value.endsWith("mhz")) {
            exponent = 3;
        }
        if (value.endsWith("hz")) {
            if (value.length() < 3 || "gmk".indexOf(value.charAt(value.length() - 3)) < 0) {
                throw new NumberFormatException("Unknown unit: " + text);
            }
            value = value.substring(0, value.length() - 3).strip();
        }
        if (!value.matches("[0-9]*\\.?[0-9]+|[0-9]+\\.")) {
            throw new NumberFormatException("Not a frequency: " + text);
        }
        return new BigDecimal(value).scaleByPowerOfTen(exponent).doubleValue();
    }

    static String format(double kHz) {
        if (Double.isInfinite(kHz)) {
            return "unlimited";
        }
        int exponent = 0;
        String unit = "kHz";
        if (kHz >= 1_000_000) {
            exponent = 6;
            unit = "GHz";
        } else if (kHz >= 1_000) {
            exponent = 3;
            unit = "MHz";
        }
        // Dividing in decimal keeps the text exact, so that parsing it gives the same frequency
        return BigDecimal.valueOf(kHz).scaleByPowerOfTen(-exponent).stripTrailingZeros().toPlainString() + " " + unit;
    }
}
