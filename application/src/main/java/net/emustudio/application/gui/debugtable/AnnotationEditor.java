/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugtable;

import com.formdev.flatlaf.util.UIScale;
import net.emustudio.application.annotations.AnnotationColors;
import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.ui.swing.SwingContent;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Window;

import javax.swing.*;
import java.awt.*;
import java.util.Objects;
import java.util.function.IntFunction;
import java.util.function.UnaryOperator;

/**
 * Asks the user for his annotations of the memory: range of addresses, text and color.
 */
public final class AnnotationEditor {
    private final GUI gui;
    private final AnnotationStore annotations;
    private final IntFunction<String> formatAddress;
    private final int addressSpaceSize;
    private final UnaryOperator<Color> colorPicker;

    /**
     * @param formatAddress    formats an address as the debugger does
     * @param addressSpaceSize number of addresses of the CPU
     */
    public AnnotationEditor(GUI gui, AnnotationStore annotations, IntFunction<String> formatAddress,
                            int addressSpaceSize) {
        this(gui, annotations, formatAddress, addressSpaceSize, AnnotationEditor::pickColor);
    }

    /**
     * @param colorPicker gets the current color; returns the new one, or null if the user cancelled it
     */
    AnnotationEditor(GUI gui, AnnotationStore annotations, IntFunction<String> formatAddress, int addressSpaceSize,
                     UnaryOperator<Color> colorPicker) {
        this.gui = Objects.requireNonNull(gui);
        this.annotations = Objects.requireNonNull(annotations);
        this.formatAddress = Objects.requireNonNull(formatAddress);
        this.addressSpaceSize = addressSpaceSize;
        this.colorPicker = Objects.requireNonNull(colorPicker);
    }

    private static Color pickColor(Color initial) {
        java.awt.Window active = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        return JColorChooser.showDialog(active, "Annotation color", initial);
    }

    /**
     * Asks for a new annotation, which can overlap others.
     *
     * @param location address offered at first
     */
    void add(int location) {
        new Editor("New annotation", null, location, location + 1, "").window.show();
    }

    /**
     * @param annotation annotation of the user
     */
    void edit(Annotation annotation) {
        new Editor(
                "Edit annotation", annotation, annotation.getStart(), annotation.getEnd(), annotation.getText()
        ).window.show();
    }

    private final class Editor {
        private final Annotation original; // null for a new annotation
        private final Window window;
        private final TextField from;
        private final TextField to;
        private final TextField text;
        private final JButton swatch = new JButton("Choose...");
        private final Button automatic;
        private final Label error;
        private Color color; // null for the automatic one

        private Editor(String title, Annotation original, int start, int end, String initialText) {
            this.original = original;
            this.color = (original == null) ? null : annotations.getColor(original).orElse(null);

            this.window = gui.dialog(title);
            this.from = window.textField("From:").length(12)
                    .text(formatAddress.apply(start))
                    .tooltip("First address; for example 0x100 or 256");
            this.to = window.textField("To:").length(12)
                    .text(formatAddress.apply(end - 1))
                    .tooltip("Last address; for example 0x1FF or 511");
            this.text = window.textField("Text:").length(30).text(initialText);
            Panel colorRow = window.row("Color:");
            swatch.setIcon(new Swatch());
            swatch.setToolTipText("Choose the color of annotated rows");
            swatch.getAccessibleContext().setAccessibleName("Choose color");
            swatch.addActionListener(e -> chooseColor());
            SwingContent.add(colorRow, swatch);
            this.automatic = colorRow.button("Automatic", () -> setColor(null))
                    .tooltip("Let emuStudio choose the color by the addresses");
            this.error = window.label("").wrap(50).style(Style.ERROR);
            Panel buttons = window.row();
            buttons.label("").grow();
            buttons.button("Save", this::save).primary();
            buttons.button("Cancel", window::close);

            from.onChange(value -> swatch.repaint());
            to.onChange(value -> swatch.repaint());
            setColor(color);
            SwingUtilities.invokeLater(text::focus); // when the window is already open
        }

        private void chooseColor() {
            Color chosen = colorPicker.apply(shownColor());
            if (chosen != null) {
                setColor(new Color(chosen.getRGB())); // rows have no transparency
            }
        }

        private void setColor(Color color) {
            this.color = color;
            automatic.enabled(color != null);
            swatch.repaint();
        }

        private Color shownColor() {
            if (color != null) {
                return color;
            }
            long start = parse(from);
            long end = parse(to) + 1;
            return AnnotationColors.automatic((int) start, (int) end);
        }

        private void save() {
            try {
                int start = address(from);
                int end = address(to) + 1;
                if (end <= start) {
                    throw new IllegalArgumentException("The first address must not be higher than the last one.");
                }
                Annotation changed = Annotation.ofUser(
                        start, end, Annotations.Kind.COMMENT, text.getText().trim()
                );
                if (original == null) {
                    annotations.add(changed, color);
                } else {
                    annotations.replace(original, changed, color);
                }
                window.close();
            } catch (IllegalArgumentException e) {
                error.text(e.getMessage());
            }
        }

        private int address(TextField field) {
            long address = parse(field);
            if (address < 0 || address >= addressSpaceSize) {
                field.focus();
                throw new IllegalArgumentException("Enter an address from " + formatAddress.apply(0) + " to "
                        + formatAddress.apply(addressSpaceSize - 1) + ".");
            }
            return (int) address;
        }

        /**
         * @return address, or -1 if it is not a number
         */
        private long parse(TextField field) {
            try {
                return Numbers.parseLong(field.getText().trim());
            } catch (NumberFormatException e) {
                return -1;
            }
        }

        private final class Swatch implements Icon {

            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                g.setColor(shownColor());
                g.fillRect(x, y, getIconWidth(), getIconHeight());
                g.setColor(UIManager.getColor("Component.borderColor"));
                g.drawRect(x, y, getIconWidth() - 1, getIconHeight() - 1);
            }

            @Override
            public int getIconWidth() {
                return UIScale.scale(28);
            }

            @Override
            public int getIconHeight() {
                return UIScale.scale(14);
            }
        }
    }
}
