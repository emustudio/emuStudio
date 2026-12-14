/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation.debugger;

import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.Token;
import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Source navigation captured after a successful compilation, using CPU-visible addresses. */
public final class SourceAddressMap {
    private static final int MAX_CAPTURE_ATTEMPTS = 3;
    private static final Comparator<MemoryAnnotations.Entry> SOURCE_ORDER =
            Comparator.comparingInt((MemoryAnnotations.Entry entry) -> entry.start)
                    .thenComparing(entry -> entry.source.fileName).thenComparingInt(entry -> entry.source.line)
                    .thenComparingInt(entry -> entry.source.column).thenComparingLong(entry -> entry.ownerId);
    private final MemoryContext<?> memory;
    private final MemoryAnnotations annotations;
    private final DebuggerSession session;
    private final int addressSpaceSize;
    private final long memoryImageRevision;
    private final Map<Path, Source> sources;
    private final List<String> diagnostics = new ArrayList<>();
    private volatile Projection cachedProjection;

    private SourceAddressMap(MemoryContext<?> memory, DebuggerSession session,
                             MemoryAnnotations annotations, Map<Path, Source> sources) {
        this.memory = memory;
        this.session = session;
        this.annotations = annotations;
        this.sources = sources;
        addressSpaceSize = session == null ? 0 : session.addressSpaceSize();
        memoryImageRevision = session == null ? 0 : session.memoryImageRevision();
    }

    public DebuggerSession session() { return session; }

    /** Unsupported compiler positions are excluded from bindings, with their reason retained here. */
    public List<String> diagnostics() { return List.copyOf(diagnostics); }

    /** Capture source inputs, then validate the current compiler mappings. */
    static SourceAddressMap capture(Compiler compiler, Map<Path, String> texts, MemoryContext<?> memory,
                                    DebuggerSession session, MemoryAnnotations annotations) throws IOException {
        if (memory != null && session == null)
            throw new IllegalArgumentException("Source capture with memory requires its debugger session");
        Map<Path, Source> sources = prepareSources(compiler, texts);
        long programRevision = session == null ? 0 : session.programRevision();
        SourceAddressMap result = new SourceAddressMap(memory, session, annotations, sources);
        long annotationRevision = annotations == null ? 0 : annotations.revision();
        for (Source source : sources.values()) source.validateOnDisk();
        result.cachedProjection = result.project(annotationRevision, true);
        Path missingSource = result.cachedProjection.missingSource;
        if (missingSource != null)
            throw new IOException("Source was not captured during compilation: " + missingSource);
        if (session != null && (session.programRevision() != programRevision
                || annotations != null && annotations.revision() != annotationRevision))
            throw new IOException("Source mappings discarded: memory or metadata changed during capture");
        return result;
    }

    private static Map<Path, Source> prepareSources(Compiler compiler, Map<Path, String> texts) {
        Map<Path, Source> sources = new LinkedHashMap<>();
        for (Map.Entry<Path, String> input : texts.entrySet()) {
            Path path = normalize(input.getKey());
            String text = input.getValue();
            Source source = sources.computeIfAbsent(path, key -> new Source(compiler, key, text));
            if (!source.text.equals(text))
                throw new IllegalArgumentException("Conflicting source inputs: " + path);
        }
        return sources;
    }

    private static Path normalize(Path path) {
        return path.toAbsolutePath().normalize();
    }

    private Projection project(long annotationRevision, boolean capture) {
        Projection projection = new Projection(annotationRevision);
        if (annotations == null || session == null) return projection;
        annotations.all().stream()
                .filter(annotation -> annotation.kind.equals("source") && annotation.source != null)
                .sorted(SOURCE_ORDER)
                .forEach(annotation -> addMapping(projection, annotation, capture));
        collectLabelTargets(projection);
        return projection;
    }

    private void addMapping(Projection projection, MemoryAnnotations.Entry annotation, boolean capture) {
        int address = annotation.start;
        SourceCodePosition position = annotation.source;
        Path path = normalize(Path.of(position.fileName));
        Source source = sources.get(path);
        if (source == null) {
            if (capture && projection.missingSource == null) projection.missingSource = path;
            return;
        }
        int offset = source.offset(position);
        if (address < 0 || address >= addressSpaceSize || offset < 0) {
            if (capture) diagnostics.add("Unsupported source mapping " + position + " at cell " + address
                    + ": address or source coordinate is outside captured content (EOF has no extent)");
            return;
        }
        projection.entries.add(new Entry(annotation, source, offset));
    }

    public boolean matches(Path path, String text) {
        Source source = sources.get(normalize(path));
        return source != null && source.sameContent(text);
    }

    public Set<Path> sourceFiles() { return Set.copyOf(sources.keySet()); }

    /** An unchanged editor buffer must not hide externally saved changes to a compiler input. */
    public boolean inputsUnchanged() {
        for (Source source : sources.values())
            if (!source.unchangedOnDisk()) return false;
        return true;
    }

    public Optional<Location> addressOf(SourceCodePosition position) {
        Source source = sources.get(normalize(Path.of(position.fileName)));
        if (source == null || source.offset(position) < 0) return Optional.empty();
        int start = source.lineStarts[position.line - 1];
        int end = source.lineEnd(position.line);
        return navigate(projection -> {
            Entry entry = uniqueEntry(projection,
                    candidate -> candidate.source == source && candidate.startOffset < end && start < candidate.endOffset);
            if (entry != null) return entry;
            Entry target = projection.labelTargets.getOrDefault(source, Map.of()).get(position.line);
            return live(target) ? target : null;
        });
    }

    public Optional<Location> sourceAt(int address) {
        if (address < 0 || address >= addressSpaceSize) return Optional.empty();
        return navigate(projection -> uniqueEntry(projection,
                entry -> entry.annotation.start <= address && address < entry.annotation.end));
    }

    private Optional<Location> navigate(Function<Projection, Entry> findEntry) {
        if (!sameLayout() || !inputsUnchanged()) return Optional.empty();
        for (int attempt = 0; attempt < MAX_CAPTURE_ATTEMPTS; attempt++) {
            long annotationRevision = annotations.revision();
            long memoryRevision = session.memoryRevision();
            if (memoryRevision < 0) return Optional.empty();
            Entry entry = findEntry.apply(currentProjection(annotationRevision));
            if (memoryRevision != session.memoryRevision()) return Optional.empty();
            if (annotations.revision() == annotationRevision)
                return entry == null ? Optional.empty() : Optional.of(entry.location);
        }
        return Optional.empty();
    }

    private Entry uniqueEntry(Projection projection, Predicate<Entry> accepts) {
        Entry match = null;
        for (Entry entry : projection.entries) {
            if (!accepts.test(entry) || !live(entry)) continue;
            if (match != null) return null;
            match = entry;
        }
        return match;
    }

    public Set<Integer> foldBoundaries() {
        if (!sameLayout() || !inputsUnchanged()) return Set.of();
        for (int attempt = 0; attempt < MAX_CAPTURE_ATTEMPTS; attempt++) {
            long annotationRevision = annotations.revision();
            long memoryRevision = session.memoryRevision();
            if (memoryRevision < 0) return Set.of();
            Set<Integer> addresses = new HashSet<>();
            for (Map<Integer, Entry> targets : currentProjection(annotationRevision).labelTargets.values())
                for (Entry target : targets.values())
                    if (live(target)) addresses.add(target.location.address);
            if (memoryRevision != session.memoryRevision()) continue;
            if (annotations.revision() == annotationRevision) return Set.copyOf(addresses);
        }
        return Set.of();
    }

    private Projection currentProjection(long annotationRevision) {
        Projection cached = cachedProjection;
        if (cached != null && cached.annotationRevision == annotationRevision) return cached;
        Projection current = project(annotationRevision, false);
        if (annotations.revision() == annotationRevision) cachedProjection = current;
        return current;
    }

    private void collectLabelTargets(Projection projection) {
        Map<Source, NavigableMap<Integer, List<Entry>>> lines = new HashMap<>();
        for (Entry entry : projection.entries)
            lines.computeIfAbsent(entry.source, source -> new TreeMap<>())
                    .computeIfAbsent(entry.location.position.line, line -> new ArrayList<>()).add(entry);
        lines.forEach((source, sourceLines) -> collectLabelTargets(source, sourceLines, projection));
    }

    private void collectLabelTargets(Source source, NavigableMap<Integer, List<Entry>> lines, Projection projection) {
        for (Token token : source.tokens) {
            if (token.getType() != Token.LABEL || !token.getText().endsWith(":")) continue;
            int line = source.lineAt(token.getOffset());
            if (line < 1) continue;
            Entry entry = labelTarget(source, lines, token, line);
            if (entry != null) projection.labelTargets.computeIfAbsent(source, key -> new HashMap<>()).put(line, entry);
        }
    }

    private Entry labelTarget(Source source, NavigableMap<Integer, List<Entry>> lines, Token token, int line) {
        Map.Entry<Integer, List<Entry>> next = lines.ceilingEntry(line);
        if (next == null || next.getValue().size() != 1) return null;
        Entry candidate = next.getValue().get(0);
        if (next.getKey() == line) return candidate;
        int from = token.getOffset() + token.getText().length();
        return source.onlyCommentsOrWhitespace(from, candidate.startOffset) ? candidate : null;
    }

    private boolean sameLayout() {
        return memory != null && annotations != null && session != null
                && session.isCurrentMemoryImage(addressSpaceSize, memoryImageRevision);
    }

    private boolean live(Entry entry) {
        return entry != null && sameLayout()
                && annotations.get(entry.annotation.ownerId, entry.annotation.entryId) == entry.annotation;
    }

    public static final class Location {
        public final int address;
        public final SourceCodePosition position;
        public final boolean instruction;

        private Location(int address, SourceCodePosition position, boolean instruction) {
            this.address = address;
            this.position = position;
            this.instruction = instruction;
        }
    }

    private static final class Entry {
        final Location location;
        final MemoryAnnotations.Entry annotation;
        final Source source;
        final int startOffset;
        final int endOffset;

        Entry(MemoryAnnotations.Entry annotation, Source source, int offset) {
            this.annotation = annotation;
            this.source = source;
            Token token = source.tokenAt(offset);
            startOffset = offset;
            endOffset = token == null ? source.text.offsetByCodePoints(offset, 1) : offset + token.getText().length();
            location = new Location(annotation.start, source.position(offset), token != null && token.getType() == Token.RESERVED);
        }
    }

    private static final class Projection {
        final long annotationRevision;
        final List<Entry> entries = new ArrayList<>();
        final Map<Source, Map<Integer, Entry>> labelTargets = new HashMap<>();
        Path missingSource;

        Projection(long annotationRevision) {
            this.annotationRevision = annotationRevision;
        }
    }

    /** One compiler input. Offsets are UTF-16 indices, lines are 1-based. */
    private static final class Source {
        final Path path;
        final String text;
        final List<Token> tokens;
        private final String normalizedText;
        private final int[] lineStarts;
        private volatile BasicFileAttributes stamp;

        Source(Compiler compiler, Path path, String text) {
            this.path = path;
            this.text = text;
            normalizedText = normalizeLineEndings(text);
            tokens = analyze(compiler, text);
            lineStarts = IntStream.concat(IntStream.of(0),
                    IntStream.range(0, text.length()).filter(i -> text.charAt(i) == '\n').map(i -> i + 1)).toArray();
        }

        void validateOnDisk() throws IOException {
            if (!refreshStamp()) throw new IOException("Source changed since compilation: " + path);
        }

        boolean unchangedOnDisk() {
            try {
                return refreshStamp();
            } catch (IOException e) {
                return false;
            }
        }

        private boolean refreshStamp() throws IOException {
            // Read the stamp first so a later lookup can detect a write racing the read.
            BasicFileAttributes current = Files.readAttributes(path, BasicFileAttributes.class);
            BasicFileAttributes previous = stamp;
            if (previous != null && previous.size() == current.size()
                    && previous.lastModifiedTime().equals(current.lastModifiedTime())) return true;
            if (!Files.readString(path).equals(text)) return false;
            stamp = current;
            return true;
        }

        private static List<Token> analyze(Compiler compiler, String text) {
            if (compiler != null) {
                try {
                    LexicalAnalyzer lexer = compiler.createLexer();
                    if (lexer != null) return lexer.analyze(text).stream()
                            .sorted(Comparator.comparingInt(Token::getOffset))
                            .collect(Collectors.toUnmodifiableList());
                } catch (RuntimeException ignored) {
                    // Optional semantic editing support must not disable exact source mappings.
                }
            }
            return List.of();
        }

        /** Editors normalize CRLF on load; compiler offsets and provenance retain the raw text. */
        boolean sameContent(String editorText) {
            return editorText != null && normalizedText.equals(normalizeLineEndings(editorText));
        }

        private static String normalizeLineEndings(String value) {
            return value.indexOf('\r') < 0 ? value : value.replace("\r\n", "\n");
        }

        private int lineEnd(int line) {
            int end = line == lineStarts.length ? text.length() : lineStarts[line] - 1;
            if (end > lineStarts[line - 1] && text.charAt(end - 1) == '\r') end--;
            return end;
        }

        int offset(SourceCodePosition position) {
            int line = position.line;
            if (line < 1 || line > lineStarts.length || position.column < 0) return -1;
            int start = lineStarts[line - 1];
            return position.column < text.codePointCount(start, lineEnd(line))
                    ? text.offsetByCodePoints(start, position.column) : -1;
        }

        int lineAt(int offset) {
            if (offset < 0 || offset >= text.length()) return -1;
            int index = Arrays.binarySearch(lineStarts, offset);
            return index < 0 ? -index - 1 : index + 1;
        }

        SourceCodePosition position(int offset) {
            int line = lineAt(offset);
            return SourceCodePosition.of(line, text.codePointCount(lineStarts[line - 1], offset), path.toString());
        }

        private Token tokenAt(int offset) {
            for (int i = firstTokenAtOrAfter(offset); i < tokens.size() && tokens.get(i).getOffset() == offset; i++) {
                Token token = tokens.get(i);
                String tokenText = token.getText();
                if (!tokenText.isEmpty() && token.getType() != Token.EOF && text.startsWith(tokenText, offset)) return token;
            }
            return null;
        }

        boolean onlyCommentsOrWhitespace(int from, int to) {
            if (from < 0 || to < from || to > text.length()) return false;
            int cursor = from;
            for (int i = firstTokenAtOrAfter(from); i < tokens.size() && tokens.get(i).getOffset() <= to; i++) {
                Token token = tokens.get(i);
                int start = token.getOffset(), end = start + token.getText().length();
                if (start >= cursor && end <= to && token.getType() == Token.COMMENT) {
                    if (!text.substring(cursor, start).isBlank()) return false;
                    cursor = end;
                }
            }
            return text.substring(cursor, to).isBlank();
        }

        private int firstTokenAtOrAfter(int offset) {
            int low = 0, high = tokens.size();
            while (low < high) {
                int middle = (low + high) >>> 1;
                if (tokens.get(middle).getOffset() < offset) low = middle + 1;
                else high = middle;
            }
            return low;
        }
    }
}
