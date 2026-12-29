/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import com.formdev.flatlaf.FlatClientProperties;
import net.emustudio.application.settings.ComputerConfig;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.Objects;

import static net.emustudio.application.gui.dialogs.DialogParts.addRow;

/**
 * Edits the description of a computer and the address of its documentation. The configuration is not changed until
 * {@link #save()}.
 */
final class ComputerPropertiesPanel extends JPanel {
    private static final int DESCRIPTION_ROWS = 6;

    private final ComputerConfig computer;
    private final JTextArea description = new JTextArea(DESCRIPTION_ROWS, 0);
    private final JTextField documentation = new JTextField();
    private final JTextArea problem = note("Enter a full address, e.g. https://www.emustudio.net/");

    ComputerPropertiesPanel(ComputerConfig computer) {
        this.computer = Objects.requireNonNull(computer);
        setLayout(new BoxLayout(this, BoxLayout.PAGE_AXIS));

        description.setText(computer.getDescription().orElse(""));
        description.setCaretPosition(0);
        description.setLineWrap(true);
        description.setWrapStyleWord(true);
        description.setToolTipText("Shown in the dialog for opening a virtual computer");
        // Tab goes to the next field
        description.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, null);
        description.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, null);

        documentation.setText(computer.getDocumentationAddress().orElse(""));
        documentation.setCaretPosition(0);
        documentation.setToolTipText("Web page opened by the button \"User documentation\"");
        documentation.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "https://");
        documentation.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                hideSolvedProblem();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                hideSolvedProblem();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
        documentation.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                checkInput();
            }
        });

        addRow(this, note("Select a plugin to edit its settings and connections."), 0);
        addRow(this, label("Description", description), 12);
        addRow(this, new JScrollPane(description), 5);
        addRow(this, label("Documentation URL", documentation), 12);
        addRow(this, documentation, 5);
        addRow(this, problem, 5);
        checkInput();
    }

    /**
     * Shows a problem of the input, if there is any.
     *
     * @return false if the input cannot be saved
     */
    boolean checkInput() {
        boolean correct = isInputCorrect();
        showProblem(!correct);
        return correct;
    }

    void focusDocumentation() {
        documentation.requestFocusInWindow();
    }

    void save() {
        computer.setDescription(description.getText());
        computer.setDocumentationAddress(documentation.getText());
    }

    private boolean isInputCorrect() {
        String address = documentation.getText().strip();
        return address.isEmpty() || ComputerConfig.parseWebAddress(address).isPresent();
    }

    private void hideSolvedProblem() {
        if (isInputCorrect()) {
            showProblem(false);
        }
    }

    private void showProblem(boolean show) {
        problem.setVisible(show);
        documentation.putClientProperty(FlatClientProperties.OUTLINE, show ? FlatClientProperties.OUTLINE_ERROR : null);
    }

    private static JTextArea note(String text) {
        JTextArea note = DialogParts.wrappedText(text);
        note.setBorder(BorderFactory.createEmptyBorder());
        return note;
    }

    private static JLabel label(String text, JComponent field) {
        JLabel label = new JLabel(text);
        label.setLabelFor(field);
        return label;
    }
}
