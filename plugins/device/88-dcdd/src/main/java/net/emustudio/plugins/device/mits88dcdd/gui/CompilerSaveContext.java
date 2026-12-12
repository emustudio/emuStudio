/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.gui;

import net.emustudio.emulib.application.ui.CompilerOutputContext;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.payload.ByteBlock;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmDiskFiles;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmDiskFiles.Target;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.Component;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

public final class CompilerSaveContext implements CompilerOutputContext, BiConsumer<CompiledProgram<ByteCode>, Boolean> {
    private static final Logger LOGGER = LoggerFactory.getLogger(CompilerSaveContext.class);
    private static final int COM_ENTRY = 0x0100;

    private final GUI gui;
    private final AtomicBoolean refreshQueued = new AtomicBoolean();
    private volatile CompiledProgram<ByteCode> latestPublication;
    private CpmDiskFiles files;

    private JButton offer;
    private JButton save;
    private JPanel row;
    private JComboBox<Target> drive;
    private JTextField filename;
    private JLabel status;
    private byte[] program;
    private String suggestedName;
    private List<Target> targets = List.of();
    private long rowVersion;
    private long targetRequest;

    public CompilerSaveContext(GUI gui) {
        this.gui = gui;
    }

    public void connect(CpmDiskFiles files) {
        this.files = files;
    }

    @Override public String getName() {
        return "88-DCDD Compiler output";
    }

    @Override public void accept(CompiledProgram<ByteCode> publication, Boolean loadable) {
        latestPublication = publication;
    }

    @Override public JComponent getHeaderComponent() {
        initializeComponents();
        return offer;
    }

    @Override public JComponent getInlineComponent() {
        initializeComponents();
        return row;
    }

    private void initializeComponents() {
        if (row != null) return;
        offer = gui.button("Save to CP/M disk");
        offer.setVisible(false);
        offer.addActionListener(event -> openRow());

        JLabel driveLabel = gui.label("Drive");
        drive = new JComboBox<>();
        drive.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                                    boolean selected, boolean focused) {
                Object label = value instanceof Target && !targets.contains(value) ? value + " (unavailable)" : value;
                return super.getListCellRendererComponent(list, label, index, selected, focused);
            }
        });
        driveLabel.setLabelFor(drive);
        JLabel filenameLabel = gui.label("Filename");
        filename = gui.textField("", 12);
        filenameLabel.setLabelFor(filename);
        save = gui.button("Save");
        save.addActionListener(event -> save());
        filename.addActionListener(event -> {
            if (save.isEnabled()) save();
        });
        JButton cancel = gui.button("Cancel");
        cancel.addActionListener(event -> closeRow());
        status = gui.label("");
        row = gui.panel("insets 2 8, fillx, hidemode 3", "[][grow,fill][][][][]", "");
        row.add(driveLabel);
        row.add(drive, "wmin 75");
        row.add(filenameLabel);
        row.add(filename);
        row.add(save);
        row.add(cancel, "wrap");
        row.add(status, "span, growx");
        row.setVisible(false);
    }

    @Override public void showBuild(Path source, Predicate<CompiledProgram<?>> isDisplayedBuild) {
        CompiledProgram<ByteCode> published = latestPublication;
        if (published == null || !isDisplayedBuild.test(published)) return;
        program = comBytes(published);
        if (program != null) {
            suggestedName = suggestName(source);
            mediaChanged();
        }
    }

    @Override public void clearBuild() {
        program = null;
        targetRequest++;
        targets = List.of();
        offer.setVisible(false);
        closeRow();
    }

    public void mediaChanged() {
        if (refreshQueued.compareAndSet(false, true)) {
            SwingUtilities.invokeLater(() -> {
                refreshQueued.set(false);
                refreshTargets();
            });
        }
    }

    private void refreshTargets() {
        if (program == null) return;
        long request = ++targetRequest;
        CompletableFuture.supplyAsync(files::writableTargets).whenComplete((available, failure) ->
                SwingUtilities.invokeLater(() -> {
                    if (targetRequest != request) return;
                    if (failure != null) {
                        LOGGER.warn("Could not check mounted CP/M images", failure);
                        availableTargets(List.of());
                    } else {
                        availableTargets(available);
                    }
                }));
    }

    private void availableTargets(List<Target> available) {
        targets = available;
        offer.setVisible(!available.isEmpty());
        if (row.isVisible()) {
            Target selected = (Target) drive.getSelectedItem();
            fillDrives(selected);
            if (selected != null && !available.contains(selected)) {
                status.setText("Selected drive image is no longer available. Choose another drive.");
            }
        }
    }

    private void openRow() {
        if (row.isVisible() || targets.isEmpty()) return;
        fillDrives(null);
        filename.setText(suggestedName);
        status.setText("");
        save.setEnabled(true);
        row.setVisible(true);
    }

    private void fillDrives(Target selected) {
        List<Target> choices = new ArrayList<>(targets);
        if (selected != null && !choices.contains(selected)) choices.add(0, selected);
        drive.setModel(new DefaultComboBoxModel<>(choices.toArray(new Target[0])));
        if (selected != null) drive.setSelectedItem(selected);
    }

    private void closeRow() {
        rowVersion++;
        row.setVisible(false);
        drive.removeAllItems();
    }

    private void save() {
        Target target = (Target) drive.getSelectedItem();
        if (target == null) {
            status.setText("Choose a mounted CP/M drive");
            return;
        }
        long version = rowVersion;
        String name = filename.getText();
        save.setEnabled(false);
        status.setText("Saving…");
        files.save(target, name, program).whenComplete((ignored, failure) -> SwingUtilities.invokeLater(() -> {
            if (version != rowVersion) return;
            save.setEnabled(true);
            status.setText(failure == null ? "Saved " + name.strip().toUpperCase(Locale.ROOT) + " to " + target
                    : CpmDiskFiles.errorMessage(failure));
        }));
    }

    static byte[] comBytes(CompiledProgram<ByteCode> build) {
        List<ByteBlock> blocks = build.getPayload().getBlocks();
        if (build.getEntryPoint().orElse(-1) != COM_ENTRY || blocks.size() != 1) return null;
        ByteBlock block = blocks.get(0);
        byte[] bytes = block.getData();
        return block.getAddress() == COM_ENTRY && bytes.length > 0 && bytes.length <= 0x10000 - COM_ENTRY ? bytes : null;
    }

    private static String suggestName(Path source) {
        String basename = source.getFileName().toString().replaceFirst("\\.[^.]*$", "")
                .replaceAll("[^A-Za-z0-9_-]", "").toUpperCase(Locale.ROOT);
        if (basename.isEmpty()) return "PROGRAM.COM";
        return basename.substring(0, Math.min(8, basename.length())) + ".COM";
    }
}
