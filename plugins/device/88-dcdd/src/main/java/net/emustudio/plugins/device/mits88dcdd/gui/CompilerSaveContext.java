/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.gui;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext.CompiledProgramListener;
import net.emustudio.emulib.plugin.compiler.payload.Artifact;
import net.emustudio.emulib.plugin.compiler.payload.ByteBlock;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmDiskFiles;
import net.emustudio.plugins.device.mits88dcdd.drive.MountedImage;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

public final class CompilerSaveContext implements CompiledProgramListener<ByteCode> {
    private static final int COM_ENTRY = 0x0100;

    private final GUI gui;
    private final CpmDiskFiles files;
    private SaveDialog dialog;
    private boolean closed;

    public CompilerSaveContext(GUI gui, CpmDiskFiles files) {
        this.gui = gui;
        this.files = files;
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

    @Override
    public boolean canLoadProgram(CompiledProgram<ByteCode> build) {
        return comBytes(build) != null && !files.writableTargets().isEmpty();
    }

    @Override
    public void loadProgram(CompiledProgram<ByteCode> build) {
        byte[] program = comBytes(build);
        if (program == null) throw new IllegalArgumentException("The build cannot be saved as a CP/M program");
        List<MountedImage> targets = files.writableTargets();
        if (targets.isEmpty()) throw new IllegalStateException("No writable CP/M disk is mounted");
        String filename = build.getArtifacts().stream().findFirst().map(Artifact::getPath)
                .map(CompilerSaveContext::suggestName).orElse("PROGRAM.COM");
        CompletableFuture<Void> saved = new CompletableFuture<>();
        SwingUtilities.invokeLater(() -> showDialog(program, targets, filename, saved));
        saved.join();
    }

    private void showDialog(byte[] program, List<MountedImage> targets, String filename, CompletableFuture<Void> saved) {
        try {
            if (closed) throw new IllegalStateException("88-DCDD is closed");
            if (dialog != null && dialog.isDisplayable())
                throw new IllegalStateException("A CP/M save is already open");
            Window owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
            dialog = new SaveDialog(owner, program, targets, filename, saved);
            dialog.setVisible(true);
        } catch (RuntimeException failure) {
            saved.completeExceptionally(failure);
        }
    }

    public void close() {
        SwingUtilities.invokeLater(() -> {
            closed = true;
            if (dialog != null) dialog.dispose();
        });
    }

    private final class SaveDialog extends DialogBase {
        private final byte[] program;
        private final CompletableFuture<Void> saved;
        private final JComboBox<MountedImage> drive;
        private final JTextField filename;
        private final JLabel status = gui.label("");
        private final JButton save = gui.button("Save");
        private final JButton cancel = gui.button("Cancel");

        private SaveDialog(Window owner, byte[] program, List<MountedImage> targets, String filename, CompletableFuture<Void> saved) {
            super(owner, "Save to CP/M disk", false);
            this.program = program;
            this.saved = saved;
            this.drive = new JComboBox<>(targets.toArray(new MountedImage[0]));
            this.filename = gui.textField(filename, 12);
            addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosed(WindowEvent event) {
                    saved.cancel(false);
                    if (dialog == SaveDialog.this) dialog = null;
                }
            });
            buildContent();
        }

        @Override
        protected JComponent initializeComponents() {
            JPanel panel = gui.panel("insets dialog, fillx", "[][grow,fill]", "");
            JLabel driveLabel = gui.label("Drive");
            driveLabel.setLabelFor(drive);
            JLabel filenameLabel = gui.label("Filename");
            filenameLabel.setLabelFor(filename);

            panel.add(driveLabel);
            panel.add(drive, "wrap");
            panel.add(filenameLabel);
            panel.add(filename, "wrap");
            panel.add(status, "span, growx, wrap");
            panel.add(save, "span, split 2, align right");
            panel.add(cancel);

            save.addActionListener(event -> save());
            cancel.addActionListener(event -> dispose());
            getRootPane().setDefaultButton(save);
            return panel;
        }

        @Override
        protected boolean shouldCloseOnEscape() {
            return cancel.isEnabled();
        }

        private void save() {
            MountedImage target = (MountedImage) drive.getSelectedItem();
            setSaving(true);
            status.setText("Saving…");
            files.save(target, filename.getText(), program).whenComplete((ignored, failure) ->
                    SwingUtilities.invokeLater(() -> {
                        if (failure == null) {
                            saved.complete(null);
                            dispose();
                        } else {
                            status.setText(CpmDiskFiles.errorMessage(failure));
                            setSaving(false);
                            pack();
                        }
                    }));
        }

        private void setSaving(boolean saving) {
            drive.setEnabled(!saving);
            filename.setEnabled(!saving);
            save.setEnabled(!saving);
            cancel.setEnabled(!saving);
            setDefaultCloseOperation(saving ? DO_NOTHING_ON_CLOSE : DISPOSE_ON_CLOSE);
        }
    }
}
