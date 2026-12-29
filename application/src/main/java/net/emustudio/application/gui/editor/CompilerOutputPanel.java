/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.application.DaemonThreads;
import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.ListBox;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.jcip.annotations.NotThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/**
 * Output of the compiler: a status line, messages, and a button for each plugin which can load the compiled program.
 * Clicking a message with a position, or pressing Enter on it, shows the position in the source code.
 * <p>
 * Programs are loaded in the background, one at a time. Use it only on the UI thread.
 */
@NotThreadSafe
public final class CompilerOutputPanel {
    private static final Logger LOGGER = LoggerFactory.getLogger(CompilerOutputPanel.class);

    private final Panel panel;
    private final Label status;
    private final Panel targets;
    private final ListBox<Entry> list;
    private final List<Entry> entries = new ArrayList<>();
    private final ExecutorService loader = Executors.newSingleThreadExecutor(DaemonThreads.named("Program loader"));
    private int compilation;

    /**
     * @param gui      creates widgets
     * @param navigate shows a position in the source code
     */
    public CompilerOutputPanel(GUI gui, Consumer<SourceCodePosition> navigate) {
        Objects.requireNonNull(navigate);
        this.panel = gui.panel();

        Panel header = panel.row();
        this.status = header.label("").grow();
        this.targets = header.row();
        setStatus("Not compiled yet", Style.MUTED);

        this.list = panel.listBox(entries)
                .format(Entry::toString)
                .itemStyle(Entry::getStyle)
                .itemTooltip(entry -> entry.getPosition().map(position -> "Click to go to " + position).orElse(""))
                .onOpen(entry -> entry.getPosition().ifPresent(navigate))
                .openOnClick()
                .style(Style.MONOSPACE)
                .grow();
    }

    /**
     * Returns the panel with the output.
     *
     * @return panel
     */
    public Panel getPanel() {
        return panel;
    }

    /**
     * Clears the output before a compilation, including the load buttons.
     *
     * @param source compiled file
     */
    public void begin(Path source) {
        compilation++;
        entries.clear();
        list.items(entries);
        targets.clear();
        setStatus("Compiling " + source.getFileName() + "…");
    }

    /**
     * Adds a message of the compiler.
     *
     * @return index of the message, for {@link #select(int)}
     */
    public int add(CompilerMessage message) {
        addEntry(new Entry(message.getType(), message.toString(), message.getPosition().orElse(null)));
        return entries.size() - 1;
    }

    /**
     * Adds an error which the compiler did not report.
     */
    public void addError(String text) {
        addEntry(new Entry(CompilerMessage.Type.ERROR, text, null));
    }

    private void addEntry(Entry entry) {
        entries.add(entry);
        list.items(entries);
    }

    /**
     * Selects a message and scrolls to it.
     */
    public void select(int index) {
        list.select(entries.get(index));
    }

    /**
     * Shows the result of the compilation, and a button for each target.
     *
     * @param output  compiled file, or null if the compilation failed
     * @param targets where the program can be loaded
     */
    public void finish(Path output, List<ProgramLoaders.Target> targets) {
        if (output == null) {
            long errors = countErrors();
            setStatus(errors == 0 ? "Compilation failed"
                    : "Compilation failed: " + errors + (errors == 1 ? " error" : " errors"), Style.ERROR);
            return;
        }
        setStatus("Compiled to " + output.getFileName());
        if (targets.isEmpty()) {
            this.targets.label("No plugin can load the program").style(Style.MUTED);
        }
        for (ProgramLoaders.Target target : targets) {
            Button[] button = new Button[1];
            button[0] = this.targets.button("Load to " + target.getLabel(), () -> load(target, button[0]))
                    .tooltip(target.isMemory()
                            ? "Pauses the computer and loads the program to the memory, without reset. "
                            + "The next reset starts the program."
                            : "Loads the program, without reset");
        }
    }

    /**
     * Stops the loading thread; a program being loaded is loaded to the end.
     */
    public void dispose() {
        loader.shutdown();
    }

    private void load(ProgramLoaders.Target target, Button button) {
        int loadedCompilation = compilation;
        button.enabled(false);
        try {
            loader.execute(() -> {
                IOException failure = null;
                try {
                    target.load();
                } catch (IOException e) {
                    failure = e;
                } catch (Throwable e) {
                    LOGGER.error("Program loader \"{}\" failed", target.getLabel(), e);
                    failure = new IOException("Unexpected error: " + e, e);
                }
                IOException result = failure;
                SwingUtilities.invokeLater(() -> loaded(loadedCompilation, target, button, result));
            });
        } catch (RejectedExecutionException e) {
            button.enabled(true);
        }
    }

    private void loaded(int loadedCompilation, ProgramLoaders.Target target, Button button, IOException failure) {
        if (loadedCompilation != compilation) {
            if (failure != null) {
                LOGGER.error("Could not load the previous program to {}: {}", target.getLabel(), failure.getMessage());
            }
            return;
        }
        button.enabled(true);
        Entry entry;
        if (failure != null) {
            entry = new Entry(CompilerMessage.Type.ERROR,
                    "Could not load to " + target.getLabel() + ": " + failure.getMessage(), null);
        } else {
            OptionalInt start = target.getProgram().getEntryPoint();
            entry = new Entry(CompilerMessage.Type.INFO, target.isMemory() && start.isPresent()
                    ? String.format("Loaded to %s. The next reset starts the program at 0x%04X.",
                    target.getLabel(), start.getAsInt())
                    : "Loaded to " + target.getLabel() + ".", null);
        }
        addEntry(entry);
        list.select(entry);
    }

    private long countErrors() {
        return entries.stream().filter(entry -> entry.type == CompilerMessage.Type.ERROR).count();
    }

    private void setStatus(String text, Style... styles) {
        List<Style> all = new ArrayList<>(List.of(styles));
        all.add(Style.BOLD);
        status.text(text).style(all.toArray(new Style[0]));
    }

    private static final class Entry {
        private final CompilerMessage.Type type;
        private final String text;
        private final SourceCodePosition position;

        private Entry(CompilerMessage.Type type, String text, SourceCodePosition position) {
            this.type = type;
            this.text = text;
            this.position = position;
        }

        private Optional<SourceCodePosition> getPosition() {
            return Optional.ofNullable(position);
        }

        private Set<Style> getStyle() {
            switch (type) {
                case ERROR:
                    return Set.of(Style.ERROR);
                case WARNING:
                    return Set.of(Style.WARNING);
                default:
                    return Set.of();
            }
        }

        @Override
        public String toString() {
            switch (type) {
                case ERROR:
                    return "error: " + text;
                case WARNING:
                    return "warning: " + text;
                default:
                    return text;
            }
        }
    }
}
