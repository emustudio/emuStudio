/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import com.electronwill.nightconfig.toml.TomlParser;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.emulib.plugin.PluginContext;
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.junit.Test;

import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import java.util.Optional;

import static net.emustudio.application.virtualcomputer.ContextResolver.Status.*;
import static org.junit.Assert.*;

public class ContextResolverTest {
    private static final String CPU8080 = "net.emustudio.plugins.cpu.intel8080.api.Context8080";
    private static final String Z80 = "net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80";
    private static final String MEMORY = "net.emustudio.emulib.plugin.memory.MemoryContext";
    private static final String DEVICE = "net.emustudio.emulib.plugin.device.DeviceContext";

    @Test
    public void explicitIndexCountsDisconnectedRegistrations() throws Exception {
        var first = node("first", entry("provides", CPU8080, 0), entry("provides", CPU8080, 1));
        var second = node("second", entry("provides", CPU8080, 0));
        var lookup = requirement(CPU8080, 2, "");
        var wrongDirection = new ContextResolver(List.of(first, second),
                (from, to) -> from.equals("second") && to.equals("consumer"));
        assertEquals(MISSING, wrongDirection.lookup("consumer", lookup).status);
        assertSame(second, wrongDirection.lookup("consumer", lookup).provider);
        assertEquals(MISMATCH, wrongDirection.candidate("consumer", lookup, first).status);
        assertEquals(MATCH, wrongDirection.candidate("consumer", lookup, second).status);

        var accessible = new ContextResolver(List.of(first, second),
                (from, to) -> from.equals("consumer") && to.equals("second"));
        assertSame(second, accessible.lookup("consumer", lookup).provider);
        assertEquals(MATCH, accessible.lookup("consumer", lookup).status);
    }

    @Test
    public void explicitBindingUsesTheProvidersLocalIndex() throws Exception {
        var bound = node("bound", entry("provides", CPU8080, 0));
        var other = node("other", entry("provides", CPU8080, 0));
        var lookup = requirement(CPU8080, 1, "");
        var connection = binding(true, 0);
        var resolver = new ContextResolver(List.of(bound, other), (from, to) -> true, List.of(connection));

        assertEquals(MATCH, resolver.lookup("consumer", lookup).status);
        assertSame(bound, resolver.lookup("consumer", lookup).provider);
        assertEquals(MISMATCH, resolver.candidate("consumer", lookup, other).status);

        var wrongDirection = new ContextResolver(List.of(bound, other), (from, to) -> true, List.of(binding(false, 0)));
        assertEquals(MISMATCH, wrongDirection.lookup("consumer", lookup).status);
        var missingIndex = new ContextResolver(List.of(bound, other), (from, to) -> true, List.of(binding(true, 1)));
        assertEquals(MISMATCH, missingIndex.lookup("consumer", lookup).status);
        var duplicate = new ContextResolver(List.of(bound, other), (from, to) -> true, List.of(connection, connection));
        assertEquals(MISMATCH, duplicate.lookup("consumer", lookup).status);
    }

    private static PluginConnection binding(boolean bidirectional, int providerIndex) {
        return new PluginConnection(new TomlParser().parse(new StringReader(
                "from = \"bound\"\nto = \"consumer\"\nbidirectional = " + bidirectional + "\n"
                        + "[[context_bindings]]\nrequester = \"to\"\ninterface = \"" + CPU8080 + "\"\n"
                        + "required_index = 1\nprovided_index = " + providerIndex)));
    }

    @Test
    public void firstAccessibleLookupChecksTypesAfterSelectingRegistration() throws Exception {
        var integer = node("integer", entry("provides", MEMORY, 0) + "\ncellType = \"java.lang.Integer\"");
        var bytes = node("byte", entry("provides", MEMORY, 0) + "\ncellType = \"java.lang.Byte\"");
        var lookup = requirement(MEMORY, -1, "cellType = \"java.lang.Byte\"");
        var bothAccessible = new ContextResolver(List.of(integer, bytes), (from, to) -> true);
        assertEquals(MISMATCH, bothAccessible.lookup("consumer", lookup).status);
        assertSame(integer, bothAccessible.lookup("consumer", lookup).provider);

        var onlyByteAccessible = new ContextResolver(List.of(integer, bytes), (from, to) -> to.equals("byte"));
        assertEquals(MATCH, onlyByteAccessible.lookup("consumer", lookup).status);
        assertSame(bytes, onlyByteAccessible.lookup("consumer", lookup).provider);
    }

    @Test
    public void unknownProvidersOnlyObscureSelectionsTheyCanAffect() throws Exception {
        var unknown = node("unknown");
        var cpu = node("cpu", entry("provides", CPU8080, 0));
        var resolver = new ContextResolver(List.of(unknown, cpu), (from, to) -> to.equals("cpu"));
        assertEquals(MATCH, resolver.lookup("consumer", requirement(CPU8080, -1, "")).status);
        assertEquals(UNVERIFIED, resolver.lookup("consumer", requirement(CPU8080, 0, "")).status);
        assertEquals(UNVERIFIED, resolver.candidate("consumer", requirement(CPU8080, -1, ""), unknown).status);

        var bothAccessible = new ContextResolver(List.of(unknown, cpu), (from, to) -> true);
        assertEquals(UNVERIFIED, bothAccessible.lookup("consumer", requirement(CPU8080, -1, "")).status);
        var earlierMatch = new ContextResolver(List.of(cpu, unknown), (from, to) -> true);
        assertEquals(MATCH, earlierMatch.lookup("consumer", requirement(CPU8080, 0, "")).status);
    }

    @Test
    public void aRelatedInterfaceDoesNotSubstituteForAnExactRegistration() throws Exception {
        var cpu = node("cpu", entry("provides", Z80, 0));
        var checked = node("checked", "provides = []");
        var resolver = new ContextResolver(List.of(cpu, checked), (from, to) -> false);
        var lookup = requirement(CPU8080, -1, "");
        assertEquals(MISSING, resolver.lookup("consumer", lookup).status);
        assertEquals(MISMATCH, resolver.candidate("consumer", lookup, cpu).status);
        assertEquals(MISMATCH, resolver.candidate("consumer", lookup, checked).status);
    }

    @Test
    public void aDeviceContextMustMatchEachDeclaredDataType() throws Exception {
        var provider = node("serial", entry("provides", DEVICE, 0)
                + "\nreadType = \"java.lang.Byte\"\nwriteType = \"java.lang.Integer\"");
        var lookup = requirement(DEVICE, -1, "readType = \"java.lang.Byte\"\nwriteType = \"java.lang.Byte\"");
        var resolver = new ContextResolver(List.of(provider), (from, to) -> true);
        assertEquals(MISMATCH, resolver.lookup("consumer", lookup).status);
        assertTrue(resolver.lookup("consumer", lookup).reason.contains("write type"));
    }

    private static ContextResolver.Node node(String title, String... declarations) throws IOException {
        return new ContextResolver.Node(title, title, Optional.of(parse(String.join("\n", declarations))));
    }

    private static PluginContext requirement(String name, int index, String types) throws IOException {
        return parse(entry("requires", name, index) + "\n" + types).requires().orElseThrow().get(0);
    }

    private static String entry(String list, String name, int index) {
        return "[[" + list + "]]\ninterface = \"" + name + "\"\nindex = " + index;
    }

    private static PluginDescriptor parse(String fields) throws IOException {
        return PluginDescriptor.parse(new StringReader(
                "pluginClass = \"example.Plugin\"\ntype = \"device\"\ntitle = \"Test\"\n" + fields));
    }
}
