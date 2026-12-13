/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.spi.InlineProgramLoadTarget;
import net.emustudio.application.virtualcomputer.ProgramLoadTarget;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.payload.Artifact;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.text.DefaultCaret;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Consumer;

import static net.emustudio.application.gui.framework.EmuStudioGui.FONT_MONOSPACED;

public final class CompilerOutputPanel extends JPanel {
    private final JLabel status;
    private final JLabel details;
    private final JTextArea log;
    private final JButton goToSource;
    private final EmuStudioGui gui;
    private final JPanel loadButtons;
    private final JPanel inlineControls;
    private final Map<ProgramLoadTarget<?>, JButton> buttons = new HashMap<>();
    private final List<InlineProgramLoadTarget<?>> inlineTargets = new ArrayList<>();
    private final NavigableMap<Integer, Diagnostic> diagnostics = new TreeMap<>();
    private boolean compiling;
    private Path source;
    private int firstIssue;
    private int firstError;

    public CompilerOutputPanel(EmuStudioGui gui, Consumer<SourceCodePosition> navigateToSource) {
        super(new MigLayout("insets 0, fill, hidemode 3", "[grow]", ""));
        this.gui = gui;

        JLabel title = gui.label("Compiler output");
        status = gui.labelBold("");
        details = gui.label("");
        details.setFont(FONT_MONOSPACED);
        goToSource = gui.button("Go to source");
        loadButtons = gui.panel("insets 0", "", "");
        inlineControls = gui.panel("insets 0, fillx, hidemode 3", "[grow]", "");

        log = gui.textAreaReadOnly(3, 20);
        log.setFont(FONT_MONOSPACED);
        log.setLineWrap(true);
        log.setWrapStyleWord(true);
        title.setLabelFor(log);
        ((DefaultCaret) log.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);

        Action openDiagnostic = new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) {
                Diagnostic diagnostic = diagnosticAt(log.getCaretPosition());
                if (diagnostic != null) navigateToSource.accept(diagnostic.position);
            }
        };
        goToSource.addActionListener(openDiagnostic);
        log.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "openDiagnostic");
        log.getActionMap().put("openDiagnostic", openDiagnostic);
        log.addCaretListener(event -> updateGoToSource());
        log.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event) && event.getClickCount() == 2) {
                    Diagnostic diagnostic = diagnosticAt(log.viewToModel2D(event.getPoint()));
                    if (diagnostic != null) navigateToSource.accept(diagnostic.position);
                }
            }
        });

        JPanel header = new JPanel(new MigLayout("insets 4 8, hidemode 3", "[][grow,fill][right][right]", ""));
        header.add(title);
        header.add(status, "gapleft 6");
        header.add(goToSource);
        header.add(loadButtons, "right");
        header.add(details, "cell 0 1, span, growx, wmin 0");
        add(header, "growx, wrap");
        add(inlineControls, "growx, wrap, hidemode 3");
        add(gui.scrollPane(log), "grow, push");
        clear();
    }

    public void clear() {
        if (compiling) return;
        inlineTargets.forEach(InlineProgramLoadTarget::clearBuild);
        inlineTargets.clear();
        buttons.clear();
        loadButtons.removeAll();
        inlineControls.removeAll();
        inlineControls.setVisible(false);
        source = null;
        diagnostics.clear();
        log.setText("");
        log.setToolTipText(null);
        log.getAccessibleContext().setAccessibleDescription(null);
        goToSource.setVisible(false);
        goToSource.setEnabled(false);
        status.setText("No compilation yet");
        details.setText("");
        details.setVisible(false);
        details.setToolTipText(null);
        firstIssue = -1;
        firstError = -1;
        revalidate();
        repaint();
    }

    public void begin(Path source) {
        clear();
        compiling = true;
        this.source = source;
        status.setText("Compiling…");
        details.setText(source.getFileName().toString());
        details.setToolTipText(source.toString());
        details.setVisible(true);
    }

    public void append(CompilerMessage message) {
        int start = log.getDocument().getLength();
        if (message.getType() != CompilerMessage.Type.INFO && firstIssue == -1) firstIssue = start;
        if (message.getType() == CompilerMessage.Type.ERROR && firstError == -1) firstError = start;

        SourceCodePosition position = message.getPosition().orElse(null);
        String text = message.getMessage();
        if (position != null) {
            String location = basename(position.fileName);
            if (position.line > 0) {
                location += ":" + position.line;
                if (position.column >= 0) location += ":" + (position.column + 1L);
            }
            text = location + "  " + text;
        }
        if (message.getType() != CompilerMessage.Type.INFO || position != null) text = message.getType() + "  " + text;
        log.append(text + "\n");
        if (position != null) {
            diagnostics.put(start, new Diagnostic(log.getDocument().getLength(), position));
            if (!goToSource.isVisible()) {
                String hint = "Select a diagnostic and press Enter, or double-click it to open the source";
                log.setToolTipText(hint);
                log.getAccessibleContext().setAccessibleDescription(hint);
                goToSource.setVisible(true);
            }
            updateGoToSource();
        }
    }

    public void appendFailure(String reason) {
        if (firstError < 0) append(new CompilerMessage(CompilerMessage.Type.ERROR, reason, null));
    }

    public void finish(boolean successful, Optional<CompiledProgram<?>> program, List<ProgramLoadTarget<?>> targets,
                       Consumer<ProgramLoadTarget<?>> load) {
        compiling = false;
        status.setText(successful ? "Compiled" : "Compilation failed");
        program.ifPresent(this::showProgram);
        if (successful) targets.forEach(target -> addLoadTarget(target, load));
        revalidate();
        repaint();
        int offset = firstError >= 0 ? firstError : firstIssue;
        if (offset >= 0 && !log.hasFocus()) log.setCaretPosition(offset);
    }

    private <C> void addLoadTarget(ProgramLoadTarget<C> target, Consumer<ProgramLoadTarget<?>> load) {
        JButton button = gui.button("Load to " + target.name);
        buttons.put(target, button);
        loadButtons.add(button);
        button.setEnabled(target.enabled);
        button.addActionListener(event -> load.accept(target));
        if (target.program != null && target.listener instanceof InlineProgramLoadTarget<?>) {
            InlineProgramLoadTarget<C> inline = (InlineProgramLoadTarget<C>) target.listener;
            inlineTargets.add(inline);
            inlineControls.add(inline.getInlineComponent(), "growx, wrap");
            inlineControls.setVisible(true);
            inline.showBuild(source, target.program, button::setEnabled);
        }
    }

    private void showProgram(CompiledProgram<?> program) {
        var artifacts = program.getArtifacts();
        String entry = program.getEntryPoint().isPresent()
                ? String.format("Entry point 0x%04X", program.getEntryPoint().getAsInt()) : "No entry point";
        if (!artifacts.isEmpty()) {
            Artifact primary = artifacts.get(0);
            details.setText(primary.getPath().getFileName() + "   ·   " + entry);
            details.setToolTipText(primary.getPath().toString());
            log.append("Output  " + artifactText(primary) + "\n");
        } else {
            details.setText(entry);
            details.setToolTipText(null);
        }
        for (int i = 1; i < artifacts.size(); i++) {
            log.append("Export  " + artifactText(artifacts.get(i)) + "\n");
        }
    }

    private static String artifactText(Artifact artifact) {
        return artifact.getPath() + " (" + artifact.getFormat().getDescription() + ")";
    }

    public void loading(ProgramLoadTarget<?> target) {
        buttons.get(target).setEnabled(false);
        status.setText("Loading…");
    }

    public void loadFinished(ProgramLoadTarget<?> target, boolean sourceUnavailable, String error) {
        JButton button = buttons.get(target);
        if (button == null) return;
        button.setEnabled(true);
        if (error != null) {
            status.setText("Load failed");
            log.append("Could not load to " + target.name + ". " + error + "\n");
        } else {
            status.setText("Loaded to " + target.name);
            if (sourceUnavailable) {
                log.append("Source stepping is unavailable. You can still step by instruction.\n");
            }
        }
        log.setCaretPosition(log.getDocument().getLength());
    }

    private Diagnostic diagnosticAt(int offset) {
        Map.Entry<Integer, Diagnostic> entry = diagnostics.floorEntry(offset);
        return entry != null && offset < entry.getValue().end ? entry.getValue() : null;
    }

    private void updateGoToSource() {
        Diagnostic diagnostic = diagnosticAt(log.getCaretPosition());
        goToSource.setEnabled(diagnostic != null);
        goToSource.setToolTipText(diagnostic == null ? "Select a diagnostic with a source location"
                : "Open " + diagnostic.position.fileName + " (Enter)");
    }

    private static String basename(String path) {
        return path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1);
    }

    private static final class Diagnostic {
        private final int end;
        private final SourceCodePosition position;

        private Diagnostic(int end, SourceCodePosition position) {
            this.end = end;
            this.position = position;
        }
    }
}
