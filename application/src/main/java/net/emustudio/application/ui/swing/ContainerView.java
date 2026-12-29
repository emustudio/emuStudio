/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.AbstractContainer;
import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.application.ui.LabelWidget;
import net.emustudio.application.ui.PanelWidget;
import net.emustudio.application.ui.SectionWidget;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A panel, a section or the content of a window.
 * <p>
 * The components are laid out by {@link GridBagLayout}. Labels of controls have their own grid column, so controls
 * below each other start at the same place. Only tiles are laid out by {@link TilesLayout}, which makes them equally large.
 */
class ContainerView extends SwingView<AbstractContainer<?>> {
    static final int GAP = 6;
    private static final int LABEL_GAP = 8;
    private static final int EXPLANATION_GAP = 2;
    private static final int TILE_GAP = 4;

    private final ContentLayout layout = new ContentLayout();
    private final GridLayout tiles;
    private final JPanel panel;
    private final JComponent filler = new JPanel();
    private final PanelWidget.Layout kind;
    private final int columns;
    private final JScrollPane scroll;
    private final JLabel label;
    private List<SwingView<?>> children = List.of();
    private Color shownText;

    ContainerView(AbstractContainer<?> container, FrameScheduler scheduler) {
        super(container, scheduler);
        if (container instanceof PanelWidget) {
            PanelWidget panelWidget = (PanelWidget) container;
            this.kind = panelWidget.getLayout();
            this.columns = panelWidget.getColumns();
            this.label = panelWidget.getLabel().isEmpty() ? null : new JLabel(Parts.text(panelWidget.getLabel()));
        } else {
            this.kind = PanelWidget.Layout.COLUMN;
            this.columns = 1;
            this.label = null;
        }
        this.tiles = (kind == PanelWidget.Layout.TILES) ? new TilesLayout(columns, TILE_GAP) : null;
        this.panel = new ContentPanel((tiles != null) ? tiles : layout);
        this.scroll = (kind == PanelWidget.Layout.SCROLL) ? new JScrollPane(panel) : null;
        if (scroll != null) {
            panel.setBorder(BorderFactory.createEmptyBorder(GAP, GAP, GAP, GAP));
            scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        }
        filler.setOpaque(false);
        filler.setPreferredSize(new Dimension(0, 0));
        filler.setMinimumSize(new Dimension(0, 0));
        if (container instanceof SectionWidget) {
            panel.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createTitledBorder(""), BorderFactory.createEmptyBorder(2, GAP, GAP, GAP)
            ));
        }
        panel.setOpaque(false);
    }

    @Override
    JComponent component() {
        return (scroll != null) ? scroll : panel;
    }

    @Override
    JLabel label() {
        return label;
    }

    @Override
    boolean fillsWidth() {
        return true;
    }

    @Override
    boolean fillsHeight() {
        return true;
    }

    /**
     * @return views of the widgets inside, in their order
     */
    List<SwingView<?>> getChildren() {
        return children;
    }

    @Override
    void update() {
        if (widget instanceof SectionWidget) {
            TitledBorder border = (TitledBorder) ((javax.swing.border.CompoundBorder) panel.getBorder()).getOutsideBorder();
            String title = ((SectionWidget) widget).getTitle();
            if (!title.equals(border.getTitle())) {
                border.setTitle(title);
                panel.repaint();
            }
        }
        if (widget instanceof PanelWidget) {
            showLook((PanelWidget) widget);
        }
        Color text = Parts.panelText(widget);
        boolean textChanged = !Objects.equals(text, shownText);
        shownText = text;
        if (reconcile()) {
            panel.revalidate();
            panel.repaint();
        }
        if (textChanged) {
            children.forEach(SwingView::refresh);
        }
    }

    private void showLook(PanelWidget panelWidget) {
        PanelWidget.Colors colors = panelWidget.getColors();
        if (colors != null) {
            panel.setOpaque(true);
            panel.setBackground(new Color(colors.background));
        }
        int margin = panelWidget.getMargin();
        if (margin > 0) {
            panel.setBorder(BorderFactory.createEmptyBorder(margin, margin, margin, margin));
        }
        if (tiles != null) {
            tiles.setHgap(gap(TILE_GAP));
            tiles.setVgap(gap(TILE_GAP));
        }
    }

    private int gap(int usual) {
        return (widget instanceof PanelWidget) ? ((PanelWidget) widget).getGap().orElse(usual) : usual;
    }

    @Override
    void enabledChanged() {
        children.forEach(SwingView::refresh);
    }

    @Override
    void dispose() {
        super.dispose();
        children.forEach(SwingView::dispose);
    }

    /**
     * Creates views of new widgets, disposes views of removed widgets and sets the place of each component.
     *
     * @return true if the layout could change
     */
    private boolean reconcile() {
        Map<AbstractWidget<?>, SwingView<?>> old = new IdentityHashMap<>();
        for (SwingView<?> view : children) {
            old.put(view.widget, view);
        }
        List<SwingView<?>> current = new ArrayList<>();
        List<SwingView<?>> created = new ArrayList<>();
        for (AbstractWidget<?> child : widget.getChildren()) {
            SwingView<?> view = old.remove(child);
            if (view == null) {
                view = Views.create(child, scheduler);
                created.add(view);
            }
            current.add(view);
        }
        for (SwingView<?> removed : old.values()) {
            if (tiles != null) {
                panel.remove(tile(removed));
            } else {
                panel.remove(removed.component());
                if (removed.label() != null) {
                    panel.remove(removed.label());
                }
            }
            removed.dispose();
        }
        children = List.copyOf(current);
        for (SwingView<?> view : created) {
            view.start(this);
        }
        place();
        return true;
    }

    private void placeTiles() {
        int index = 0;
        for (SwingView<?> view : children) {
            Component tile = tile(view);
            if (!view.widget.isVisible()) {
                panel.remove(tile);
                continue;
            }
            if (index >= panel.getComponentCount() || panel.getComponent(index) != tile) {
                panel.add(tile, index);
            }
            index++;
        }
    }

    /**
     * @return component of the view; if it has a label, a panel with both of them
     */
    private Component tile(SwingView<?> view) {
        if (view.label() == null) {
            return view.component();
        }
        Container parent = view.component().getParent();
        if (parent != null) {
            return parent;
        }
        JPanel tile = new JPanel(new BorderLayout(LABEL_GAP, 0));
        tile.setOpaque(false);
        tile.add(view.label(), BorderLayout.LINE_START);
        tile.add(view.component());
        return tile;
    }

    private void place() {
        if (tiles != null) {
            placeTiles();
            return;
        }
        boolean grows = false;
        boolean onlyPicturesGrow = children.stream()
                .filter(view -> view.widget.isGrow()).allMatch(SwingView::isScaledPicture);
        int row = 0;
        int column = 0;
        int index = 0;
        SwingView<?> previous = null;
        for (SwingView<?> view : children) {
            boolean grow = view.widget.isGrow();
            grows |= grow && view.widget.isVisible();
            int x;
            int y;
            switch (kind) {
                case ROW:
                    x = column;
                    y = 0;
                    break;
                case GRID:
                    x = (index % columns) * 2;
                    y = index / columns;
                    break;
                default:
                    x = 0;
                    y = row;
                    break;
            }
            int controlX = x;
            if (view.label() != null) {
                GridBagConstraints c = constraints(x, y);
                c.insets = new Insets(top(y), 0, 0, LABEL_GAP);
                c.anchor = (kind == PanelWidget.Layout.ROW || !grow)
                        ? GridBagConstraints.LINE_START : GridBagConstraints.FIRST_LINE_START;
                put(view.label(), c);
                controlX = x + 1;
            }
            GridBagConstraints c = constraints(controlX, y);
            c.insets = new Insets(top(y), 0, 0, rightGap(index, controlX));
            if (view.label() == null && kind != PanelWidget.Layout.ROW) {
                c.gridwidth = 2;
            }
            if (previous != null && isExplanation(view)) {
                c.insets.top = EXPLANATION_GAP;
                c.insets.left = previous.textIndent();
            }
            c.anchor = GridBagConstraints.LINE_START;
            switch (kind) {
                case ROW:
                    c.weightx = grow ? 1 : 0;
                    c.weighty = 1;
                    c.fill = grow ? GridBagConstraints.BOTH
                            : (view.fillsHeight() ? GridBagConstraints.VERTICAL : GridBagConstraints.NONE);
                    break;
                default:
                    c.weightx = 1;
                    c.weighty = grow ? 1 : 0;
                    if (grow && onlyPicturesGrow) {
                        // Pictures are scaled equally, so those with the same width keep it
                        c.weighty = view.component().getPreferredSize().height;
                    }
                    c.fill = grow ? GridBagConstraints.BOTH
                            : (view.fillsWidth() ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE);
                    break;
            }
            put(view.component(), c);
            column = controlX + 1;
            row++;
            index++;
            previous = view;
        }

        GridBagConstraints c;
        if (kind == PanelWidget.Layout.ROW) {
            c = constraints(column, 0);
            c.weightx = grows ? 0 : 1;
        } else {
            int rows = (kind == PanelWidget.Layout.GRID) ? (index + columns - 1) / columns : row;
            c = constraints(0, rows);
            c.weighty = grows ? 0 : 1;
        }
        put(filler, c);
    }

    private boolean isExplanation(SwingView<?> view) {
        boolean below = kind == PanelWidget.Layout.COLUMN || kind == PanelWidget.Layout.SCROLL;
        return below && view.widget instanceof LabelWidget && ((LabelWidget) view.widget).isExplanation();
    }

    private int top(int y) {
        boolean below = kind != PanelWidget.Layout.ROW && kind != PanelWidget.Layout.STACK && y > 0;
        return below ? gap(GAP) : 0;
    }

    private int rightGap(int index, int x) {
        switch (kind) {
            case ROW:
                return (index == children.size() - 1) ? 0 : gap(GAP);
            case GRID:
                return (x / 2 == columns - 1) ? 0 : gap(3 * GAP);
            default:
                return 0;
        }
    }

    private void put(Component component, GridBagConstraints c) {
        if (component.getParent() == panel) {
            layout.setConstraints(component, c);
        } else {
            panel.add(component, c);
        }
    }

    /**
     * In a scroll pane the panel is as wide as the pane, and at least as high.
     */
    private static final class ContentPanel extends JPanel implements Scrollable {
        private static final int VISIBLE_LINES = 24;

        ContentPanel(LayoutManager layout) {
            super(layout);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            Dimension size = getPreferredSize();
            return new Dimension(size.width, Math.min(size.height, VISIBLE_LINES * lineHeight()));
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
            return lineHeight();
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return Math.max(lineHeight(), visible.height - lineHeight());
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return getParent().getHeight() > getPreferredSize().height;
        }

        private int lineHeight() {
            return getFontMetrics(getFont()).getHeight();
        }
    }

    /**
     * If there is not enough room, growing components get smaller first and the others keep their size. The original
     * layout would shrink all components to their minimum, which is almost nothing for scrolled lists.
     */
    private final class ContentLayout extends GridBagLayout {
        private boolean arranging;

        @Override
        protected void arrangeGrid(Container parent) {
            arranging = true;
            try {
                super.arrangeGrid(parent);
            } finally {
                arranging = false;
            }
        }

        @Override
        protected GridBagLayoutInfo getLayoutInfo(Container parent, int sizeFlag) {
            return super.getLayoutInfo(parent, arranging ? PREFERREDSIZE : sizeFlag);
        }

        @Override
        public Dimension preferredLayoutSize(Container parent) {
            Dimension size = super.preferredLayoutSize(parent);
            if (kind == PanelWidget.Layout.STACK) {
                for (SwingView<?> view : children) {
                    Dimension child = view.component().getPreferredSize();
                    size.width = Math.max(size.width, child.width);
                    size.height = Math.max(size.height, child.height);
                }
            }
            return size;
        }
    }

    /**
     * Tiles fill the whole panel. The original layout would leave the pixels which cannot be divided equally at the
     * edges, so tiles in panels below each other would not be aligned.
     */
    private static final class TilesLayout extends GridLayout {

        TilesLayout(int columns, int gap) {
            super(0, columns, gap, gap);
        }

        @Override
        public void layoutContainer(Container parent) {
            int count = parent.getComponentCount();
            if (count == 0) {
                return;
            }
            Insets insets = parent.getInsets();
            int columns = getColumns();
            int rows = (count + columns - 1) / columns;
            int width = parent.getWidth() - insets.left - insets.right + getHgap();
            int height = parent.getHeight() - insets.top - insets.bottom + getVgap();
            for (int i = 0; i < count; i++) {
                int column = i % columns;
                int row = i / columns;
                int x = column * width / columns;
                int y = row * height / rows;
                parent.getComponent(i).setBounds(
                        insets.left + x, insets.top + y,
                        Math.max(0, (column + 1) * width / columns - x - getHgap()),
                        Math.max(0, (row + 1) * height / rows - y - getVgap())
                );
            }
        }
    }

    private static GridBagConstraints constraints(int x, int y) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = x;
        c.gridy = y;
        return c;
    }
}
