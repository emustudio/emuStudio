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
package net.emustudio.application.virtualcomputer;

import net.jcip.annotations.Immutable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Connections between plugins, and the rule by which a plugin finds contexts through them.
 * <p>
 * The plugin at the "from" end of a connection sees the plugin at the "to" end; with a bidirectional connection, also
 * the other way. Each end has a context ID. A lookup of an ID proceeds as described in
 * {@link net.emustudio.emulib.application.plugins.ContextPool}:
 * <ol>
 *     <li>If some connections which the caller follows have the ID at its end, only these are followed. Each leads to
 *     the contexts which the plugin at the other end has under the ID at that end.</li>
 *     <li>Otherwise, contexts with the ID are searched in all plugins which the caller sees.</li>
 * </ol>
 * The same rule is used at run time and in the schema editor.
 *
 * @param <K> key of a plugin
 */
@Immutable
public final class Wiring<K> {
    private final List<Link<K>> links;

    public Wiring(List<Link<K>> links) {
        this.links = List.copyOf(links);
    }

    /**
     * Tells whether a plugin can look up contexts of another plugin.
     *
     * @param plugin plugin which looks up
     * @param other  other plugin
     * @return true if some connection leads from the plugin to the other one
     */
    public boolean sees(K plugin, K other) {
        return peersOf(plugin).anyMatch(peer -> peer.plugin.equals(other));
    }

    /**
     * Finds contexts which a plugin gets for an ID.
     *
     * @param caller     plugin which looks up
     * @param id         ID of the lookup
     * @param contextsAt contexts of the wanted type which a plugin has under an ID
     * @param <C>        type of the contexts; equal ones found through more connections are counted once
     * @return found contexts; more than one means the lookup is ambiguous
     */
    public <C> List<C> resolve(K caller, String id, BiFunction<K, String, List<C>> contextsAt) {
        Objects.requireNonNull(id);
        List<Peer<K>> peers = peersOf(caller).collect(Collectors.toList());
        List<Peer<K>> followed = peers.stream().filter(peer -> peer.callerId.equals(id)).collect(Collectors.toList());

        Stream<C> found;
        if (followed.isEmpty()) {
            found = peers.stream()
                    .map(peer -> peer.plugin)
                    .distinct()
                    .flatMap(plugin -> contextsAt.apply(plugin, id).stream());
        } else {
            found = followed.stream().flatMap(peer -> contextsAt.apply(peer.plugin, peer.pluginId).stream());
        }
        return found.distinct().collect(Collectors.toList());
    }

    private Stream<Peer<K>> peersOf(K caller) {
        Objects.requireNonNull(caller);
        List<Peer<K>> peers = new ArrayList<>();
        for (Link<K> link : links) {
            if (link.from.equals(caller) && !link.to.equals(caller)) {
                peers.add(new Peer<>(link.to, link.fromId, link.toId));
            }
            if (link.bidirectional && link.to.equals(caller) && !link.from.equals(caller)) {
                peers.add(new Peer<>(link.from, link.toId, link.fromId));
            }
        }
        return peers.stream();
    }

    /**
     * Connection of two plugins.
     *
     * @param <K> key of a plugin
     */
    @Immutable
    public static final class Link<K> {
        private final K from;
        private final String fromId;
        private final K to;
        private final String toId;
        private final boolean bidirectional;

        /**
         * @param from          plugin at the "from" end
         * @param fromId        context ID at the "from" end
         * @param to            plugin at the "to" end
         * @param toId          context ID at the "to" end
         * @param bidirectional whether the plugin at the "to" end sees the other one
         */
        public Link(K from, String fromId, K to, String toId, boolean bidirectional) {
            this.from = Objects.requireNonNull(from);
            this.fromId = Objects.requireNonNull(fromId);
            this.to = Objects.requireNonNull(to);
            this.toId = Objects.requireNonNull(toId);
            this.bidirectional = bidirectional;
        }
    }

    private static final class Peer<K> {
        final K plugin;
        final String callerId;
        final String pluginId;

        Peer(K plugin, String callerId, String pluginId) {
            this.plugin = plugin;
            this.callerId = callerId;
            this.pluginId = pluginId;
        }
    }
}
