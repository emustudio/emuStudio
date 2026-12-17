/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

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
    public void namedLookupUsesTheConfiguredProviderPortAndDirection() throws Exception {
        var bound = node("bound", entry("provides", CPU8080, "api"));
        var other = node("other", entry("provides", CPU8080, "api"));
        var lookup = requirement(CPU8080, "input", "");
        var connection = PluginConnection.create("bound", "consumer", true, List.of(), "api", "input");
        var blocked = PluginConnection.create("bound", "consumer", false, List.of(), "api", "input");
        var missing = PluginConnection.create("consumer", "bound", false, List.of(), "input", "wrong");

        var connected = new ContextResolver(List.of(other, bound), (from, to) -> false, List.of(connection))
                .lookup("consumer", lookup);
        var wrongDirection = new ContextResolver(List.of(bound), (from, to) -> false, List.of(blocked))
                .lookup("consumer", lookup);
        var incompatible = new ContextResolver(List.of(bound), (from, to) -> false, List.of(missing))
                .lookup("consumer", lookup);

        assertEquals(MATCH, connected.status);
        assertSame(bound, connected.provider);
        assertEquals("api", connected.providerPort);
        assertEquals(MISSING, wrongDirection.status);
        assertEquals(MISMATCH, incompatible.status);
        assertTrue(incompatible.reason.contains("port wrong"));
    }

    @Test
    public void explicitDefaultReportsAmbiguityWhileOrdinaryLookupUsesFirstAccessible() throws Exception {
        var first = node("first", entry("provides", CPU8080, null));
        var second = node("second", entry("provides", CPU8080, null));
        var firstWire = PluginConnection.create("consumer", "first", false, List.of());
        var secondWire = PluginConnection.create("consumer", "second", false, List.of());
        var resolver = new ContextResolver(List.of(first, second), (from, to) -> true, List.of(firstWire, secondWire));

        var explicit = resolver.lookup("consumer", requirement(CPU8080, "default", ""));
        var ordinary = resolver.lookup("consumer", requirement(CPU8080, null, ""));

        assertEquals(AMBIGUOUS, explicit.status);
        assertTrue(explicit.reason.contains("first · default, second · default"));
        assertEquals(MATCH, ordinary.status);
        assertSame(first, ordinary.provider);
    }

    @Test
    public void doesNotResolveTheRequestersOwnDefaultOrNamedPort() throws Exception {
        var consumer = node("consumer", entry("provides", DEVICE, null), entry("provides", DEVICE, "source"));
        var selfWire = PluginConnection.create("consumer", "consumer", false, List.of(), "input", "source");
        var resolver = new ContextResolver(List.of(consumer), (from, to) -> true, List.of(selfWire));

        var ordinary = resolver.lookup("consumer", requirement(DEVICE, null, ""));
        var named = resolver.lookup("consumer", requirement(DEVICE, "input", ""));

        assertEquals(MISSING, ordinary.status);
        assertEquals(MISSING, named.status);
    }

    @Test
    public void namedLookupCountsExactRegistrationsBeforeCheckingDeclaredTypes() throws Exception {
        var integer = node("integer", entry("provides", MEMORY, null) + "\ncellType = \"java.lang.Integer\"");
        var bytes = node("bytes", entry("provides", MEMORY, null) + "\ncellType = \"java.lang.Byte\"");
        var request = requirement(MEMORY, "memory", "cellType = \"java.lang.Byte\"");
        var integerWire = PluginConnection.create("cpu", "integer", false, List.of(), "memory", "default");
        var bytesWire = PluginConnection.create("cpu", "bytes", false, List.of(), "memory", "default");

        var oneRegistration = new ContextResolver(List.of(integer), (from, to) -> false, List.of(integerWire))
                .lookup("cpu", request);
        var twoRegistrations = new ContextResolver(List.of(integer, bytes), (from, to) -> false, List.of(integerWire, bytesWire))
                .lookup("cpu", request);

        assertEquals(MISMATCH, oneRegistration.status);
        assertTrue(oneRegistration.reason.contains("cell type"));
        assertEquals(AMBIGUOUS, twoRegistrations.status);
        assertTrue(twoRegistrations.reason.contains("integer · default, bytes · default"));
    }

    @Test
    public void namedCandidatesReportAmbiguityWhenTwoProvidersAlreadyMatch() throws Exception {
        var first = node("first", entry("provides", DEVICE, null));
        var second = node("second", entry("provides", DEVICE, null));
        var candidate = node("candidate", entry("provides", DEVICE, null));
        var lookup = requirement(DEVICE, "input", "");
        var firstWire = PluginConnection.create("consumer", "first", false, List.of(), "input", "default");
        var secondWire = PluginConnection.create("consumer", "second", false, List.of(), "input", "default");
        var resolver = new ContextResolver(List.of(first, second), (from, to) -> false, List.of(firstWire, secondWire));

        var choices = resolver.candidates("consumer", lookup, candidate);

        assertEquals(1, choices.size());
        assertEquals(AMBIGUOUS, choices.get(0).status);
    }

    @Test
    public void namedCandidatesKeepTheConnectedEndpointWithoutOfferingASecondMatch() throws Exception {
        var provider = node("provider", entry("provides", DEVICE, "left"), entry("provides", DEVICE, "right"));
        var lookup = requirement(DEVICE, "input", "");
        var wire = PluginConnection.create("provider", "consumer", true, List.of(), "left", "input");
        var resolver = new ContextResolver(List.of(provider), (from, to) -> false, List.of(wire));

        var choices = resolver.candidates("consumer", lookup, provider);

        assertEquals(1, choices.size());
        assertEquals(MATCH, choices.get(0).status);
        assertSame(provider, choices.get(0).provider);
        assertEquals("left", choices.get(0).providerPort);
    }

    @Test
    public void firstAccessibleLookupChecksTypesAfterSelectingRegistration() throws Exception {
        var integer = node("integer", entry("provides", MEMORY, null) + "\ncellType = \"java.lang.Integer\"");
        var bytes = node("byte", entry("provides", MEMORY, null) + "\ncellType = \"java.lang.Byte\"");
        var lookup = requirement(MEMORY, null, "cellType = \"java.lang.Byte\"");
        var bothAccessible = new ContextResolver(List.of(integer, bytes), (from, to) -> true);
        var onlyByteAccessible = new ContextResolver(List.of(integer, bytes), (from, to) -> to.equals("byte"));

        var firstSelected = bothAccessible.lookup("consumer", lookup);
        var byteSelected = onlyByteAccessible.lookup("consumer", lookup);

        assertEquals(MISMATCH, firstSelected.status);
        assertSame(integer, firstSelected.provider);
        assertEquals(MATCH, byteSelected.status);
        assertSame(bytes, byteSelected.provider);
    }

    @Test
    public void unknownProvidersOnlyObscureSelectionsTheyCanAffect() throws Exception {
        var unknown = node("unknown");
        var cpu = node("cpu", entry("provides", CPU8080, null));
        var lookup = requirement(CPU8080, null, "");
        var onlyCpuAccessible = new ContextResolver(List.of(unknown, cpu), (from, to) -> to.equals("cpu"));
        var unknownFirst = new ContextResolver(List.of(unknown, cpu), (from, to) -> true);
        var cpuFirst = new ContextResolver(List.of(cpu, unknown), (from, to) -> true);

        assertEquals(MATCH, onlyCpuAccessible.lookup("consumer", lookup).status);
        assertEquals(UNVERIFIED, onlyCpuAccessible.candidates("consumer", lookup, unknown).get(0).status);
        assertEquals(UNVERIFIED, unknownFirst.lookup("consumer", lookup).status);
        assertEquals(MATCH, cpuFirst.lookup("consumer", lookup).status);
    }

    @Test
    public void aRelatedInterfaceDoesNotSubstituteForAnExactRegistration() throws Exception {
        var cpu = node("cpu", entry("provides", Z80, null));
        var checked = node("checked", "provides = []");
        var resolver = new ContextResolver(List.of(cpu, checked), (from, to) -> false);
        var lookup = requirement(CPU8080, null, "");

        assertEquals(MISSING, resolver.lookup("consumer", lookup).status);
        assertEquals(MISMATCH, resolver.candidates("consumer", lookup, cpu).get(0).status);
        assertEquals(MISMATCH, resolver.candidates("consumer", lookup, checked).get(0).status);
    }

    @Test
    public void aDeviceContextMustMatchEachDeclaredDataType() throws Exception {
        var provider = node("serial", entry("provides", DEVICE, null)
                + "\nreadType = \"java.lang.Byte\"\nwriteType = \"java.lang.Integer\"");
        var lookup = requirement(DEVICE, null, "readType = \"java.lang.Byte\"\nwriteType = \"java.lang.Byte\"");
        var resolver = new ContextResolver(List.of(provider), (from, to) -> true);

        var result = resolver.lookup("consumer", lookup);

        assertEquals(MISMATCH, result.status);
        assertTrue(result.reason, result.reason.contains("write type"));
    }

    private static ContextResolver.Node node(String title, String... declarations) throws IOException {
        return new ContextResolver.Node(title, title, Optional.of(parse(String.join("\n", declarations))));
    }

    private static PluginContext requirement(String name, String port, String types) throws IOException {
        return parse(entry("requires", name, port) + "\n" + types).requires().orElseThrow().get(0);
    }

    private static String entry(String list, String name, String port) {
        return "[[" + list + "]]\ninterface = \"" + name + "\""
                + (port == null ? "" : "\nport = \"" + port + "\"");
    }

    private static PluginDescriptor parse(String fields) throws IOException {
        return PluginDescriptor.parse(new StringReader(
                "pluginClass = \"example.Plugin\"\ntype = \"device\"\ntitle = \"Test\"\n" + fields));
    }
}
