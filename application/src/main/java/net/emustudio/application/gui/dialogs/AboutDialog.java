/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import com.formdev.flatlaf.FlatClientProperties;
import net.emustudio.application.ui.swing.SwingContent;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Window;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import static net.emustudio.application.Resources.getCopyright;
import static net.emustudio.application.Resources.getVersion;

/**
 * Tells what emuStudio is, its version and license, and where it runs. The user can copy it to a bug report.
 */
public final class AboutDialog {
    private static final String PURPOSE = "Emulator of historic and abstract computers";
    private static final String PURPOSE_IN_DIVE = "It's emulators all the way down.";
    private static final String WARRANTY = "Free software under GNU GPL 3 or later, with absolutely no warranty.";
    private static final Map<String, String> LINKS = new LinkedHashMap<>();
    private static final String LINK_STYLE = "buttonType: borderless; foreground: $Component.linkColor; margin: 2,4,2,4;"
            + " minimumWidth: 0";
    private static final int LINK_MARGIN = 4;

    static {
        LINKS.put("Website", "https://www.emustudio.net/");
        LINKS.put("Documentation", "https://www.emustudio.net/documentation/user/");
        LINKS.put("Report a problem", "https://github.com/emustudio/emuStudio/issues");
        LINKS.put("License", "https://www.gnu.org/licenses/gpl-3.0.html");
    }

    private AboutDialog() {
    }

    /**
     * Shows the dialog and waits until the user closes it. It must run in the event dispatch thread.
     *
     * @param gui          makes the window
     * @param dialogs      shows an address which cannot be opened
     * @param computerName name of the open virtual computer
     */
    public static void show(GUI gui, Dialogs dialogs, String computerName) {
        Window window = gui.dialog("About emuStudio");
        SwingContent.add(window, createContent(dialogs, computerName)).grow();
        window.show();
    }

    /**
     * Returns the same information as the dialog shows, for places which cannot show the dialog.
     *
     * @param computerName name of the open virtual computer
     * @return text with several lines
     */
    public static String getText(String computerName) {
        return PURPOSE + "\n\n" + toText(details(computerName)) + "\n"
                + LINKS.entrySet().stream()
                .map(link -> link.getKey() + ": " + link.getValue())
                .collect(Collectors.joining("\n"))
                + "\n\n" + getCopyright() + "\n" + WARRANTY;
    }

    static JComponent createContent(Dialogs dialogs, String computerName) {
        JLabel name = styled(new JLabel("emuStudio"), "h1");
        JLabel purpose = new JLabel(PURPOSE);
        LogoView logo = new LogoView(() -> purpose.setText(PURPOSE_IN_DIVE));

        JPanel info = new JPanel(new GridBagLayout());
        info.add(name, row(0));
        info.add(purpose, row(2));
        info.add(createDetails(details(computerName)), row(16));
        info.add(createLinks(dialogs), row(12));
        info.add(styled(new JLabel(getCopyright()), "small"), row(12));
        info.add(styled(new JLabel(WARRANTY), "small"), row(2));

        JPanel content = new JPanel(new GridBagLayout());
        content.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 24));
        GridBagConstraints left = new GridBagConstraints();
        left.anchor = GridBagConstraints.FIRST_LINE_START;
        left.insets = new Insets(4, 0, 0, 24);
        content.add(logo, left);
        GridBagConstraints right = new GridBagConstraints();
        right.anchor = GridBagConstraints.FIRST_LINE_START;
        right.weightx = 1;
        right.weighty = 1;
        content.add(info, right);
        return content;
    }

    /**
     * @return names and values which the template of bug reports asks for
     */
    static Map<String, String> details(String computerName) {
        Map<String, String> details = new LinkedHashMap<>();
        details.put("Version", getVersion());
        details.put("Computer", computerName);
        details.put("Java", System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + ")");
        details.put("System", System.getProperty("os.name") + " " + System.getProperty("os.version")
                + " (" + System.getProperty("os.arch") + ")");
        return details;
    }

    static String toText(Map<String, String> details) {
        return details.entrySet().stream()
                .map(detail -> detail.getKey() + ": " + detail.getValue())
                .collect(Collectors.joining("\n", "emuStudio\n", "\n"));
    }

    private static JComponent createDetails(Map<String, String> details) {
        JPanel panel = new JPanel(new GridBagLayout());
        details.forEach((name, value) -> {
            GridBagConstraints left = new GridBagConstraints();
            left.gridx = 0;
            left.anchor = GridBagConstraints.LINE_START;
            left.insets = new Insets(0, 0, 4, 16);
            JLabel label = new JLabel(name);
            label.putClientProperty(FlatClientProperties.STYLE, "foreground: $Label.disabledForeground");
            panel.add(label, left);
            GridBagConstraints right = new GridBagConstraints();
            right.gridx = 1;
            right.weightx = 1;
            right.anchor = GridBagConstraints.LINE_START;
            right.insets = new Insets(0, 0, 4, 0);
            panel.add(new JLabel(value), right);
        });

        JButton copy = new JButton("Copy details");
        copy.setToolTipText("Copy the version and the system for a bug report");
        copy.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(toText(details)), null);
            copy.setPreferredSize(copy.getSize()); // the new text is shorter
            copy.setText("Copied");
        });
        GridBagConstraints button = new GridBagConstraints();
        button.gridx = 1;
        button.anchor = GridBagConstraints.LINE_START;
        button.insets = new Insets(4, 0, 0, 0);
        panel.add(copy, button);
        return panel;
    }

    private static JComponent createLinks(Dialogs dialogs) {
        JPanel links = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        links.setBorder(BorderFactory.createEmptyBorder(0, -LINK_MARGIN, 0, 0));
        LINKS.forEach((text, address) -> links.add(createLink(text, address, dialogs)));
        return links;
    }

    private static JButton createLink(String text, String address, Dialogs dialogs) {
        JButton link = new JButton(text);
        link.setToolTipText(address);
        link.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        link.putClientProperty(FlatClientProperties.STYLE, LINK_STYLE);
        link.addActionListener(e -> DialogParts.openWebPage(URI.create(address), text, dialogs));
        return link;
    }

    private static JLabel styled(JLabel label, String styleClass) {
        label.putClientProperty(FlatClientProperties.STYLE_CLASS, styleClass);
        return label;
    }

    private static GridBagConstraints row(int gap) {
        GridBagConstraints row = new GridBagConstraints();
        row.gridx = 0;
        row.weightx = 1;
        row.fill = GridBagConstraints.HORIZONTAL;
        row.insets = new Insets(gap, 0, 0, 0);
        return row;
    }
}
