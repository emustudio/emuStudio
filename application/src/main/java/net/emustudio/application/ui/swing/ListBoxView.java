/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.ListBoxWidget;
import net.emustudio.emulib.ui.Style;

import javax.swing.*;
import javax.swing.border.Border;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

final class ListBoxView extends SwingView<ListBoxWidget<?>> {
    private static final Border PADDING = BorderFactory.createEmptyBorder(1, 4, 1, 4);
    private static final String OPEN = "emustudio.open";
    private static final int MAX_VISIBLE_ROWS = 8;
    private static final int EMPTY_VISIBLE_ROWS = 4;
    private static final int MAX_WIDTH = 60;

    private final JList<Object> list = new JList<>() {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true; // longer items are shortened
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            Dimension size = super.getPreferredScrollableViewportSize();
            size.width = Math.min(size.width, MAX_WIDTH * getFontMetrics(getFont()).charWidth('0'));
            return size;
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            String tooltip = super.getToolTipText(e);
            return (tooltip == null || tooltip.isEmpty()) ? textIfShortened(e.getPoint()) : tooltip;
        }
    };
    private final JScrollPane scroll = new JScrollPane(list);
    private List<?> items;
    private long selections = -1;

    @SuppressWarnings("unchecked")
    ListBoxView(ListBoxWidget<?> widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        ListBoxWidget<Object> listBox = (ListBoxWidget<Object>) widget;
        int count = widget.getItems().size();
        list.setVisibleRowCount((count == 0) ? EMPTY_VISIBLE_ROWS : Math.max(2, Math.min(count, MAX_VISIBLE_ROWS)));
        list.setCellRenderer(new ItemRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean selected,
                                                          boolean focused) {
                super.getListCellRendererComponent(l, listBox.format(value), index, selected, focused);
                setBorder(PADDING);
                Set<Style> style = listBox.getItemStyle(value);
                if (!style.isEmpty()) {
                    setFont(SwingStyles.font(getFont(), style));
                    if (!selected) {
                        setForeground(SwingStyles.foreground(getForeground(), style));
                    }
                }
                Parts.setTooltip(this, listBox.getItemTooltip(value));
                return this;
            }
        });
        list.addListSelectionListener(e -> {
            if (!isUpdating() && !e.getValueIsAdjusting()) {
                widget.userSelected(list.getSelectedIndices());
            }
        });
        list.setTransferHandler(new TransferHandler() {
            @Override
            public int getSourceActions(JComponent c) {
                return COPY;
            }

            @Override
            protected Transferable createTransferable(JComponent c) {
                return new StringSelection(
                        list.getSelectedValuesList().stream().map(listBox::format).collect(Collectors.joining("\n"))
                );
            }
        });
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int index = list.locationToIndex(e.getPoint());
                if (e.getClickCount() == (widget.isOpenOnClick() ? 1 : 2) && SwingUtilities.isLeftMouseButton(e) && index >= 0
                        && list.getCellBounds(index, index).contains(e.getPoint())) {
                    widget.userOpened(index);
                }
            }
        });
        list.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), OPEN);
        list.getActionMap().put(OPEN, new AbstractAction() {
            @Override
            public boolean isEnabled() {
                return widget.hasOpenAction(); // otherwise Enter presses the main button of the window
            }

            @Override
            public void actionPerformed(ActionEvent e) {
                int index = list.getSelectedIndex();
                if (index >= 0) {
                    widget.userOpened(index);
                }
            }
        });
    }

    @Override
    JComponent component() {
        return scroll;
    }

    @Override
    JComponent styled() {
        return list;
    }

    @Override
    JComponent focused() {
        return list;
    }

    @Override
    boolean fillsWidth() {
        return true;
    }

    @Override
    boolean fillsHeight() {
        return true;
    }

    private String textIfShortened(Point point) {
        int index = list.locationToIndex(point);
        Rectangle bounds = (index < 0) ? null : list.getCellBounds(index, index);
        if (bounds == null || !bounds.contains(point)) {
            return null;
        }
        Component item = list.getCellRenderer()
                .getListCellRendererComponent(list, list.getModel().getElementAt(index), index, false, false);
        return (item.getPreferredSize().width > bounds.width) ? Parts.text(((JLabel) item).getText()) : null;
    }

    @Override
    void update() {
        list.setSelectionMode(widget.isMultiSelect()
                ? ListSelectionModel.MULTIPLE_INTERVAL_SELECTION : ListSelectionModel.SINGLE_SELECTION);
        List<?> newItems = widget.getItems();
        boolean changed = !newItems.equals(items);
        if (changed) {
            items = newItems;
            list.setListData(newItems.toArray());
        }
        long newSelections = widget.getSelections();
        if (changed || newSelections != selections) {
            selections = newSelections;
            int[] indexes = widget.getSelectedIndexes().stream().mapToInt(Integer::intValue).toArray();
            list.setSelectedIndices(indexes);
            if (indexes.length > 0) {
                list.ensureIndexIsVisible(indexes[0]);
            }
        }
        list.repaint();
    }
}
