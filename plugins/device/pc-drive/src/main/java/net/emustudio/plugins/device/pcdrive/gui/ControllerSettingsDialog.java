/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdrive.gui;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;

/** Configuration used by PC floppy and fixed-disk controllers. */
public final class ControllerSettingsDialog extends DialogBase {
    private final GUI gui;
    private final PluginSettings settings;
    private final JSpinner irq, dma;
    private final JTextField rom;

    /**
     * Create a settings window for a DMA disk controller.
     * @param parent application window
     * @param title controller title
     * @param gui emuStudio component factory
     * @param settings backing plugin settings
     * @param defaultIrq default interrupt input
     * @param defaultDma default DMA channel
     * @param hasOptionRom true to include the option ROM path
     */
    public ControllerSettingsDialog(JFrame parent, String title, GUI gui, PluginSettings settings,
                                    int defaultIrq, int defaultDma, boolean hasOptionRom) {
        super(parent, title, true);
        this.gui = gui;
        this.settings = settings;
        irq = new JSpinner(new SpinnerNumberModel(settings.getInt("irq").orElse(defaultIrq).intValue(), 0, 7, 1));
        dma = new JSpinner(new SpinnerNumberModel(settings.getInt("dmaChannel").orElse(defaultDma).intValue(), 0, 3, 1));
        rom = hasOptionRom ? gui.textField(settings.getString("firmwareFileName").orElse(""), 28) : null;
        buildContent();
    }

    @Override protected JComponent initializeComponents() {
        JPanel panel = gui.panel("insets dialog, fill", "[][grow]", "");
        panel.add(gui.label("IRQ:"));
        panel.add(irq, "wrap");
        panel.add(gui.label("DMA channel:"));
        panel.add(dma, "wrap");
        if (rom != null) {
            panel.add(gui.label("Option ROM:"));
            panel.add(rom, "growx, wrap");
        }
        panel.add(gui.label("Reopen the computer to apply changes."), "span, wrap");
        JButton save = gui.buttonMakePrimary(gui.button("Save"));
        save.addActionListener(event -> {
            settings.set("irq", (Integer) irq.getValue());
            settings.set("dmaChannel", (Integer) dma.getValue());
            if (rom != null) settings.set("firmwareFileName", rom.getText().trim());
            dispose();
        });
        getRootPane().setDefaultButton(save);
        panel.add(save, "span, align right");
        return panel;
    }
}
