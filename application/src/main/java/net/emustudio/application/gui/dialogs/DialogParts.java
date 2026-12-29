/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.gui.GuiUtils;
import net.emustudio.application.gui.schema.SchemaPreviewPanel;
import net.emustudio.application.ui.swing.SwingIcons;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.ui.Dialogs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseWheelEvent;
import java.io.IOException;
import java.net.URI;
import java.util.Locale;
import java.util.concurrent.ExecutionException;

/**
 * Swing components which dialogs with a schema have in common.
 */
final class DialogParts {
    private static final Logger LOGGER = LoggerFactory.getLogger(DialogParts.class);
    private static final int FIT_BUTTON_GAP = 8;

    private DialogParts() {
    }

    static JLabel heading(String text) {
        JLabel label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD, label.getFont().getSize2D() + 2));
        return label;
    }

    /**
     * @return text which wraps to the width of its parent
     */
    static JTextArea wrappedText(String text) {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setFocusable(false);
        area.setOpaque(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(UIManager.getFont("Label.font"));
        return area;
    }

    /**
     * Adds a component as wide as the panel.
     *
     * @param panel     panel with vertical {@link BoxLayout}
     * @param component component
     * @param gap       space above the component
     */
    static void addRow(JPanel panel, JComponent component, int gap) {
        JPanel row = new JPanel(new BorderLayout());
        row.setBorder(BorderFactory.createEmptyBorder(gap, 0, 0, 0));
        row.add(component, BorderLayout.CENTER);
        panel.add(row);
    }

    static JScrollPane borderlessScroll(JComponent content, int unitIncrement) {
        JScrollPane scroll = new JScrollPane(content);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getHorizontalScrollBar().setUnitIncrement(unitIncrement);
        scroll.getVerticalScrollBar().setUnitIncrement(unitIncrement);
        return scroll;
    }

    /**
     * @return scrollable schema, which Ctrl and the mouse wheel zoom, with a button for showing all of it
     */
    static JComponent schemaView(SchemaPreviewPanel schema) {
        JScrollPane scroll = new JScrollPane(schema) {
            @Override
            protected void processMouseWheelEvent(MouseWheelEvent e) {
                if (e.isControlDown() || e.isMetaDown()) {
                    schema.zoom(-e.getPreciseWheelRotation(), SwingUtilities.convertPoint(this, e.getPoint(), schema));
                    e.consume();
                } else {
                    super.processMouseWheelEvent(e);
                }
            }
        };
        scroll.setBorder(BorderFactory.createEmptyBorder());
        // moving of already painted pixels would move also the button
        scroll.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);

        JButton fit = iconButton("zoom-fit", "Fit the computer schema (Ctrl+0). Zoom with Ctrl+mouse wheel.");
        fit.getAccessibleContext().setAccessibleName("Fit the computer schema");
        fit.putClientProperty("JButton.squareSize", true);
        fit.addActionListener(e -> schema.fit());

        JPanel view = new JPanel(null) {
            @Override
            public void doLayout() {
                scroll.setBounds(0, 0, getWidth(), getHeight());
                scroll.validate();
                Rectangle visible = scroll.getViewport().getBounds();
                Dimension size = fit.getPreferredSize();
                // schemas rarely have something in this corner
                fit.setBounds(visible.x + FIT_BUTTON_GAP,
                        visible.y + visible.height - size.height - FIT_BUTTON_GAP, size.width, size.height);
            }

            @Override
            public Dimension getPreferredSize() {
                return isPreferredSizeSet() ? super.getPreferredSize() : scroll.getPreferredSize();
            }

            @Override
            public boolean isOptimizedDrawingEnabled() {
                return false; // the button is over the schema
            }
        };
        scroll.getViewport().addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                view.revalidate(); // scroll bars appeared or disappeared
            }
        });
        view.add(fit);
        view.add(scroll);
        return view;
    }

    /**
     * @param orientation constant from {@link SwingConstants}
     */
    static JToolBar toolbar(int orientation) {
        JToolBar toolbar = new JToolBar(orientation);
        toolbar.setFloatable(false);
        toolbar.setOpaque(false);
        toolbar.setBorder(BorderFactory.createEmptyBorder());
        return toolbar;
    }

    /**
     * @param icon name of the picture without extension
     * @param text what the button does
     */
    static JButton iconButton(String icon, String text) {
        return describe(new JButton(), icon, text);
    }

    /**
     * @param icon name of the picture without extension
     * @param text what the button turns on
     */
    static JToggleButton iconToggle(String icon, String text) {
        return describe(new JToggleButton(), icon, text);
    }

    private static <T extends AbstractButton> T describe(T button, String icon, String text) {
        button.setIcon(SwingIcons.load(GuiUtils.icon(icon + ".svg")));
        button.setToolTipText(text);
        button.getAccessibleContext().setAccessibleName(text);
        return button;
    }

    static void openDocumentation(URI url, Dialogs dialogs) {
        openWebPage(url, "User documentation", dialogs);
    }

    /**
     * Opens a web page in the browser. If that is not possible, shows its address.
     *
     * @param title what is on the page
     */
    static void openWebPage(URI url, String title, Dialogs dialogs) {
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws IOException {
                Desktop.getDesktop().browse(url);
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                } catch (ExecutionException e) {
                    LOGGER.warn("Could not open {}", url, e.getCause());
                    dialogs.showInfo("Open this address in a web browser:\n" + url, title);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    static Color separatorColor() {
        return UIManager.getColor("Separator.foreground");
    }

    static String nameOf(PluginDescriptor.Category category) {
        String name = category.name();
        return category == PluginDescriptor.Category.CPU
                ? name : name.charAt(0) + name.substring(1).toLowerCase(Locale.ROOT);
    }

    static String nameOf(PluginDescriptor.Type type) {
        switch (type) {
            case COMPILER:
                return "Compiler";
            case CPU:
                return "CPU";
            case MEMORY:
                return "Memory";
            default:
                return "Device";
        }
    }
}
