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
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.*;

/**
 * Creates Swing views of widgets.
 */
final class Views {

    private Views() {
    }

    static SwingView<?> create(AbstractWidget<?> widget, FrameScheduler scheduler) {
        if (widget instanceof PanelWidget || widget instanceof SectionWidget) {
            return new ContainerView((AbstractContainer<?>) widget, scheduler);
        } else if (widget instanceof TabsWidget) {
            return new TabsView((TabsWidget) widget, scheduler);
        } else if (widget instanceof SplitWidget) {
            return new SplitView((SplitWidget) widget, scheduler);
        } else if (widget instanceof ToolbarWidget) {
            return new ToolbarView((ToolbarWidget) widget, scheduler);
        } else if (widget instanceof LabelWidget) {
            return new LabelView((LabelWidget) widget, scheduler);
        } else if (widget instanceof LampWidget) {
            return new LampView((LampWidget) widget, scheduler);
        } else if (widget instanceof ButtonWidget) {
            return new ButtonView((ButtonWidget) widget, scheduler);
        } else if (widget instanceof ToggleWidget) {
            return new ToggleView((ToggleWidget) widget, scheduler);
        } else if (widget instanceof ChoiceWidget) {
            return new ChoiceView((ChoiceWidget<?>) widget, scheduler);
        } else if (widget instanceof TextFieldWidget) {
            return new TextFieldView((TextFieldWidget) widget, scheduler);
        } else if (widget instanceof NumberFieldWidget) {
            return new NumberFieldView((NumberFieldWidget) widget, scheduler);
        } else if (widget instanceof SliderWidget) {
            return new SliderView((SliderWidget) widget, scheduler);
        } else if (widget instanceof ProgressWidget) {
            return new ProgressView((ProgressWidget) widget, scheduler);
        } else if (widget instanceof TextAreaWidget) {
            return new TextAreaView((TextAreaWidget) widget, scheduler);
        } else if (widget instanceof TableWidget) {
            return new TableView((TableWidget) widget, scheduler);
        } else if (widget instanceof ListBoxWidget) {
            return new ListBoxView((ListBoxWidget<?>) widget, scheduler);
        } else if (widget instanceof TextScreenWidget) {
            return new TextScreenView((TextScreenWidget) widget, scheduler);
        } else if (widget instanceof PixelScreenWidget) {
            return new PixelScreenView((PixelScreenWidget) widget, scheduler);
        }
        throw new IllegalArgumentException("Unknown widget " + widget.getClass().getName());
    }
}
