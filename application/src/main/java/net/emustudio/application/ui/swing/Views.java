/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.*;

/**
 * Creates Swing views of widgets.
 */
final class Views {

    private Views() {
    }

    /**
     * Creates a view of a widget in a picture.
     */
    static SwingView<?> createPart(AbstractWidget<?> widget, PicturePlace place, FrameScheduler scheduler) {
        if (widget instanceof ButtonWidget) {
            return new PictureButtonView((ButtonWidget) widget, place, scheduler);
        } else if (widget instanceof ToggleWidget) {
            return new PictureButtonView((ToggleWidget) widget, place, scheduler);
        } else if (widget instanceof SliderWidget) {
            return new PictureSliderView((SliderWidget) widget, place, scheduler);
        } else if (widget instanceof LampWidget) {
            return new PictureLampView((LampWidget) widget, place, scheduler);
        } else if (widget instanceof TextScreenWidget) {
            return new TextScreenView((TextScreenWidget) widget, place, scheduler);
        } else if (widget instanceof PixelScreenWidget) {
            return new PixelScreenView((PixelScreenWidget) widget, place, scheduler);
        }
        throw new IllegalArgumentException("A picture cannot contain " + widget.getClass().getName());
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
        } else if (widget instanceof ImageWidget) {
            return new ImageView((ImageWidget) widget, scheduler);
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
        } else if (widget instanceof ComboFieldWidget) {
            return new ComboFieldView((ComboFieldWidget) widget, scheduler);
        } else if (widget instanceof NumberFieldWidget) {
            return new NumberFieldView((NumberFieldWidget) widget, scheduler);
        } else if (widget instanceof SliderWidget) {
            SliderWidget slider = (SliderWidget) widget;
            return slider.isInToolbar() ? new PopupSliderView(slider, scheduler) : new SliderView(slider, scheduler);
        } else if (widget instanceof ProgressWidget) {
            return new ProgressView((ProgressWidget) widget, scheduler);
        } else if (widget instanceof TextAreaWidget) {
            return new TextAreaView((TextAreaWidget) widget, scheduler);
        } else if (widget instanceof TableWidget) {
            return new TableView((TableWidget) widget, scheduler);
        } else if (widget instanceof ListBoxWidget) {
            return new ListBoxView((ListBoxWidget<?>) widget, scheduler);
        } else if (widget instanceof TextScreenWidget) {
            return new TextScreenView((TextScreenWidget) widget, null, scheduler);
        } else if (widget instanceof PixelScreenWidget) {
            return new PixelScreenView((PixelScreenWidget) widget, null, scheduler);
        } else if (widget instanceof ComponentWidget) {
            return new ComponentView((ComponentWidget) widget, scheduler);
        }
        throw new IllegalArgumentException("Unknown widget " + widget.getClass().getName());
    }
}
