/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.application.gui.NumberSpinner;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Dialogs;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextAreaEditorKit;
import org.fife.ui.rsyntaxtextarea.SyntaxScheme;
import org.fife.ui.rsyntaxtextarea.TextEditorPane;
import org.fife.ui.rsyntaxtextarea.Token;
import org.fife.ui.rtextarea.RTextArea;
import org.fife.ui.rtextarea.RTextAreaEditorKit;

import javax.swing.*;
import javax.swing.colorchooser.AbstractColorChooserPanel;
import javax.swing.text.BadLocationException;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.*;
import java.util.List;

/**
 * Commands of one source editor, which work with every compiler: they know kinds of tokens, not keywords.
 */
final class EditorCommands {
    private static final String COLUMN_SELECTION_MODE = "Column Selection Mode";
    private static final String TOGGLE_COMMENT = "Toggle comment";
    private static final String GO_TO_LINE = "Go to line...";

    private final TextEditorPane pane;
    private final Dialogs dialogs;
    private final MultipleSelection selections;
    private final Map<String, Action> actions = new LinkedHashMap<>();
    private final Map<String, JDialog> settingsDialogs = new HashMap<>();
    private EditorState state = new EditorState(null);

    EditorCommands(TextEditorPane pane, Dialogs dialogs) {
        this.pane = pane;
        this.dialogs = dialogs;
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
        add(GO_TO_LINE, mac ? KeyEvent.VK_L : KeyEvent.VK_G, shortcut, this::goTo);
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
        JMenuItem toggleComment = new JMenuItem(actions.get(TOGGLE_COMMENT));
        JCheckBoxMenuItem columnSelection = new JCheckBoxMenuItem(actions.get(COLUMN_SELECTION_MODE));
        JMenuItem goTo = new JMenuItem(actions.get(GO_TO_LINE));
        JMenuItem indentation = new JMenuItem(actions.get("Indentation..."));
        JMenuItem tokenColors = new JMenuItem(actions.get("Token colors..."));
        JCheckBoxMenuItem softWrap = new JCheckBoxMenuItem("Soft wrap", pane.getLineWrap());
        softWrap.addActionListener(e -> {
            boolean enabled = softWrap.isSelected();
            pane.setLineWrap(enabled);
            state.setFlag("Wrap", enabled);
        });
        return List.of(toggleComment, columnSelection, goTo, indentation, tokenColors, softWrap);
    }

    private void add(String name, int key, int modifiers, Runnable runnable) {
        Action action = new AbstractAction(name) {
            @Override
            public void actionPerformed(ActionEvent e) {
                try {
                    runnable.run();
                } catch (IllegalArgumentException | UnsupportedOperationException ex) {
                    dialogs.showError(ex.getMessage(), name);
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

    private void goTo() {
        dialogs.readString("Line[:column], both from 1", GO_TO_LINE, "").ifPresent(this::goTo);
    }

    private void goTo(String value) {
        try {
            String[] parts = value.trim().split(":", -1);
            int line = Numbers.parseInt(parts[0].trim()) - 1;
            int column = parts.length > 1 ? Numbers.parseInt(parts[1].trim()) - 1 : 0;
            if (parts.length <= 2 && line >= 0 && line < pane.getLineCount() && column >= 0) {
                int start = pane.getLineStartOffset(line);
                String text = pane.getText(start, pane.getLineEndOffset(line) - start).replaceFirst("\\R$", "");
                pane.setCaretPosition(start + REditor.charOffset(text, column));
                pane.requestFocusInWindow();
                return;
            }
        } catch (BadLocationException | NumberFormatException ignored) {
            // the message below explains what to enter
        }
        dialogs.showError("Enter a line from 1 to " + pane.getLineCount() + ", optionally with a column, e.g. 12:5", GO_TO_LINE);
    }

    private void indentationSettings() {
        NumberSpinner size = new NumberSpinner(pane.getTabSize(), 1, 16);
        JCheckBox spaces = new JCheckBox("Insert spaces", pane.getTabsEmulated());
        showSettings("Indentation", new Object[]{"Tab size", size, spaces}, JOptionPane.QUESTION_MESSAGE, () -> {
            pane.setTabSize(size.getNumber());
            pane.setTabsEmulated(spaces.isSelected());
            state.setNumber("TabSize", pane.getTabSize());
            state.setFlag("Spaces", spaces.isSelected());
        });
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
        JDialog open = settingsDialogs.get(title);
        if (open != null && open.isDisplayable()) {
            open.setVisible(true);
            open.toFront();
            return;
        }
        JOptionPane options = new JOptionPane(content, messageType, JOptionPane.OK_CANCEL_OPTION);
        JDialog dialog = options.createDialog(SwingUtilities.getWindowAncestor(pane), title);
        dialog.setModalityType(Dialog.ModalityType.MODELESS);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setResizable(true);
        options.addPropertyChangeListener(JOptionPane.VALUE_PROPERTY, event -> {
            Object value = event.getNewValue();
            if (value == JOptionPane.UNINITIALIZED_VALUE) return;
            dialog.dispose();
            if (Integer.valueOf(JOptionPane.OK_OPTION).equals(value)) apply.run();
        });
        settingsDialogs.put(title, dialog);
        dialog.setVisible(true);
    }

    void closeSettings() {
        settingsDialogs.values().forEach(JDialog::dispose);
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
            if (type == Token.COMMENT_EOL) {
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

    private enum TokenColor {
        RESERVED("Reserved", "Reserved words", Token.RESERVED_WORD),
        IDENTIFIER("Identifier", "Identifiers", Token.IDENTIFIER),
        LABEL("Label", "Labels / definitions", Token.ANNOTATION),
        PREPROCESSOR("Preprocessor", "Directives / blocks", Token.PREPROCESSOR),
        COMMENT("Comment", "Comments", Token.COMMENT_EOL),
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
}
