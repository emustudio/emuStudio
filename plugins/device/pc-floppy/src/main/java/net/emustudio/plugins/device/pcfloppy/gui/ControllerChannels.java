/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy.gui;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;

import javax.swing.*;
import java.text.ParseException;

/**
 * IRQ and DMA settings shared by the floppy and fixed-disk controllers.
 */
public class ControllerChannels {
    protected final PluginSettings settings;
    private final JSpinner irq;
    private final JSpinner dma;

    public ControllerChannels(PluginSettings settings, int defaultIrq, int defaultDma) {
        this.settings = settings;
        irq = new JSpinner(new SpinnerNumberModel(settings.getInt("irq").orElse(defaultIrq).intValue(), 0, 7, 1));
        dma = new JSpinner(new SpinnerNumberModel(settings.getInt("dmaChannel").orElse(defaultDma).intValue(), 0, 3, 1));
    }

    public void addRows(GUI gui, JPanel panel) {
        addRow(gui, panel, "IRQ", irq);
        addRow(gui, panel, "DMA channel", dma);
    }

    private void addRow(GUI gui, JPanel panel, String text, JSpinner field) {
        JLabel label = gui.label(text);
        label.setLabelFor(field);
        panel.add(label);
        panel.add(field, "wmin 75, span 2, wrap");
    }

    public boolean commitEdits(Dialogs dialogs, String title) {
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
    }
}
