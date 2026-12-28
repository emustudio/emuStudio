/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.naming;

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
        this(PluginNames.of(computer));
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
