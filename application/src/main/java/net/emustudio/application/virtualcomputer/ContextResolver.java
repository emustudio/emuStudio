/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import net.emustudio.application.settings.PluginConnection;
import net.emustudio.emulib.plugin.PluginContext;
import net.emustudio.emulib.plugin.PluginDescriptor;

import java.util.List;
import java.util.Optional;
import java.util.function.BiPredicate;

/** Evaluates descriptor lookups using the context pool's registration and access rules. */
public final class ContextResolver {
    public enum Status {
        MATCH("Context match"),
        MISSING("Missing connection"),
        MISMATCH("Context mismatch"),
        UNVERIFIED("Unverified");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public static final class Node {
        public final String id;
        public final String title;
        public final Optional<List<PluginContext>> provides;

        public Node(String id, String title, Optional<PluginDescriptor> descriptor) {
            this.id = id;
            this.title = title;
            this.provides = descriptor.flatMap(PluginDescriptor::provides);
        }
    }

    public static final class Result {
        public final Status status;
        public final Node provider;
        public final String reason;

        public Result(Status status, Node provider, String reason) {
            this.status = status;
            this.provider = provider;
            this.reason = reason;
        }
    }

    private final List<Node> registrationOrder;
    private final BiPredicate<String, String> canAccess;
    private final List<PluginConnection> connections;

    public ContextResolver(List<Node> registrationOrder, BiPredicate<String, String> canAccess) {
        this(registrationOrder, canAccess, List.of());
    }

    public ContextResolver(List<Node> registrationOrder, BiPredicate<String, String> canAccess,
                           List<PluginConnection> connections) {
        this.registrationOrder = List.copyOf(registrationOrder);
        this.canAccess = canAccess;
        this.connections = List.copyOf(connections);
    }

    public Result lookup(String consumer, PluginContext requirement) {
        return lookup(consumer, requirement, canAccess);
    }

    /** Evaluates a candidate if a wire from the consumer made it accessible. */
    public Result candidate(String consumer, PluginContext requirement, Node candidate) {
        if (candidate.provides.isEmpty()) {
            return new Result(Status.UNVERIFIED, candidate,
                    "Context registrations depend on runtime behavior or are unavailable.");
        }
        if (candidate.provides.get().stream().noneMatch(entry -> sameInterface(requirement, entry))) {
            return new Result(Status.MISMATCH, candidate, candidate.title + " does not register "
                    + requirement.interfaceName() + ".");
        }
        Result result = lookup(consumer, requirement,
                (from, to) -> canAccess.test(from, to) || (from.equals(consumer) && to.equals(candidate.id)));
        if (result.status == Status.UNVERIFIED || result.provider == candidate) {
            return result;
        }
        String reason = result.provider == null ? result.reason
                : "This lookup selects " + result.provider.title + ".";
        return new Result(Status.MISMATCH, candidate, reason);
    }

    private Result lookup(String consumer, PluginContext requirement, BiPredicate<String, String> access) {
        int wantedIndex = requirement.index();
        PluginConnection.ContextTarget<String> target;
        try {
            target = PluginConnection.findContextTarget(connections, consumer, requirement.interfaceName(), wantedIndex)
                    .orElse(null);
        } catch (IllegalArgumentException ex) {
            return new Result(Status.MISMATCH, null, ex.getMessage());
        }
        if (target != null) {
            return lookupBound(requirement, target);
        }
        boolean firstAccessible = wantedIndex == -1;
        int index = 0;
        for (Node node : registrationOrder) {
            boolean accessible = access.test(consumer, node.id);
            if (node.provides.isEmpty()) {
                if (wantedIndex >= 0 || accessible) {
                    return new Result(Status.UNVERIFIED, node,
                            "Registration order or availability depends on " + node.title + ".");
                }
                continue;
            }
            for (PluginContext candidate : node.provides.get()) {
                if (!sameInterface(requirement, candidate)) {
                    continue;
                }
                int registeredIndex = index++;
                if (firstAccessible ? !accessible : registeredIndex != wantedIndex) {
                    continue;
                }
                return accessible ? checkTypes(requirement, candidate, node)
                        : new Result(Status.MISSING, node, "Wire the requester to " + node.title
                                + ", which holds registration " + registeredIndex + ".");
            }
        }
        return new Result(Status.MISSING, null, firstAccessible
                ? "No connected plugin registers this context."
                : "No plugin declares this context at index " + wantedIndex + ".");
    }

    private Result lookupBound(PluginContext requirement, PluginConnection.ContextTarget<String> target) {
        Node node = registrationOrder.stream().filter(candidate -> candidate.id.equals(target.providerId))
                .findFirst().orElse(null);
        if (node == null) {
            return new Result(Status.MISSING, null, "Context binding refers to missing plugin " + target.providerId);
        }
        if (node.provides.isEmpty()) {
            return new Result(Status.UNVERIFIED, node, node.title + " does not declare its context registrations.");
        }
        return node.provides.get().stream()
                .filter(context -> sameInterface(requirement, context) && context.index() == target.providedIndex)
                .findFirst().map(context -> checkTypes(requirement, context, node))
                .orElseGet(() -> new Result(Status.MISMATCH, node, node.title + " does not register "
                        + requirement.interfaceName() + " at provider index " + target.providedIndex + "."));
    }

    private static boolean sameInterface(PluginContext lookup, PluginContext registration) {
        return lookup.interfaceName().equals(registration.interfaceName());
    }

    private static Result checkTypes(PluginContext required, PluginContext provided, Node node) {
        List<String> expected = List.of(required.cellType(), required.readType(), required.writeType());
        List<String> actual = List.of(provided.cellType(), provided.readType(), provided.writeType());
        List<String> use = List.of("cell", "read", "write");
        boolean incomplete = false;
        for (int i = 0; i < expected.size(); i++) {
            String expectedType = expected.get(i);
            if (expectedType.isEmpty()) {
                continue;
            }
            String actualType = actual.get(i);
            if (actualType.isEmpty()) {
                incomplete = true;
            } else if (!expectedType.equals(actualType)) {
                return new Result(Status.MISMATCH, node, node.title + " supplies " + actualType
                        + " as the " + use.get(i) + " type. The lookup needs " + expectedType + ".");
            }
        }
        return incomplete ? new Result(Status.UNVERIFIED, node, node.title + " does not declare every requested data type.")
                : new Result(Status.MATCH, node, "Resolves to " + node.title + ".");
    }
}
