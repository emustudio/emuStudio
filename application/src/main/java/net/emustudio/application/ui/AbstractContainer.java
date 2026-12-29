/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.*;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import javax.swing.JComponent;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A widget which holds other widgets.
 *
 * @param <C> type of the container
 */
@ThreadSafe
public abstract class AbstractContainer<C extends Container<C>> extends AbstractWidget<C> implements Container<C> {
    @GuardedBy("this")
    private final List<AbstractWidget<?>> children = new ArrayList<>();

    protected AbstractContainer(AbstractWidget<?> parent) {
        super(parent);
    }

    /**
     * Returns the widgets inside.
     *
     * @return copy of the widgets, in order
     */
    public synchronized List<AbstractWidget<?>> getChildren() {
        return List.copyOf(children);
    }

    @Override
    public Panel row() {
        return row("");
    }

    @Override
    public Panel row(String label) {
        return add(new PanelWidget(this, PanelWidget.Layout.ROW, 1, label));
    }

    @Override
    public Panel column() {
        return add(new PanelWidget(this, PanelWidget.Layout.COLUMN, 1));
    }

    @Override
    public Panel grid(int columns) {
        return add(new PanelWidget(this, PanelWidget.Layout.GRID, requireColumns(columns)));
    }

    @Override
    public Panel tiles(int columns) {
        return add(new PanelWidget(this, PanelWidget.Layout.TILES, requireColumns(columns)));
    }

    private static int requireColumns(int columns) {
        if (columns < 1) {
            throw new IllegalArgumentException("A grid needs at least 1 column");
        }
        return columns;
    }

    @Override
    public Panel scroll() {
        return add(new PanelWidget(this, PanelWidget.Layout.SCROLL, 1));
    }

    @Override
    public Panel stack() {
        return add(new PanelWidget(this, PanelWidget.Layout.STACK, 1));
    }

    @Override
    public Section section(String title) {
        return add(new SectionWidget(this, title));
    }

    @Override
    public Tabs tabs() {
        return add(new TabsWidget(this));
    }

    @Override
    public Split splitRow() {
        return add(new SplitWidget(this, true));
    }

    @Override
    public Split splitColumn() {
        return add(new SplitWidget(this, false));
    }

    @Override
    public Toolbar toolbar() {
        return add(new ToolbarWidget(this));
    }

    @Override
    public Label label(String text) {
        return add(new LabelWidget(this, text));
    }

    @Override
    public Image image(URL image) {
        return add(new ImageWidget(this, image));
    }

    @Override
    public Lamp lamp(String label) {
        return add(new LampWidget(this, label));
    }

    @Override
    public Button button(String text, Runnable action) {
        return add(new ButtonWidget(this, text, action));
    }

    @Override
    public Toggle toggle(String text) {
        return add(new ToggleWidget(this, text, false));
    }

    @Override
    public Toggle toggleButton(String text) {
        return add(new ToggleWidget(this, ToggleWidget.requireText(text), true));
    }

    @Override
    public <T> Choice<T> choice(String label, List<T> items) {
        return add(new ChoiceWidget<>(this, label, items));
    }

    @Override
    public TextField textField(String label) {
        return add(new TextFieldWidget(this, label));
    }

    @Override
    public ComboField comboField(String label, List<String> items) {
        return add(new ComboFieldWidget(this, label, items));
    }

    @Override
    public NumberField numberField(String label, long min, long max) {
        return add(new NumberFieldWidget(this, label, min, max));
    }

    @Override
    public Slider slider(String label, int min, int max) {
        return add(new SliderWidget(this, label, min, max));
    }

    @Override
    public Progress progress(String label) {
        return add(new ProgressWidget(this, label));
    }

    @Override
    public TextArea textArea() {
        return add(new TextAreaWidget(this));
    }

    @Override
    public Table table(TableModel model) {
        return add(new TableWidget(this, model));
    }

    @Override
    public <T> ListBox<T> listBox(List<T> items) {
        return add(new ListBoxWidget<>(this, items));
    }

    @Override
    public TextScreen textScreen(int columns, int rows) {
        return add(new TextScreenWidget(this, columns, rows));
    }

    @Override
    public PixelScreen pixelScreen(int width, int height) {
        return add(new PixelScreenWidget(this, width, height));
    }

    /**
     * Adds an editor of a source code. It is only for emuStudio itself, when it runs in a terminal.
     *
     * @return new widget
     */
    public EditorWidget editor() {
        return add(new EditorWidget(this));
    }

    /**
     * Adds a Swing component. It is only for emuStudio itself; plugins cannot use it.
     *
     * @param component component
     * @return new widget
     * @throws UnsupportedOperationException if emuStudio runs without a graphical interface
     */
    public ComponentWidget component(JComponent component) {
        if (!getWindow().getDisplay().canShowComponents()) {
            throw new UnsupportedOperationException("A Swing component needs a graphical interface");
        }
        return add(new ComponentWidget(this, component));
    }

    @Override
    public void clear() {
        synchronized (this) {
            children.clear();
        }
        changed();
    }

    private <T extends AbstractWidget<?>> T add(T child) {
        Objects.requireNonNull(child);
        synchronized (this) {
            children.add(child);
        }
        changed();
        return child;
    }
}
