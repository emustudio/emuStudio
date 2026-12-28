/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.virtualcomputer.PluginCatalog;
import net.emustudio.emulib.plugin.PluginDescriptor;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Describes plugins which can be placed in the schema.
 */
final class PluginChoices {
    private static final Comparator<PluginCatalog.Entry> BY_CATEGORY = Comparator
            .comparing(PluginCatalog.Entry::isBroken)
            .thenComparing(entry -> entry.getDescriptor()
                    .flatMap(PluginDescriptor::getCategory)
                    .map(Enum::ordinal)
                    .orElse(Integer.MAX_VALUE));

    private PluginChoices() {
    }

    /**
     * @return plugins grouped by their category; the broken ones are last
     */
    static List<PluginCatalog.Entry> groupByCategory(List<PluginCatalog.Entry> entries) {
        return entries.stream().sorted(BY_CATEGORY).collect(Collectors.toList());
    }

    static String text(PluginCatalog.Entry entry) {
        return entry.getDescriptor()
                .flatMap(PluginDescriptor::getCategory)
                .map(category -> category + ": " + entry.getTitle())
                .orElse(entry.getTitle());
    }

    /**
     * @return what the plugin is, or why it cannot be used
     */
    static String tooltip(PluginCatalog.Entry entry) {
        return entry.getError().orElseGet(() -> describe(entry.getDescriptor().orElseThrow()));
    }

    private static String describe(PluginDescriptor descriptor) {
        return descriptor.getTitle() + " " + descriptor.getVersion()
                + descriptor.getDescription().map(text -> "\n" + text).orElse("")
                + descriptor.getDocumentationUrl().map(url -> "\n" + url).orElse("");
    }
}
