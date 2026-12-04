/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcdrive.gui;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;
import java.text.ParseException;
import java.util.List;

/** Configuration used by PC floppy and fixed-disk controllers. */
public final class ControllerSettingsDialog extends DialogBase {
    private final GUI gui;
    private final Dialogs dialogs;
    private final PluginSettings settings;
    private final JSpinner irq, dma;
    private final JTextField rom;

    /**
     * Create a settings window for a DMA disk controller.
     * @param parent application window
     * @param title controller title
     * @param gui emuStudio component factory
     * @param dialogs emuStudio file picker and messages
     * @param settings backing plugin settings
     * @param defaultIrq default interrupt input
     * @param defaultDma default DMA channel
     * @param hasOptionRom true to include the option ROM path
     */
    public ControllerSettingsDialog(JFrame parent, String title, GUI gui, Dialogs dialogs, PluginSettings settings,
                                    int defaultIrq, int defaultDma, boolean hasOptionRom) {
        super(parent, title, true);
        this.gui = gui;
        this.dialogs = dialogs;
        this.settings = settings;
        irq = new JSpinner(new SpinnerNumberModel(settings.getInt("irq").orElse(defaultIrq).intValue(), 0, 7, 1));
        dma = new JSpinner(new SpinnerNumberModel(settings.getInt("dmaChannel").orElse(defaultDma).intValue(), 0, 3, 1));
        rom = hasOptionRom ? gui.textField(settings.getString("firmwareFileName").orElse(""), 28) : null;
        buildContent();
    }

    @Override protected JComponent initializeComponents() {
        JPanel panel = gui.panel("insets dialog, fillx, wrap 3", "[][grow][]", "");
        panel.add(label("IRQ", irq));
        panel.add(irq, "wmin 75, span 2, wrap");
        panel.add(label("DMA channel", dma));
        panel.add(dma, "wmin 75, span 2, wrap");
        if (rom != null) {
            panel.add(label("Option ROM", rom));
            panel.add(rom, "growx");
            JButton browse = gui.button("Browse…");
            browse.addActionListener(event -> dialogs.chooseFile("Select an option ROM", "Select", null, false,
                    List.of(new FileType("ROM images", "bin", "rom"))).ifPresent(path -> rom.setText(path.toString())));
            panel.add(browse);
        }
        panel.add(gui.label("Reopen the computer to apply changes."), "span, gaptop 8, wrap");
        JButton cancel = gui.button("Cancel");
        cancel.addActionListener(event -> dispose());
        JButton save = gui.buttonMakePrimary(gui.button("Save"));
        save.addActionListener(event -> {
            try {
                irq.commitEdit();
                dma.commitEdit();
            } catch (ParseException error) {
                dialogs.showError("Enter IRQ 0–7 and DMA channel 0–3.", getTitle());
                return;
            }
            settings.set("irq", (Integer) irq.getValue());
            settings.set("dmaChannel", (Integer) dma.getValue());
            if (rom != null) settings.set("firmwareFileName", rom.getText().trim());
            dispose();
        });
        getRootPane().setDefaultButton(save);
        panel.add(cancel, "span, split 2, align right, gaptop 8");
        panel.add(save);
        return panel;
    }

    private JLabel label(String text, JComponent field) {
        JLabel label = gui.label(text);
        label.setLabelFor(field);
        return label;
    }
}
