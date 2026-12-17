/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.ui.components.DialogBase;
import org.fife.ui.rsyntaxtextarea.*;
import org.fife.ui.rtextarea.RTextArea;
import org.fife.ui.rtextarea.RTextAreaEditorKit;

import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.colorchooser.AbstractColorChooserPanel;
import javax.swing.text.BadLocationException;
import java.awt.*;
import java.awt.event.*;
import java.util.List;
import java.util.*;
import java.util.function.UnaryOperator;

/**
 * Local editing commands. Knows generic token categories, never compiler keywords.
 */
final class EditorCommands {
    private static final String COLUMN_SELECTION_MODE = "Column Selection Mode";
    private static final String TOGGLE_COMMENT = "Toggle comment";

    private final TextEditorPane pane;
    private final Compiler compiler;
    private final MultipleSelection selections;
    private EditorState state = new EditorState(null);
    private final Map<String, Action> actions = new LinkedHashMap<>();
    private final Map<String, DialogBase> settingsDialogs = new HashMap<>();

    EditorCommands(TextEditorPane pane, Compiler compiler) {
        this.pane = pane;
        this.compiler = compiler;
        selections = new MultipleSelection(pane);
        int shortcut = RTextArea.getDefaultModifier();
        boolean mac = RTextArea.isOSX();
        int ctrl = InputEvent.CTRL_DOWN_MASK;
        int shift = InputEvent.SHIFT_DOWN_MASK;
        int alt = InputEvent.ALT_DOWN_MASK;

        InputMap input = pane.getInputMap();
        // RSyntaxTextArea binds this shortcut to delete-line by default.
        input.put(KeyStroke.getKeyStroke(KeyEvent.VK_D, shortcut), "none");
        input.put(KeyStroke.getKeyStroke(KeyEvent.VK_Z, shortcut | shift), RTextAreaEditorKit.rtaRedoAction);
        input.put(KeyStroke.getKeyStroke(mac ? KeyEvent.VK_BACK_SPACE : KeyEvent.VK_Y, shortcut), RTextAreaEditorKit.rtaDeleteLineAction);
        if (mac) {
            input.put(KeyStroke.getKeyStroke(KeyEvent.VK_UP, alt | shift), RTextAreaEditorKit.rtaLineUpAction);
            input.put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, alt | shift), RTextAreaEditorKit.rtaLineDownAction);
        }

        add("Reindent", KeyEvent.VK_I, ctrl | alt, () -> {
            selections.clear();
            editLines(pane, this::reindent);
        });
        add(TOGGLE_COMMENT, KeyEvent.VK_SLASH, shortcut, () -> invoke(RSyntaxTextAreaEditorKit.rstaToggleCommentAction));
        input.put(KeyStroke.getKeyStroke(KeyEvent.VK_DIVIDE, shortcut), TOGGLE_COMMENT);
        pane.addKeyListener(new KeyAdapter() {
            @Override
            public void keyTyped(KeyEvent event) {
                // X11 also sends a typed slash, and Swing ignores modifiers for typed bindings.
                if (event.getKeyChar() == '/' && event.getModifiersEx() == shortcut) {
                    event.consume();
                }
            }
        });
        add(COLUMN_SELECTION_MODE, mac ? KeyEvent.VK_8 : KeyEvent.VK_INSERT, (mac ? shortcut : alt) | shift,
                () -> actions.get(COLUMN_SELECTION_MODE).putValue(Action.SELECTED_KEY, selections.toggleColumnSelectionMode()));
        actions.get(COLUMN_SELECTION_MODE).putValue(Action.SELECTED_KEY, false);
        add("Go to line...", mac ? KeyEvent.VK_L : KeyEvent.VK_G, shortcut, this::goTo);
        add("Indentation...", 0, 0, this::indentationSettings);
        add("Token colors...", 0, 0, this::tokenColors);
    }

    void configure(EditorState state) {
        this.state = state;
        pane.setTabSize(Math.max(1, Math.min(16, state.number("TabSize", 4))));
        pane.setTabsEmulated(state.flag("Spaces", true));
        pane.setLineWrap(state.flag("Wrap", false));
        applyColors();
    }

    EditorState state() {
        return state;
    }

    List<JMenuItem> editMenuItems() {
        JMenuItem reindent = new JMenuItem(actions.get("Reindent"));
        JMenuItem toggleComment = new JMenuItem(actions.get(TOGGLE_COMMENT));
        JCheckBoxMenuItem columnSelection = new JCheckBoxMenuItem(actions.get(COLUMN_SELECTION_MODE));
        JMenuItem goTo = new JMenuItem(actions.get("Go to line..."));
        JMenuItem indentation = new JMenuItem(actions.get("Indentation..."));
        JMenuItem tokenColors = new JMenuItem(actions.get("Token colors..."));
        JCheckBoxMenuItem softWrap = new JCheckBoxMenuItem("Soft wrap", pane.getLineWrap());
        softWrap.addActionListener(e -> {
            boolean enabled = softWrap.isSelected();
            pane.setLineWrap(enabled);
            state.setFlag("Wrap", enabled);
        });
        return List.of(reindent, toggleComment, columnSelection, goTo, indentation, tokenColors, softWrap);
    }

    private void add(String name, int key, int modifiers, Runnable runnable) {
        Action action = new AbstractAction(name) {
            @Override
            public void actionPerformed(ActionEvent e) {
                try {
                    runnable.run();
                } catch (IllegalArgumentException | UnsupportedOperationException ex) {
                    JOptionPane.showMessageDialog(pane, ex.getMessage(), name, JOptionPane.ERROR_MESSAGE);
                }
            }
        };
        if (key != 0) {
            KeyStroke stroke = KeyStroke.getKeyStroke(key, modifiers);
            action.putValue(Action.ACCELERATOR_KEY, stroke);
            pane.getInputMap().put(stroke, name);
            pane.getActionMap().put(name, action);
        }
        actions.put(name, action);
    }

    Action action(String name) {
        return actions.get(name);
    }

    MultipleSelection selections() {
        return selections;
    }

    private void invoke(String key) {
        Action action = pane.getActionMap().get(key);
        if (action != null) action.actionPerformed(new ActionEvent(pane, ActionEvent.ACTION_PERFORMED, key));
    }

    private String reindent(String text) {
        int level = 0;
        Map<Integer, Integer> deltas = new HashMap<>();
        if (compiler != null) {
            for (net.emustudio.emulib.plugin.compiler.Token token : compiler.createLexer().analyze(text)) {
                if (token.getType() == net.emustudio.emulib.plugin.compiler.Token.BLOCK_START || token.getType() == net.emustudio.emulib.plugin.compiler.Token.BLOCK_END) {
                    int line = (int) text.substring(0, token.getOffset()).chars().filter(ch -> ch == '\n').count();
                    deltas.merge(line, token.getType() == net.emustudio.emulib.plugin.compiler.Token.BLOCK_START ? 1 : -1, Integer::sum);
                }
            }
        }
        List<String> result = new ArrayList<>();
        String indent = pane.getTabsEmulated() ? " ".repeat(pane.getTabSize()) : "\t";
        int line = 0;
        for (String value : text.split("\n", -1)) {
            int delta = deltas.getOrDefault(line++, 0);
            if (delta < 0) level = Math.max(0, level + delta);
            result.add(value.isBlank() ? "" : indent.repeat(level) + value.strip());
            if (delta > 0) level += delta;
        }
        return String.join("\n", result);
    }

    private void goTo() {
        String value = JOptionPane.showInputDialog(pane, "Line[:column] (starts at 1)", "Go to", JOptionPane.QUESTION_MESSAGE);
        if (value == null) return;
        try {
            String[] parts = value.trim().split(":", -1);
            int line = Integer.parseInt(parts[0]) - 1, column = parts.length > 1 ? Integer.parseInt(parts[1]) - 1 : 0;
            if (parts.length > 2 || line < 0 || line >= pane.getLineCount() || column < 0)
                throw new IllegalArgumentException("Invalid line or column");
            int start = pane.getLineStartOffset(line), end = Math.min(pane.getDocument().getLength(), pane.getLineEndOffset(line));
            pane.setCaretPosition(Math.min(start + column, end > start && line + 1 < pane.getLineCount() ? end - 1 : end));
        } catch (BadLocationException | NumberFormatException e) {
            throw new IllegalArgumentException("Enter a valid line[:column]");
        }
    }

    private void indentationSettings() {
        JSpinner size = new JSpinner(new SpinnerNumberModel(pane.getTabSize(), 1, 16, 1));
        JCheckBox spaces = new JCheckBox("Insert spaces", pane.getTabsEmulated());
        showSettings("Indentation", new Object[]{"Tab size", size, spaces}, JOptionPane.QUESTION_MESSAGE, () -> {
            pane.setTabSize((Integer) size.getValue());
            pane.setTabsEmulated(spaces.isSelected());
            state.setNumber("TabSize", pane.getTabSize());
            state.setFlag("Spaces", spaces.isSelected());
        });
    }

    private enum TokenColor {
        RESERVED("Reserved", "Reserved words", Token.RESERVED_WORD),
        IDENTIFIER("Identifier", "Identifiers", Token.IDENTIFIER),
        LABEL("Label", "Labels / definitions", Token.ANNOTATION),
        PREPROCESSOR("Preprocessor", "Directives / blocks", Token.PREPROCESSOR),
        COMMENT("Comment", "Comments", Token.COMMENT_MARKUP),
        LITERAL("Literal", "Literals", Token.LITERAL_NUMBER_DECIMAL_INT),
        REGISTER("Register", "Registers", Token.RESERVED_WORD_2),
        OPERATOR("Operator", "Operators", Token.OPERATOR),
        SEPARATOR("Separator", "Separators", Token.SEPARATOR),
        ERROR("Error", "Errors", Token.ERROR_IDENTIFIER);

        private final String keySuffix;
        private final String label;
        private final int type;

        TokenColor(String keySuffix, String label, int type) {
            this.keySuffix = keySuffix;
            this.label = label;
            this.type = type;
        }
    }

    private void tokenColors() {
        TokenColor[] options = TokenColor.values();
        String[] labels = Arrays.stream(options).map(option -> option.label).toArray(String[]::new);
        SyntaxScheme scheme = pane.getSyntaxScheme();
        Color[] original = Arrays.stream(options)
                .map(option -> Objects.requireNonNullElse(scheme.getStyle(option.type).foreground, pane.getForeground()))
                .toArray(Color[]::new);
        Color[] colors = original.clone();

        JList<String> categories = new JList<>(labels);
        categories.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        categories.setVisibleRowCount(labels.length);
        categories.setSelectedIndex(0);
        categories.getAccessibleContext().setAccessibleName("Token category");
        JColorChooser chooser = new JColorChooser(colors[0]);
        AbstractColorChooserPanel[] panels = chooser.getChooserPanels();
        panels[0] = new TokenColorSwatches();
        chooser.setChooserPanels(panels);
        categories.addListSelectionListener(event -> {
            int index = categories.getSelectedIndex();
            if (!event.getValueIsAdjusting() && index >= 0) chooser.setColor(colors[index]);
        });
        chooser.getSelectionModel().addChangeListener(event -> {
            int index = categories.getSelectedIndex();
            if (index >= 0) colors[index] = chooser.getColor();
        });

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, true, new JScrollPane(categories), chooser);
        split.setBorder(null);
        showSettings("Token colors", split, JOptionPane.PLAIN_MESSAGE, () -> {
            for (int i = 0; i < options.length; i++) {
                if (!colors[i].equals(original[i])) state.setTokenColor(options[i].keySuffix, colors[i].getRGB());
            }
            applyColors();
        });
    }

    private void showSettings(String title, Object content, int messageType, Runnable apply) {
        DialogBase open = settingsDialogs.get(title);
        if (open != null && open.isDisplayable()) {
            open.setVisible(true);
            return;
        }
        JOptionPane options = new JOptionPane(content, messageType, JOptionPane.OK_CANCEL_OPTION);
        DialogBase dialog = new DialogBase(SwingUtilities.getWindowAncestor(pane), title, false) {
            {
                options.addPropertyChangeListener(JOptionPane.VALUE_PROPERTY, event -> {
                    Object value = event.getNewValue();
                    if (value == JOptionPane.UNINITIALIZED_VALUE) return;
                    dispose();
                    if (Integer.valueOf(JOptionPane.OK_OPTION).equals(value)) apply.run();
                });
                buildContent();
            }

            @Override
            protected JComponent initializeComponents() {
                return options;
            }
        };
        settingsDialogs.put(title, dialog);
        dialog.setVisible(true);
    }

    void closeSettings() {
        settingsDialogs.values().forEach(DialogBase::dispose);
        settingsDialogs.clear();
    }

    void applyColors() {
        SyntaxScheme scheme = (SyntaxScheme) pane.getSyntaxScheme().clone();
        for (TokenColor category : TokenColor.values()) {
            Optional<Integer> color = state.tokenColor(category.keySuffix);
            if (color.isEmpty()) continue;
            int type = category.type;
            Color value = new Color(color.get(), true);
            scheme.getStyle(type).foreground = value;
            int first = type, last = type;
            if (type == Token.LITERAL_NUMBER_DECIMAL_INT) {
                first = Token.LITERAL_BOOLEAN;
                last = Token.LITERAL_BACKQUOTE;
            }
            if (type == Token.COMMENT_MARKUP) {
                first = Token.COMMENT_EOL;
                last = Token.COMMENT_MARKUP;
            }
            if (type == Token.ERROR_IDENTIFIER) {
                first = Token.ERROR_IDENTIFIER;
                last = Token.ERROR_STRING_DOUBLE;
            }
            for (int related = first; related <= last; related++) scheme.getStyle(related).foreground = value;
        }
        pane.setSyntaxScheme(scheme);
    }

    private static void editLines(RSyntaxTextArea pane, UnaryOperator<String> operation) {
        try {
            int selectedStart = pane.getSelectionStart();
            int selectedEnd = pane.getSelectionEnd();
            int start = 0;
            int end = pane.getDocument().getLength();
            if (selectedStart != selectedEnd) {
                start = pane.getLineStartOffset(pane.getLineOfOffset(selectedStart));
                end = Math.min(end, pane.getLineEndOffset(pane.getLineOfOffset(selectedEnd - 1)));
            }
            replaceText(pane, start, end, operation.apply(pane.getText(start, end - start)));
        } catch (BadLocationException e) {
            throw new IllegalArgumentException("Invalid selection", e);
        }
    }

    private static void replaceText(RSyntaxTextArea pane, int start, int end, String text) {
        pane.beginAtomicEdit();
        try {
            pane.select(start, end);
            pane.replaceSelection(text);
            pane.select(start, start + text.length());
        } finally {
            pane.endAtomicEdit();
        }
    }

    /** Swatches whose selection follows the chooser model even when another component has focus. */
    private static final class TokenColorSwatches extends AbstractColorChooserPanel {
        private static final int ROWS = 9;
        private static final int HUES = 30;
        private static final int CELL_SIZE = 16;
        private static final int RECENT_COLUMNS = 5;
        private static final int RECENT_ROWS = 7;
        private static final int CHANNEL_STEP = 51;
        private static final int[] GRAYS = {255, 204, 204, 153, 153, 102, 102, 51, 0};
        private static final Border SELECTED_BORDER = BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Color.BLACK, 2), BorderFactory.createLineBorder(Color.WHITE, 2));
        private static final Border SWATCH_BORDER = BorderFactory.createLineBorder(Color.DARK_GRAY);

        private final DefaultListModel<Color> recentColors = new DefaultListModel<>();
        private JList<Color> palette;
        private JList<Color> recent;
        private boolean updatingSelection;

        @Override
        protected void buildChooser() {
            removeAll();
            palette = new JList<>(paletteColors());
            palette.setVisibleRowCount(ROWS);
            configure(palette, "Swatches");
            recent = new JList<>(recentColors);
            recent.setVisibleRowCount(0);
            recent.setPreferredSize(new Dimension(RECENT_COLUMNS * CELL_SIZE, RECENT_ROWS * CELL_SIZE));
            configure(recent, "Recent colors");

            JPanel recentPanel = new JPanel(new BorderLayout());
            JLabel recentLabel = new JLabel("Recent:");
            recentLabel.setLabelFor(recent);
            recentPanel.add(recentLabel, BorderLayout.PAGE_START);
            recentPanel.add(recent, BorderLayout.CENTER);
            setLayout(new BorderLayout(12, 0));
            add(palette, BorderLayout.CENTER);
            add(recentPanel, BorderLayout.LINE_END);
        }

        @Override
        public void updateChooser() {
            Color color = getColorFromModel();
            updatingSelection = true;
            try {
                palette.setSelectedValue(color, false);
                if (color != null) remember(color);
                if (color != null && !color.equals(palette.getSelectedValue())) {
                    palette.clearSelection();
                    recent.setSelectedValue(color, false);
                } else {
                    recent.clearSelection();
                }
            } finally {
                updatingSelection = false;
            }
        }

        @Override public String getDisplayName() { return "Swatches"; }
        @Override public Icon getSmallDisplayIcon() { return null; }
        @Override public Icon getLargeDisplayIcon() { return null; }

        private void configure(JList<Color> swatches, String name) {
            swatches.setLayoutOrientation(JList.HORIZONTAL_WRAP);
            swatches.setFixedCellWidth(CELL_SIZE);
            swatches.setFixedCellHeight(CELL_SIZE);
            swatches.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            swatches.getAccessibleContext().setAccessibleName(name);
            swatches.setToolTipText("");
            JLabel cell = new JLabel();
            cell.setOpaque(true);
            swatches.setCellRenderer((list, color, index, selected, focused) -> {
                cell.setBackground(new Color(color.getRGB()));
                cell.setBorder(selected ? SELECTED_BORDER : SWATCH_BORDER);
                String value = color.getAlpha() == 255 ? String.format("#%06X", color.getRGB() & 0xFFFFFF)
                        : String.format("#%08X (ARGB)", color.getRGB());
                cell.setToolTipText(value);
                cell.getAccessibleContext().setAccessibleName(value);
                return cell;
            });
            swatches.addListSelectionListener(event -> {
                Color selected = swatches.getSelectedValue();
                if (!updatingSelection && !event.getValueIsAdjusting() && selected != null) {
                    if (selected.equals(getColorFromModel())) updateChooser();
                    else getColorSelectionModel().setSelectedColor(selected);
                }
            });
        }

        private void remember(Color color) {
            if (recentColors.contains(color)) return;
            recentColors.add(0, color);
            if (recentColors.size() > RECENT_COLUMNS * RECENT_ROWS) recentColors.remove(recentColors.size() - 1);
        }

        private static Color[] paletteColors() {
            Color[] colors = new Color[ROWS * (HUES + 1)];
            for (int row = 0; row < ROWS; row++) {
                int start = row * (HUES + 1);
                int gray = GRAYS[row];
                colors[start] = new Color(gray, gray, gray);
                // Clamp RGB channels to retain the color steps of Swing's default palette.
                int min = Math.max(0, (4 - row) * CHANNEL_STEP);
                int max = Math.min(255, (ROWS - row) * CHANNEL_STEP);
                for (int hue = 0; hue < HUES; hue++) {
                    Color base = Color.getHSBColor(0.5f + (float) hue / HUES, 1, 1);
                    colors[start + hue + 1] = new Color(clamp(base.getRed(), min, max),
                            clamp(base.getGreen(), min, max), clamp(base.getBlue(), min, max));
                }
            }
            // The darkest row ends with two shifted greens and a gray swatch in the default palette.
            int lastRow = (ROWS - 1) * (HUES + 1);
            colors[lastRow + 25] = new Color(0, CHANNEL_STEP, 0);
            colors[lastRow + 26] = new Color(0, CHANNEL_STEP, CHANNEL_STEP);
            colors[lastRow + HUES] = new Color(CHANNEL_STEP, CHANNEL_STEP, CHANNEL_STEP);
            return colors;
        }

        private static int clamp(int channel, int min, int max) {
            return Math.max(min, Math.min(channel, max));
        }
    }
}
