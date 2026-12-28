/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.gui.schema.WiringCheck;
import net.emustudio.application.gui.schema.elements.ConnectionLine;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.emulib.plugin.ContextDescriptor;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.ui.ComboField;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Window;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Sets the context IDs at the ends of a connection.
 * <p>
 * Each end offers the IDs which its plugin declares in "provides" and "requires". Any other valid ID can be typed.
 */
public final class ConnectionDialog {
    private static final String ID_RULE = "Enter up to 32 lowercase letters, digits or hyphens, starting with a letter.";
    private static final int LINE_LENGTH = 60;

    private final ConnectionLine line;
    private final Runnable onChange;
    private final Window window;
    private final ComboField fromId;
    private final ComboField toId;
    private final Label error;

    /**
     * @param gui      makes the window
     * @param line     connection line
     * @param from     descriptor of the plugin at the "from" end, if known
     * @param to       descriptor of the plugin at the "to" end, if known
     * @param onChange called after the IDs are changed
     */
    public ConnectionDialog(GUI gui, ConnectionLine line, Optional<PluginDescriptor> from,
                            Optional<PluginDescriptor> to, Runnable onChange) {
        this.line = Objects.requireNonNull(line);
        this.onChange = Objects.requireNonNull(onChange);

        String fromName = line.getFrom().getPluginName();
        String toName = line.getTo().getPluginName();
        String arrow = line.isBidirectional() ? "\u2194" : "\u2192";

        this.window = gui.dialog("Connection");
        window.label(fromName + "  " + arrow + "  " + toName).style(Style.BOLD);
        window.label("Each end has the ID of a context. Keep \"default\" unless a plugin needs to tell its connections "
                + "apart.").wrap(LINE_LENGTH).style(Style.MUTED);
        this.fromId = idField(fromName, declaredIds(from), line.getFromPort());
        this.toId = idField(toName, declaredIds(to), line.getToPort());
        this.error = window.label("").wrap(LINE_LENGTH).style(Style.ERROR);
        Panel buttons = window.row();
        buttons.label("").grow();
        buttons.button("OK", this::apply).primary();
        buttons.button("Cancel", window::close);
    }

    /**
     * Shows the dialog and waits until the user closes it.
     */
    public void show() {
        window.show();
    }

    private ComboField idField(String pluginName, Map<String, String> ids, String selected) {
        return window.comboField("ID at " + pluginName + ":", List.copyOf(ids.keySet()))
                .format(id -> {
                    String description = ids.getOrDefault(id, "");
                    return description.isEmpty() ? id : id + "  " + description;
                })
                .text(selected);
    }

    private void apply() {
        String fromPort = fromId.getText().trim();
        String toPort = toId.getText().trim();
        if (!PluginConnection.isValidId(fromPort) || !PluginConnection.isValidId(toPort)) {
            error.text(ID_RULE);
            return;
        }
        line.setPorts(fromPort, toPort);
        onChange.run();
        window.close();
    }

    /**
     * @return valid IDs declared by a plugin, with their descriptions; the default ID first
     */
    private static Map<String, String> declaredIds(Optional<PluginDescriptor> descriptor) {
        Map<String, String> ids = new LinkedHashMap<>();
        ids.put(ContextDescriptor.DEFAULT_ID, "");
        descriptor.ifPresent(d -> {
            describe(ids, d.getRequires(), "requires");
            describe(ids, d.getProvides(), "provides");
        });
        ids.computeIfPresent(ContextDescriptor.DEFAULT_ID, (id, text) -> text.isEmpty() ? "used when no ID is set" : text);
        return ids;
    }

    private static void describe(Map<String, String> ids, List<ContextDescriptor> contexts, String role) {
        Map<String, String> byId = contexts.stream()
                .filter(context -> PluginConnection.isValidId(context.getId()))
                .collect(Collectors.groupingBy(
                        ContextDescriptor::getId, LinkedHashMap::new,
                        Collectors.mapping(WiringCheck::label, Collectors.joining(", "))
                ));
        byId.forEach((id, labels) -> ids.merge(id, role + " " + labels, (a, b) -> a.isEmpty() ? b : a + "; " + b));
    }
}
