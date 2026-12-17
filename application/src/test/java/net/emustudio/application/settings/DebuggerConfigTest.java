/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.emulation.debugger.UserAnnotations;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class DebuggerConfigTest {
    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void debuggerSectionLivesInsideTheComputerConfigAndReplacesAMalformedSection() {
        Config parent = Config.inMemory();
        parent.set("name", "Computer");
        parent.set("debugger", true);
        DebuggerConfig config = new DebuggerConfig(parent);

        List<String> watchesBeforeWrite = config.getWatches();
        config.setWatches(List.of("B"));
        config.setBreakpoints(List.of(1));
        config.setAnnotations(List.of(new UserAnnotations.Entry(1, "buffer", "DATA")));
        parent.set("debugger.watches", List.of("A + 1"));

        assertTrue(watchesBeforeWrite.isEmpty());
        assertEquals(List.of("A + 1"), config.getWatches());
        assertEquals(List.of(1), parent.get("debugger.breakpoints"));
        assertEquals("buffer", config.getAnnotations().get(0).label);
        assertEquals("Computer", parent.get("name"));
    }

    @Test
    public void malformedListEntriesAreSkipped() {
        Config parent = Config.inMemory();
        parent.set("debugger.watches", List.of(" ", "A", 1));
        parent.set("debugger.breakpoints", List.of(0, "x", 2));
        Config annotation = Config.inMemory();
        annotation.set("address", "bad");
        parent.set("debugger.annotations", List.of(annotation));

        DebuggerConfig config = new DebuggerConfig(parent);

        assertEquals(List.of("A"), config.getWatches());
        assertEquals(List.of(0, 2), config.getBreakpoints());
        assertTrue(config.getAnnotations().isEmpty());
    }

    @Test
    public void savingPropertiesReplacesThePreviousFileAndLeavesNoTemporaryFile() throws Exception {
        Path file = temporary.newFile("state.properties").toPath();
        Files.writeString(file, "obsolete=old\n");
        Properties properties = new Properties();
        properties.setProperty("label", "žluťoučký = debugger\nsecond line");

        DebuggerConfig.saveProperties(file, properties);

        Properties restored = DebuggerConfig.loadProperties(file);
        assertEquals("žluťoučký = debugger\nsecond line", restored.getProperty("label"));
        assertNull(restored.getProperty("obsolete"));
        assertEquals(1, filesInTemporaryRoot());
    }

    @Test
    public void failedPropertiesIoKeepsExistingFilesAndLeavesNoTemporaryFile() throws Exception {
        Path directoryTarget = temporary.newFolder("state").toPath();
        Path existing = directoryTarget.resolve("keep.txt");
        Files.writeString(existing, "keep");
        Path missing = temporary.getRoot().toPath().resolve("missing.properties");

        assertThrows(IOException.class, () -> DebuggerConfig.saveProperties(directoryTarget, new Properties()));
        assertThrows(IOException.class, () -> DebuggerConfig.loadProperties(missing));

        assertEquals("keep", Files.readString(existing));
        assertEquals(1, filesInTemporaryRoot());
    }

    @Test
    public void indicesAreScannedWithoutCountKeysOrContiguity() {
        Properties properties = new Properties();
        properties.setProperty("entries", "1");
        properties.setProperty("annotation.12.address", "1");
        properties.setProperty("annotation.0.address", "2");
        properties.setProperty("annotation.3.label", "no address");
        properties.setProperty("annotation.x.address", "3");
        properties.setProperty("annotation.-1.address", "4");
        properties.setProperty("annotation..address", "5");

        List<Integer> indices = DebuggerConfig.indices(properties, "annotation.", ".address");

        assertEquals(List.of(0, 12), indices);
    }

    @Test
    public void exportedAnnotationsContainOnlyRangesLabelsAndKindsAndImportBackIntoTheConfig() throws Exception {
        UserAnnotations original = new UserAnnotations(4, new MemoryAnnotations());
        original.add(new UserAnnotations.Entry(-1, 1, 3, "Entrée\nsecond line", "DATA"));
        Path file = temporary.newFile("annotations.properties").toPath();
        UserAnnotations restored = new UserAnnotations(4, new MemoryAnnotations());
        DebuggerConfig config = new DebuggerConfig(Config.inMemory());

        DebuggerConfig.exportAnnotations(file, original.entries());
        int skipped = config.importAnnotations(file, restored);

        assertEquals(properties(
                "annotation.0.address", "1",
                "annotation.0.end", "3",
                "annotation.0.label", "Entrée\nsecond line",
                "annotation.0.kind", "DATA"), DebuggerConfig.loadProperties(file));
        assertEquals(0, skipped);
        UserAnnotations.Entry entry = restored.get(1);
        assertEquals(3, entry.end);
        assertEquals("Entrée\nsecond line", entry.label);
        assertEquals("DATA", entry.kind);
        assertEquals(entry.label, config.getAnnotations().get(0).label);
    }

    @Test
    public void importCountsMalformedEntriesIgnoresLegacyKeysAndDefaultsKindToCode() {
        UserAnnotations live = new UserAnnotations(4, new MemoryAnnotations());
        live.add(new UserAnnotations.Entry(0, "keep", "CODE"));
        Properties input = properties(
                "version", "1",
                "entries", "1",
                "annotation.0.address", "1", "annotation.0.end", "2", "annotation.0.label", "routine",
                "annotation.7.address", "2", "annotation.7.end", "3", "annotation.7.label", "table",
                "annotation.7.kind", "DATA",
                "annotation.1.address", "invalid",
                "annotation.2.address", "0", "annotation.2.end", "1", "annotation.2.kind", "SOURCE",
                "annotation.3.address", "0", "annotation.3.end", "9", "annotation.3.kind", "CODE");

        int skipped = DebuggerConfig.importAnnotations(live, input);

        assertEquals(3, skipped);
        assertEquals(List.of("keep", "routine", "table"), labels(live));
        assertEquals("CODE", live.get(1).kind);
        assertEquals("DATA", live.get(2).kind);
    }

    @Test
    public void importRetriesConcurrentEditsWithoutLosingLiveValuesOrOtherOwners() {
        UserAnnotations saved = new UserAnnotations(8, new MemoryAnnotations());
        saved.add(new UserAnnotations.Entry(1, "saved", "DATA"));
        saved.add(new UserAnnotations.Entry(2, "retained", "CODE"));
        MemoryAnnotations engine = spy(new MemoryAnnotations());
        engine.put(new MemoryAnnotations.Entry(9, 8, 1, 2, "custom:note", "compiler mapping", null));
        AtomicBoolean firstAttempt = new AtomicBoolean(true);
        doAnswer(call -> {
            if (firstAttempt.getAndSet(false)) {
                engine.put(new MemoryAnnotations.Entry(UserAnnotations.OWNER, 1L << 40, 3, 4,
                        "DATA", "live edit", null));
                engine.put(new MemoryAnnotations.Entry(42, 1, 0, 1, "custom", "changed", null));
            }
            return call.callRealMethod();
        }).when(engine).compareAndReplaceOwner(anyLong(), eq(UserAnnotations.OWNER), anyCollection());
        UserAnnotations live = new UserAnnotations(8, engine);

        int skipped = DebuggerConfig.importAnnotations(live, DebuggerConfig.annotationProperties(saved.entries()));

        assertEquals(0, skipped);
        assertEquals("saved", live.get(1).label);
        assertEquals("retained", live.get(2).label);
        assertEquals("live edit", live.get(3).label);
        assertEquals("changed", engine.get(42, 1).text);
        assertEquals("compiler mapping", engine.get(9, 8).text);
    }

    @Test
    public void importAddsFreshIndependentIdentitiesButNeverDuplicatesAnIdenticalAnnotation() {
        UserAnnotations annotations = new UserAnnotations(16, new MemoryAnnotations());
        UserAnnotations.Entry original = annotations.add(new UserAnnotations.Entry(-1, 2, 8, "first", "CODE"));
        Properties saved = DebuggerConfig.annotationProperties(annotations.entries());
        Properties overlapping = properties(
                "annotation.0.address", "2", "annotation.0.end", "8", "annotation.0.label", "renamed",
                "annotation.1.address", "2", "annotation.1.end", "5", "annotation.1.label", "second");

        DebuggerConfig.importAnnotations(annotations, saved);
        DebuggerConfig.importAnnotations(annotations, overlapping);
        UserAnnotations.Entry second = find(annotations, "second");
        annotations.update(new UserAnnotations.Entry(original.id, 3, 9, "changed", "CODE"));
        annotations.remove(second);

        assertEquals(List.of("changed", "renamed"), labels(annotations));
        assertNotEquals(original.id, find(annotations, "renamed").id);
        assertNotEquals(original.id, second.id);
        assertEquals(9, find(annotations, "changed").end);
    }

    private long filesInTemporaryRoot() throws IOException {
        try (Stream<Path> files = Files.list(temporary.getRoot().toPath())) {
            return files.count();
        }
    }

    private static Properties properties(String... keyValues) {
        Properties properties = new Properties();
        for (int i = 0; i < keyValues.length; i += 2) {
            properties.setProperty(keyValues[i], keyValues[i + 1]);
        }
        return properties;
    }

    private static List<String> labels(UserAnnotations annotations) {
        return annotations.entries().stream().map(entry -> entry.label).sorted().collect(Collectors.toList());
    }

    private static UserAnnotations.Entry find(UserAnnotations annotations, String label) {
        return annotations.entries().stream().filter(entry -> entry.label.equals(label)).findFirst().orElseThrow();
    }
}
