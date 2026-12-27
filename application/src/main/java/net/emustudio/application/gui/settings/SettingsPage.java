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
package net.emustudio.application.gui.settings;

import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.PluginSetting;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Settings of one plugin. Each declared setting has a control; invalid input is explained under it.
 * <p>
 * The page shows the stored value, or the declared default if there is none. Saving writes the values of all
 * settings, so the defaults are stored too. An empty control removes the value.
 */
final class SettingsPage extends JPanel implements Scrollable {
    private static final Color ERROR_COLOR = new Color(0xb00020);

    private final PluginSettings settings;
    private final Map<String, PluginSetting> declared = new LinkedHashMap<>();
    private final Map<String, SettingField> fields = new LinkedHashMap<>();
    private final Map<String, JLabel> errors = new LinkedHashMap<>();
    private final List<Runnable> validityListeners = new ArrayList<>();

    SettingsPage(PluginDescriptor descriptor, PluginSettings settings) {
        super(new GridBagLayout());
        this.settings = Objects.requireNonNull(settings);
        setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        int row = 0;
        Optional<String> description = descriptor.getDescription();
        if (description.isPresent()) {
            JLabel label = new JLabel(description.get());
            label.setForeground(hintColor());
            add(label, constraints(0, row++, 2, 0, 0, 0, 10));
        }
        for (PluginSetting setting : descriptor.getSettings()) {
            SettingField field = SettingField.create(setting);
            field.setValue(storedOrDefault(setting));

            JLabel label = new JLabel(setting.getLabel() + ":");
            label.setLabelFor(field.getComponent());
            JLabel error = new JLabel(" ");
            error.setForeground(ERROR_COLOR);
            error.setFont(error.getFont().deriveFont(error.getFont().getSize2D() - 1));

            boolean list = setting.getType() == PluginSetting.Type.LIST;
            GridBagConstraints labelConstraints = constraints(0, row, 1, 0, 0, 10, 0);
            labelConstraints.fill = GridBagConstraints.NONE;
            labelConstraints.anchor = list ? GridBagConstraints.FIRST_LINE_END : GridBagConstraints.LINE_END;
            add(label, labelConstraints);
            add(field.getComponent(), constraints(1, row++, 1, 1, list ? 1 : 0, 0, 0));
            add(error, constraints(1, row++, 1, 1, 0, 0, 5));

            declared.put(setting.getName(), setting);
            fields.put(setting.getName(), field);
            errors.put(setting.getName(), error);
            field.addChangeListener(() -> {
                validate(setting.getName());
                validityListeners.forEach(Runnable::run);
            });
            validate(setting.getName());
        }
        GridBagConstraints filler = constraints(0, row, 2, 1, 1, 0, 0);
        filler.fill = GridBagConstraints.BOTH;
        add(Box.createGlue(), filler);
    }

    /**
     * @return true if any setting has invalid input
     */
    boolean hasErrors() {
        return errors.keySet().stream().anyMatch(name -> getError(name).isPresent());
    }

    Optional<String> getError(String name) {
        try {
            checkedValue(name);
            return Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.of(e.getMessage());
        }
    }

    SettingField getField(String name) {
        return fields.get(name);
    }

    void addValidityListener(Runnable listener) {
        validityListeners.add(listener);
    }

    /**
     * Writes values of all settings.
     *
     * @throws IllegalArgumentException if any input is invalid
     */
    void save() {
        for (String name : fields.keySet()) {
            Object value = checkedValue(name);
            if (value == null) {
                settings.remove(name);
            } else {
                settings.set(name, value);
            }
        }
    }

    private void validate(String name) {
        errors.get(name).setText(getError(name).orElse(" "));
    }

    private Object checkedValue(String name) {
        Object value = fields.get(name).getValue();
        if (value == null) {
            return null;
        }
        try {
            return declared.get(name).convert(value);
        } catch (IllegalArgumentException e) {
            String message = e.getCause() instanceof IllegalArgumentException ? e.getCause().getMessage() : e.getMessage();
            throw new IllegalArgumentException(Character.toUpperCase(message.charAt(0)) + message.substring(1), e);
        }
    }

    private Object storedOrDefault(PluginSetting setting) {
        Optional<?> stored = setting.getType() == PluginSetting.Type.LIST
                ? settings.getList(setting.getName(), setting.getItemType().getJavaType())
                : settings.get(setting.getName(), setting.getType().getJavaType());
        return stored.map(Object.class::cast).or(setting::getDefault).orElse(null);
    }

    /**
     * @return color of secondary text, readable in light and dark themes
     */
    static Color hintColor() {
        Color text = Objects.requireNonNullElse(UIManager.getColor("Label.foreground"), Color.BLACK);
        Color background = Objects.requireNonNullElse(UIManager.getColor("Panel.background"), Color.WHITE);
        return new Color(
                (text.getRed() * 3 + background.getRed() * 2) / 5,
                (text.getGreen() * 3 + background.getGreen() * 2) / 5,
                (text.getBlue() * 3 + background.getBlue() * 2) / 5
        );
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
        return 16;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
        return orientation == SwingConstants.VERTICAL ? visibleRect.height : visibleRect.width;
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return getParent() instanceof JViewport && getParent().getHeight() > getPreferredSize().height;
    }

    private static GridBagConstraints constraints(int x, int y, int width, double weightX, double weightY, int right,
                                                  int bottom) {
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = x;
        constraints.gridy = y;
        constraints.gridwidth = width;
        constraints.weightx = weightX;
        constraints.weighty = weightY;
        constraints.fill = weightY > 0 ? GridBagConstraints.BOTH : GridBagConstraints.HORIZONTAL;
        constraints.anchor = GridBagConstraints.LINE_START;
        constraints.insets = new Insets(0, 0, bottom, right);
        return constraints;
    }
}
