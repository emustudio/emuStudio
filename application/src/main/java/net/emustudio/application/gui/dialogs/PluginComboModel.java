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
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.virtualcomputer.PluginCatalog;
import net.emustudio.emulib.plugin.PluginDescriptor;

import javax.swing.*;
import java.awt.*;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Plugins which can be placed in the schema. Devices are grouped by their category. Broken plugins are shown with their
 * error, but cannot be selected.
 */
public final class PluginComboModel extends DefaultComboBoxModel<PluginCatalog.Entry> {
    private static final Comparator<PluginCatalog.Entry> BY_CATEGORY = Comparator
            .comparing(PluginCatalog.Entry::isBroken)
            .thenComparing(entry -> entry.getDescriptor()
                    .flatMap(PluginDescriptor::getCategory)
                    .map(Enum::ordinal)
                    .orElse(Integer.MAX_VALUE));

    PluginComboModel(List<PluginCatalog.Entry> entries, boolean groupByCategory) {
        super(new java.util.Vector<>(
                groupByCategory ? entries.stream().sorted(BY_CATEGORY).collect(Collectors.toList()) : entries
        ));
        setSelectedItem(null);
    }

    @Override
    public void setSelectedItem(Object item) {
        if (item instanceof PluginCatalog.Entry && ((PluginCatalog.Entry) item).isBroken()) {
            return;
        }
        super.setSelectedItem(item);
    }

    public Optional<PluginCatalog.Entry> getSelectedEntry() {
        return Optional.ofNullable((PluginCatalog.Entry) getSelectedItem());
    }

    static ListCellRenderer<? super PluginCatalog.Entry> renderer() {
        return new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                          boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                setToolTipText(null);
                if (value instanceof PluginCatalog.Entry) {
                    PluginCatalog.Entry entry = (PluginCatalog.Entry) value;
                    setText(entry.getDescriptor()
                            .flatMap(PluginDescriptor::getCategory)
                            .map(category -> category + ": " + entry.getTitle())
                            .orElse(entry.getTitle()));
                    setEnabled(!entry.isBroken());
                    setToolTipText(entry.getError().orElseGet(() -> tooltip(entry.getDescriptor().orElseThrow())));
                }
                return this;
            }
        };
    }

    private static String tooltip(PluginDescriptor descriptor) {
        String text = descriptor.getTitle() + " " + descriptor.getVersion()
                + descriptor.getDescription().map(d -> "\n" + d).orElse("")
                + descriptor.getDocumentationUrl().map(url -> "\n" + url).orElse("");
        return "<html>" + escape(text).replace("\n", "<br>") + "</html>";
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
