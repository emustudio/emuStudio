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
package net.emustudio.application.gui;

import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Names the owners of annotations, and describes breakpoints for the user.
 */
public final class AnnotationOwners {
    private static final String USER = "You";

    private final Map<Long, String> titles;

    public AnnotationOwners(VirtualComputer computer) {
        this(computer.getPlugins().stream().collect(Collectors.toMap(
                VirtualComputer.ComputerPlugin::getId, plugin -> plugin.getDescriptor().getTitle()
        )));
    }

    public AnnotationOwners(Map<Long, String> titles) {
        this.titles = Map.copyOf(titles);
    }

    public static boolean isUser(Annotation annotation) {
        return annotation.getPluginId().isEmpty();
    }

    /**
     * @return "You" for the user, otherwise the title of the plugin
     */
    public String nameOf(Annotation annotation) {
        if (isUser(annotation)) {
            return USER;
        }
        long pluginId = annotation.getPluginId().getAsLong();
        return titles.getOrDefault(pluginId, "Plugin " + pluginId);
    }

    /**
     * @param annotations annotations at an address
     * @return what clicking the breakpoint of the address does
     */
    public String describeBreakpoint(List<Annotation> annotations) {
        List<Annotation> breakpoints = annotations.stream()
                .filter(a -> a.getKind() == Annotations.Kind.BREAKPOINT)
                .collect(Collectors.toList());
        if (breakpoints.isEmpty()) {
            return "Click to add a breakpoint";
        }
        if (breakpoints.stream().anyMatch(AnnotationOwners::isUser)) {
            return "Click to remove your breakpoint";
        }
        String owners = breakpoints.stream().map(this::nameOf).distinct().collect(Collectors.joining(", "));
        return "Breakpoint of " + owners + ". Only the plugin can remove it.";
    }
}
