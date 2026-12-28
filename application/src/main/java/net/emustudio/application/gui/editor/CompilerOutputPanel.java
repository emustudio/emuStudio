/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.emustudio.application.gui.editor;

import net.emustudio.application.Constants;
import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.jcip.annotations.NotThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import java.awt.*;
import java.awt.event.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/**
 * Output of the compiler: a status line, messages, and a button for each plugin which can load the compiled program.
 * Clicking a message with a position, or pressing Enter on it, shows the position in the source code.
 * <p>
 * Programs are loaded in the background, one at a time. Use it only in the event dispatch thread.
 */
@NotThreadSafe
public final class CompilerOutputPanel extends JPanel {
    private static final Logger LOGGER = LoggerFactory.getLogger(CompilerOutputPanel.class);
    private static final Color WARNING_COLOR = new Color(0x9a6700);

    private final Consumer<SourceCodePosition> navigate;
    private final DefaultListModel<Entry> entries = new DefaultListModel<>();
    private final JList<Entry> list = new JList<>(entries);
    private final JLabel status = new JLabel(" ");
    private final JPanel targets = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
    private final ExecutorService loader = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "Program loader");
        thread.setDaemon(true);
        return thread;
    });
    private int compilation;

    /**
     * @param navigate shows a position in the source code
     */
    public CompilerOutputPanel(Consumer<SourceCodePosition> navigate) {
        super(new BorderLayout());
        this.navigate = Objects.requireNonNull(navigate);

        status.setFont(status.getFont().deriveFont(Font.BOLD));
        setStatus("Not compiled yet", Constants.HINT_COLOR);
        JPanel header = new JPanel(new BorderLayout(8, 0));
        Color separator = Optional.ofNullable(UIManager.getColor("controlShadow")).orElse(Color.GRAY);
        header.setBorder(BorderFactory.createCompoundBorder(
                new MatteBorder(0, 0, 1, 0, separator),
                new EmptyBorder(4, 8, 4, 4)
        ));
        // keeps the height when load buttons appear
        header.add(Box.createVerticalStrut(new JButton("Load").getPreferredSize().height), BorderLayout.WEST);
        header.add(status, BorderLayout.CENTER);
        header.add(targets, BorderLayout.EAST);
        targets.setOpaque(false);

        list.setFont(Constants.FONT_MONOSPACED);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new EntryRenderer());
        list.getAccessibleContext().setAccessibleName("Compiler messages");
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) {
                    entryAt(e.getPoint()).flatMap(Entry::getPosition).ifPresent(navigate);
                }
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                boolean positioned = entryAt(e.getPoint()).flatMap(Entry::getPosition).isPresent();
                list.setCursor(positioned ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
            }
        };
        list.addMouseListener(mouse);
        list.addMouseMotionListener(mouse);
        list.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "goToSource");
        list.getActionMap().put("goToSource", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                Optional.ofNullable(list.getSelectedValue()).flatMap(Entry::getPosition).ifPresent(navigate);
            }
        });

        add(header, BorderLayout.NORTH);
        add(new JScrollPane(list), BorderLayout.CENTER);
    }

    /**
     * Clears the output before a compilation, including the load buttons.
     *
     * @param source compiled file
     */
    public void begin(Path source) {
        compilation++;
        entries.clear();
        targets.removeAll();
        targets.revalidate();
        targets.repaint();
        setStatus("Compiling " + source.getFileName() + "…", null);
    }

    /**
     * Adds a message of the compiler.
     *
     * @return index of the message, for {@link #select(int)}
     */
    public int add(CompilerMessage message) {
        entries.addElement(new Entry(message.getType(), message.toString(), message.getPosition().orElse(null)));
        return entries.size() - 1;
    }

    /**
     * Adds an error which the compiler did not report.
     */
    public void addError(String text) {
        entries.addElement(new Entry(CompilerMessage.Type.ERROR, text, null));
    }

    /**
     * Selects a message and scrolls to it.
     */
    public void select(int index) {
        list.setSelectedIndex(index);
        list.ensureIndexIsVisible(index);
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
                    : "Compilation failed: " + errors + (errors == 1 ? " error" : " errors"), Constants.ERROR_COLOR);
            return;
        }
        setStatus("Compiled to " + output.getFileName(), null);
        if (targets.isEmpty()) {
            JLabel none = new JLabel("No plugin can load the program");
            none.setForeground(Constants.HINT_COLOR);
            this.targets.add(none);
        }
        for (ProgramLoaders.Target target : targets) {
            JButton button = new JButton("Load to " + target.getLabel());
            button.setToolTipText(target.isMemory()
                    ? "Loads the program to the memory, without reset. The next reset starts the program."
                    : "Loads the program, without reset");
            button.addActionListener(e -> load(target, button));
            this.targets.add(button);
        }
        this.targets.revalidate();
        this.targets.repaint();
    }

    /**
     * Stops the loading thread; a program being loaded is loaded to the end.
     */
    public void dispose() {
        loader.shutdown();
    }

    private void load(ProgramLoaders.Target target, JButton button) {
        int loadedCompilation = compilation;
        button.setEnabled(false);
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
            button.setEnabled(true);
        }
    }

    private void loaded(int loadedCompilation, ProgramLoaders.Target target, JButton button, IOException failure) {
        if (loadedCompilation != compilation) {
            if (failure != null) {
                LOGGER.error("Could not load the previous program to {}: {}", target.getLabel(), failure.getMessage());
            }
            return;
        }
        button.setEnabled(true);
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
        entries.addElement(entry);
        list.ensureIndexIsVisible(entries.size() - 1);
    }

    private long countErrors() {
        long errors = 0;
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).type == CompilerMessage.Type.ERROR) {
                errors++;
            }
        }
        return errors;
    }

    private void setStatus(String text, Color color) {
        status.setText(text);
        status.setForeground(color == null ? UIManager.getColor("Label.foreground") : color);
    }

    private Optional<Entry> entryAt(Point point) {
        int index = list.locationToIndex(point);
        if (index < 0 || !list.getCellBounds(index, index).contains(point)) {
            return Optional.empty();
        }
        return Optional.of(entries.get(index));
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
    }

    private static final class EntryRenderer extends DefaultListCellRenderer {
        private static final EmptyBorder PADDING = new EmptyBorder(1, 6, 1, 6);

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                      boolean cellHasFocus) {
            Entry entry = (Entry) value;
            String prefix = entry.type == CompilerMessage.Type.ERROR ? "error: "
                    : entry.type == CompilerMessage.Type.WARNING ? "warning: " : "";
            super.getListCellRendererComponent(list, prefix + entry.text, index, isSelected, cellHasFocus);
            setBorder(BorderFactory.createCompoundBorder(getBorder(), PADDING));
            if (!isSelected) {
                if (entry.type == CompilerMessage.Type.ERROR) {
                    setForeground(Constants.ERROR_COLOR);
                } else if (entry.type == CompilerMessage.Type.WARNING) {
                    setForeground(WARNING_COLOR);
                }
            }
            setToolTipText(entry.position == null ? null : "Click to go to " + entry.position);
            return this;
        }
    }
}
