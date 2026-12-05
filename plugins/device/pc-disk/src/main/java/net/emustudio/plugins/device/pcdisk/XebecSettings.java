/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdisk;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.io.FileType;

import javax.swing.*;
import java.text.ParseException;
import java.util.List;

/** Xebec routing and option ROM configuration. */
public final class XebecSettings {
    private final PluginSettings settings;
    private final Dialogs dialogs;
    private final JSpinner irq;
    private final JSpinner dma;
    private final JTextField rom;

    XebecSettings(GUI gui, Dialogs dialogs, PluginSettings settings, int defaultIrq, int defaultDma) {
        this.settings = settings;
        this.dialogs = dialogs;
        irq = new JSpinner(new SpinnerNumberModel(settings.getInt("irq").orElse(defaultIrq).intValue(), 0, 7, 1));
        dma = new JSpinner(new SpinnerNumberModel(settings.getInt("dmaChannel").orElse(defaultDma).intValue(), 0, 3, 1));
        rom = gui.textField(settings.getString(DeviceImpl.OPTION_ROM).orElse(""), 28);
    }

    public void addRows(GUI gui, JPanel panel) {
        addRow(gui, panel, "IRQ", irq, "wmin 75, span 2, wrap");
        addRow(gui, panel, "DMA channel", dma, "wmin 75, span 2, wrap");
        addRow(gui, panel, "Option ROM", rom, "growx");
        JButton browse = gui.button("Browse…");
        browse.addActionListener(event -> dialogs.chooseFile("Select an option ROM", "Select", null, false,
                List.of(new FileType("ROM images", "bin", "rom"))).ifPresent(path -> rom.setText(path.toString())));
        panel.add(browse, "wrap");
    }

    private static void addRow(GUI gui, JPanel panel, String text, JComponent field, String constraints) {
        JLabel label = gui.label(text);
        label.setLabelFor(field);
        panel.add(label);
        panel.add(field, constraints);
    }

    public boolean commitEdits(String title) {
        try {
            irq.commitEdit();
            dma.commitEdit();
            return true;
        } catch (ParseException error) {
            dialogs.showError("Enter IRQ 0–7 and DMA channel 0–3.", title);
            return false;
        }
    }

    public void save() {
        settings.set("irq", (Integer) irq.getValue());
        settings.set("dmaChannel", (Integer) dma.getValue());
        settings.set(DeviceImpl.OPTION_ROM, rom.getText().trim());
    }
}
