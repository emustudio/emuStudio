/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.visitors;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.AssemblyException;
import net.emustudio.plugins.compiler.asm.AssemblyResult;
import net.emustudio.plugins.compiler.asm.CompileError;
import net.emustudio.plugins.compiler.asm.DeferredSource;
import net.emustudio.plugins.compiler.asm.DeferredSource.SourceStatement;
import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.SaveRequest;
import net.emustudio.plugins.compiler.asm.ast.Evaluated;
import net.emustudio.plugins.compiler.asm.ast.NameSpace;
import net.emustudio.plugins.compiler.asm.ast.Node;
import net.emustudio.plugins.compiler.asm.ast.data.DataAlign;
import net.emustudio.plugins.compiler.asm.ast.data.DataDS;
import net.emustudio.plugins.compiler.asm.ast.data.DataIncbin;
import net.emustudio.plugins.compiler.asm.ast.expr.ExprId;
import net.emustudio.plugins.compiler.asm.ast.expr.ExprString;
import net.emustudio.plugins.compiler.asm.ast.pseudo.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.*;

import static net.emustudio.plugins.compiler.asm.CompileError.*;

/**
 * Executes active source in order and stages one assembly pass at a time.
 */
public final class SourceAssembler extends EvaluateExprVisitor {
    private static final int MAX_ITERATIONS = 100_000;
    private static final int ADDRESS_SPACE_SIZE = 0x10000;

    private final Dialect dialect;
    private final AssemblyInput input;
    private final boolean prl;
    private final Map<Path, List<SourceStatement>> sources = new HashMap<>();
    private final Set<SourceStatement> executedSites = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Deque<Path> includedFiles = new ArrayDeque<>();
    private final Deque<String> macroCalls = new ArrayDeque<>();
    private final Map<String, Evaluated> values = new HashMap<>();
    private final Map<String, Macro> macros = new HashMap<>();
    private final Map<String, Macro> forwardMacroReads = new HashMap<>();
    private final Map<String, Boolean> symbols = new HashMap<>();
    private final Set<String> repeatCounters = new HashSet<>();
    private final Set<String> macroParameters = new HashSet<>();
    private final Set<String> definedParameterNames = new HashSet<>();
    private final Set<CompilerMessage> warnings = new LinkedHashSet<>();
    private final Set<SourceCodePosition> pendingExpressions = new LinkedHashSet<>();
    private final Map<CompilerMessage, String> unknownNames = new LinkedHashMap<>();
    private final Set<CompilerMessage> failures = new LinkedHashSet<>();
    private final Set<CompilerMessage> failedAssertions = new LinkedHashSet<>();
    private final List<SaveRequest> saves = new ArrayList<>();
    private final Set<Path> inputFiles = new HashSet<>();
    private Map<String, Evaluated> previousValues = Map.of();
    private Map<String, Macro> previousMacros = Map.of();
    private long deferred;
    private SourceStatement statement;
    private Path sourcePath;
    private int iterations;
    private int repeatDepth;
    private boolean ended;
    private boolean displaced;
    private Integer loadAddress;
    private AssemblyOutput output;

    public SourceAssembler(Dialect dialect, List<Path> includePaths, boolean prl) {
        this.dialect = Objects.requireNonNull(dialect);
        this.input = new AssemblyInput(includePaths);
        this.prl = prl;
    }

    /**
     * Assembles a source file.
     *
     * @param input source file
     * @return result; nothing is written yet
     * @throws AssemblyException with all errors which the last pass found
     * @throws IOException       if the source file cannot be read
     */
    public AssemblyResult assemble(Path input) throws IOException {
        List<SourceStatement> source = readSource(input);
        Path identity = input.toRealPath();
        sources.put(input.toAbsolutePath().normalize(), source);
        Set<List<Map<String, ?>>> earlierSnapshots = new HashSet<>();
        int knownSymbols = 0;
        for (int pass = 1; ; pass++) {
            beginPass(input);
            includedFiles.push(identity);
            execute(source);
            includedFiles.pop();
            throwIfAny(failures);
            boolean stable = !env.forwardValuesChanged(values) && forwardMacroReads.entrySet().stream()
                    .allMatch(entry -> entry.getValue().equals(macros.get(entry.getKey())));
            if (pendingExpressions.isEmpty() && stable) {
                checkPassErrors();
                output.checkRelocation();
                throwIfAny(failedAssertions);
                return new AssemblyResult(output.image, output.annotations, warnings, saves, inputFiles);
            }
            int resolvedSymbols = (int) values.values().stream().filter(Objects::nonNull).count() + macros.size();
            if (resolvedSymbols > knownSymbols) {
                earlierSnapshots.clear();
                knownSymbols = resolvedSymbols;
            }
            // Each unresolved dependency can require a replay. Repeated execution of the same
            // source cannot keep adding passes when all the same sites have been visited.
            if (pass > executedSites.size() + 1 || !earlierSnapshots.add(snapshot())) {
                if (stable) {
                    unknownNames.forEach((error, name) -> {
                        if (!symbols.containsKey(name) && !macros.containsKey(name)) {
                            failures.add(error);
                        }
                    });
                    checkPassErrors();
                }
                SourceCodePosition failure = pendingExpressions.stream()
                        .min(Comparator.comparing((SourceCodePosition position) -> position.getFile())
                                .thenComparingInt(position -> position.getLine()).thenComparingInt(position -> position.getColumn()))
                        .orElse(new SourceCodePosition(input, 1, 0));
                throw new CompileException("Ambiguous expression or circular layout dependency", failure);
            }
            previousValues = new HashMap<>(values);
            previousMacros = new HashMap<>(macros);
        }
    }

    private List<Map<String, ?>> snapshot() {
        Map<String, Object> symbols = new HashMap<>();
        values.forEach((name, value) -> symbols.put(name, snapshotValue(value)));
        return List.of(symbols, Map.copyOf(macros));
    }

    private Object snapshotValue(Evaluated value) {
        if (value == null) {
            return null;
        }
        long numeric = ((long) value.value << 1) | (value.isAddress ? 1 : 0);
        return prl ? List.of(numeric, value.relocation) : numeric;
    }

    private void checkPassErrors() {
        for (CompileError error : env.getErrors()) {
            failures.add(new CompilerMessage(CompilerMessage.Type.ERROR, error.msg, error.position));
        }
        throwIfAny(failures);
    }

    private static void throwIfAny(Set<CompilerMessage> errors) {
        if (!errors.isEmpty()) {
            throw new AssemblyException(errors);
        }
    }

    private List<SourceStatement> readSource(Path file) throws IOException {
        // Unlike Files.readString(), this accepts malformed characters. They can be in comments.
        return DeferredSource.scan(file, new String(Files.readAllBytes(file), StandardCharsets.UTF_8), dialect);
    }

    private void beginPass(Path input) {
        env = new NameSpace(previousValues, prl);
        values.clear();
        macros.clear();
        forwardMacroReads.clear();
        symbols.clear();
        repeatCounters.clear();
        macroParameters.clear();
        definedParameterNames.clear();
        warnings.clear();
        saves.clear();
        inputFiles.clear();
        inputFiles.add(input);
        pendingExpressions.clear();
        unknownNames.clear();
        failures.clear();
        failedAssertions.clear();
        deferred = 0;
        sourcePath = input;
        currentAddress = 0;
        loadAddress = 0;
        displaced = false;
        doNotEvaluateCurrentAddress = false;
        iterations = 0;
        repeatDepth = 0;
        ended = false;
        output = new AssemblyOutput(env, prl);
    }

    private void execute(List<SourceStatement> statements) {
        SourceStatement outerStatement = statement;
        try {
            for (SourceStatement next : statements) {
                if (ended) {
                    break;
                }
                statement = next;
                executedSites.add(next);
                try {
                    Node node = next.parse(failures::add);
                    if (node != null) {
                        executeNode(node);
                    }
                } catch (CompileException e) {
                    // The pass goes on only to find other errors.
                    failures.add(new CompilerMessage(CompilerMessage.Type.ERROR, e.getMessage(), e.getPosition().orElse(next.position)));
                    deferLayout();
                }
                ended |= next.kind == DeferredSource.Kind.END;
            }
        } finally {
            statement = outerStatement;
        }
    }

    private void executeNode(Node node) {
        Integer start = loadAddress;
        int logicalStart = currentAddress;
        long pending = deferred;
        int errorCount = env.getErrors().size();
        node.accept(this);
        if (start != null && loadAddress != null && !doNotEvaluateCurrentAddress && loadAddress > start
                && !(node instanceof PseudoLabel || node instanceof PseudoIf || node instanceof PseudoRepeat
                || node instanceof PseudoMacroCall || node instanceof PseudoOrg || node instanceof PseudoInclude
                || node instanceof PseudoMacroDef) && pending == deferred && errorCount == env.getErrors().size()) {
            output.emit(node, statement, start, logicalStart, loadAddress);
        }
    }

    @Override
    public void visit(PseudoOrg node) {
        if (node.kind == PseudoOrg.Kind.ENT) {
            if (!displaced) {
                error(unmatchedEnt(node));
                return;
            }
            displaced = false;
            doNotEvaluateCurrentAddress = loadAddress == null;
            if (loadAddress != null) {
                currentAddress = loadAddress;
            }
            return;
        }
        if (node.kind == PseudoOrg.Kind.DISP && displaced) {
            warn(node, "Nested DISP ignored");
            return;
        }
        if (node.kind == PseudoOrg.Kind.ORG && displaced) {
            warn(node, "ORG inside DISP changes only the logical address");
        }
        Evaluated origin = evaluate(node.getChild(0));
        output.requireInvariant(origin, "origin");
        if (origin != null && (origin.value < 0 || origin.value >= ADDRESS_SPACE_SIZE)) {
            error(valueOutOfBounds(node, 0, ADDRESS_SPACE_SIZE - 1));
            origin = null;
        }
        displaced |= node.kind == PseudoOrg.Kind.DISP;
        doNotEvaluateCurrentAddress = origin == null;
        if (origin != null) {
            currentAddress = origin.value;
        }
        if (!displaced) {
            loadAddress = origin == null ? null : origin.value;
        }
    }

    @Override
    protected void advance(Node node, int bytes) {
        if (bytes <= 0) {
            return;
        }
        if (!doNotEvaluateCurrentAddress) {
            if (currentAddress < 0 || bytes > ADDRESS_SPACE_SIZE - currentAddress) {
                error(addressSpaceExceeded(node, "logical"));
                doNotEvaluateCurrentAddress = true;
            } else {
                currentAddress += bytes;
            }
        }
        if (loadAddress != null) {
            if (loadAddress < 0 || bytes > ADDRESS_SPACE_SIZE - loadAddress) {
                error(addressSpaceExceeded(node, "physical"));
                loadAddress = null;
            } else {
                loadAddress += bytes;
            }
        }
    }

    private void deferLayout() {
        doNotEvaluateCurrentAddress = true;
        loadAddress = null;
    }

    @Override
    public void visit(PseudoIf node) {
        Evaluated value = evaluate(node.getChild(0).getChild(0));
        output.requireInvariant(value, "IF condition");
        if (value == null) {
            deferLayout();
        } else if (value.value != 0) {
            execute(statement.body());
        } else if (!macros.containsKey("else")) {
            // Without this check, the source looks as if ELSE worked.
            statement.body().stream().filter(next -> next.startsWith("else")).forEach(next -> failures.add(
                    new CompilerMessage(CompilerMessage.Type.ERROR, "ELSE is not supported", next.position)));
        }
    }

    @Override
    public void visit(PseudoRepeat node) {
        Node operand = node.getChild(0);
        if (mentionsFutureName(operand)) {
            if (!doNotEvaluateCurrentAddress && failures.isEmpty()) {
                throw new CompileException("Forward reference in DUP/REPT count", operand.position);
            }
            defer(operand);
            deferLayout();
            return;
        }
        Evaluated count = evaluate(operand);
        output.requireInvariant(count, "repeat count");
        if (count == null) {
            deferLayout();
            return;
        }
        if (count.value < 0) {
            error(directiveError(node, "Repeat count must be nonnegative"));
            deferLayout();
            return;
        }
        List<SourceStatement> body = statement.body();
        repeatDepth++;
        try {
            for (int index = 0; index < count.value && !ended; index++) {
                if (iterations == MAX_ITERATIONS) {
                    throw new CompileException("Repeat iteration limit exceeded (" + MAX_ITERATIONS + ")", node.position);
                }
                iterations++;
                if (node.counter != null) {
                    repeatCounters.add(node.counter.toLowerCase(Locale.ENGLISH));
                    define(node, node.counter, new Evaluated(node.position, index), true);
                }
                execute(body);
            }
        } finally {
            repeatDepth--;
        }
    }

    private boolean mentionsFutureName(Node node) {
        if (node instanceof ExprId && !env.isDefined(((ExprId) node).id.toLowerCase(Locale.ENGLISH))) {
            return true;
        }
        return node.getChildren().stream().anyMatch(this::mentionsFutureName);
    }

    @Override
    public void visit(PseudoLabel node) {
        Evaluated label = node.eval(getCurrentAddress(), env);
        define(node, node.label, label, false);
        if (loadAddress != null && loadAddress >= 0 && loadAddress < ADDRESS_SPACE_SIZE) {
            String comment = node.getChildrenCount() == 0 ? statement.comment() : "";
            output.annotations.addLabel(loadAddress, node.label, comment, node.position);
        }
        for (Node child : node.getChildren()) {
            executeNode(child);
        }
    }

    @Override
    public void visit(PseudoEqu node) {
        define(node, node.id, evaluate(node.getChild(0)), false);
    }

    @Override
    public void visit(PseudoVar node) {
        define(node, node.id, evaluate(node.getChild(0)), true);
    }

    private void define(Node node, String name, Evaluated value, boolean mutable) {
        String id = name.toLowerCase(Locale.ENGLISH);
        Boolean old = symbols.putIfAbsent(id, mutable);
        if ((old != null && (!old || !mutable)) || definedParameterNames.contains(id)) {
            throw new CompileException("Already declared: " + name, node.position);
        }
        env.put(id, value);
        if (old == null || repeatCounters.contains(id)) {
            values.put(id, value);
        }
    }

    @Override
    public void visit(PseudoMacroDef node) {
        if (repeatDepth > 0) {
            throw new CompileException("Macro definitions are not allowed inside DUP/REPT", node.position);
        }
        String id = node.id.toLowerCase(Locale.ENGLISH);
        Set<String> names = new LinkedHashSet<>();
        for (Node parameter : node.getChildren()) {
            ExprId name = (ExprId) parameter.getChild(0);
            String key = name.id.toLowerCase(Locale.ENGLISH);
            if (!names.add(key) || key.equals(id) || symbols.containsKey(key) || macros.containsKey(key)
                    || macroParameters.contains(key)) {
                throw new CompileException("Already declared: " + name.id, parameter.position);
            }
        }
        if (definedParameterNames.contains(id) || macros.putIfAbsent(id, new Macro(List.copyOf(names), statement)) != null) {
            throw new CompileException("Already declared: " + node.id, node.position);
        }
        definedParameterNames.addAll(names);
    }

    @Override
    public void visit(PseudoMacroCall node) {
        String id = node.id.toLowerCase(Locale.ENGLISH);
        Macro macro = macros.get(id);
        if (macro == null) {
            macro = previousMacros.get(id);
            if (macro != null) {
                forwardMacroReads.put(id, macro);
            }
        }
        if (macro == null) {
            unknownNames.put(new CompilerMessage(CompilerMessage.Type.ERROR, "Not defined: " + node.id, node.position), id);
            defer(node);
            deferLayout();
            return;
        }
        if (macroCalls.contains(id)) {
            throw new CompileException("Recursive macro call: " + node.id, node.position);
        }
        if (node.getChildrenCount() != macro.parameters.size()) {
            throw new CompileException("Macro call arguments do not match with defined parameters", node.position);
        }
        Map<String, Evaluated> arguments = new HashMap<>();
        for (int index = 0; index < macro.parameters.size(); index++) {
            arguments.put(macro.parameters.get(index), evaluate(node.getChild(index).getChild(0)));
        }
        Set<String> savedParameters = new HashSet<>(macroParameters);
        macroParameters.addAll(arguments.keySet());
        env.pushArguments(arguments);
        macroCalls.push(id);
        try {
            execute(macro.definition.body());
        } finally {
            macroCalls.pop();
            env.popArguments();
            macroParameters.clear();
            macroParameters.addAll(savedParameters);
        }
    }

    @Override
    public void visit(PseudoInclude node) {
        Path previous = sourcePath;
        try {
            Path resolved = input.resolve(sourcePath, node.filename, false);
            Path identity = resolved.toRealPath();
            inputFiles.add(resolved);
            if (includedFiles.contains(identity)) {
                throw new CompileException("Infinite include loop detected: " + resolved, node.position);
            }
            Path sourceKey = resolved.toAbsolutePath().normalize();
            List<SourceStatement> statements = sources.get(sourceKey);
            if (statements == null) {
                statements = readSource(resolved);
                sources.put(sourceKey, statements);
            }
            sourcePath = resolved;
            includedFiles.push(identity);
            try {
                execute(statements);
            } finally {
                includedFiles.pop();
                sourcePath = previous;
            }
        } catch (IOException | InvalidPathException e) {
            throw AssemblyInput.readFailure(node, node.filename, e);
        }
    }

    @Override
    public void visit(PseudoSave node) {
        int[] operands = new int[node.getChildrenCount()];
        for (int index = 0; index < operands.length; index++) {
            Evaluated value = evaluate(node.getChild(index));
            if (value == null) {
                return;
            }
            operands[index] = value.value;
        }
        saves.add(new SaveRequest(node.position, node.kind, node.filename, node.tapeName, operands));
    }

    @Override
    public void visit(PseudoAssert node) {
        Evaluated value = evaluate(node.getChild(0));
        if (value != null && value.value == 0) {
            failedAssertions.add(new CompilerMessage(CompilerMessage.Type.ERROR, node.message, node.position));
        }
    }

    @Override
    public void visit(DataAlign node) {
        Evaluated boundary = evaluate(node.getChild(0));
        output.requireInvariant(boundary, "ALIGN boundary");
        Evaluated fill = node.getChildrenCount() > 1 ? evaluate(node.getChild(1)) : new Evaluated(node.position, 0);
        if (boundary == null) {
            deferLayout();
            return;
        }
        int size = boundary.value;
        if (prl && size > 256) {
            output.recordRelocationFailure(new CompileException("PRL alignment cannot exceed one page", node.position));
        }
        if (size < 1 || size > 32768 || (size & (size - 1)) != 0) {
            error(directiveError(node, "ALIGN boundary must be a power of two in 1..32768"));
            deferLayout();
            return;
        }
        if (fill != null && (fill.value < 0 || fill.value > 255)) {
            error(directiveError(node.getChild(1), "ALIGN fill must be an unsigned byte"));
        }
        if (!doNotEvaluateCurrentAddress) {
            node.setAddress(currentAddress);
            int padding = -currentAddress & (size - 1);
            node.setPadding(padding);
            if (fill != null && node.getChildrenCount() > 1) {
                node.replaceChild(node.getChild(1), List.of(fill));
            }
            advance(node, padding);
        } else {
            loadAddress = null;
        }
    }

    @Override
    public void visit(DataDS node) {
        Evaluated size = evaluate(node.getChild(0));
        output.requireInvariant(size, "reserve size");
        if (size == null) {
            deferLayout();
            return;
        }
        for (SourceCodePosition position : node.unknownEscapes()) {
            warnings.add(new CompilerMessage(CompilerMessage.Type.WARNING, "Unknown escape", position));
        }
        int capacity = Math.max(0, Math.min(size.value, 256));
        byte[] initializers = new byte[Math.min(capacity, node.getChildrenCount() - 1)];
        int fillCount = 0;
        for (int index = 1; index < node.getChildrenCount(); index++) {
            Node operand = node.getChild(index);
            if (operand instanceof ExprString) {
                String string = ((ExprString) operand).string;
                if (string.isEmpty()) {
                    warn(operand, "Empty string");
                }
                int needed = Math.min(capacity, fillCount + string.length());
                if (needed > initializers.length) {
                    initializers = Arrays.copyOf(initializers, needed);
                }
                for (int position = 0; position < string.length(); position++) {
                    if (fillCount < capacity) {
                        initializers[fillCount] = (byte) string.charAt(position);
                    }
                    fillCount++;
                }
            } else {
                Evaluated value = evaluate(operand);
                if (value != null) {
                    if (value.value < -256 || value.value > 255) {
                        warn(operand, "Value " + value.value + " is truncated to 8 bits");
                    }
                    if (fillCount < capacity) {
                        if (fillCount == initializers.length) {
                            initializers = Arrays.copyOf(initializers, Math.min(capacity, Math.max(1, fillCount * 2)));
                        }
                        initializers[fillCount] = (byte) value.value;
                        if (output.relocatesByte(value)) {
                            node.relocateInitializer(fillCount);
                        }
                    }
                    fillCount++;
                }
            }
            if (fillCount > 256) {
                throw new CompileException("Over 256 initializer bytes in BLOCK", operand.position);
            }
        }
        if (fillCount > size.value && node.getChildrenCount() > 1) {
            warn(node, "Initializer bytes exceed BLOCK size and are truncated");
        }
        if (size.value < 0) {
            warn(node, "Negative BLOCK moves PC backwards");
            if (!doNotEvaluateCurrentAddress) {
                long destination = (long) currentAddress + size.value;
                if (destination < Integer.MIN_VALUE) {
                    throw new CompileException("BLOCK moves the address out of range", node.position);
                }
                currentAddress = (int) destination;
            }
            if (loadAddress != null) {
                long destination = (long) loadAddress + size.value;
                if (destination < Integer.MIN_VALUE) {
                    throw new CompileException("BLOCK moves the address out of range", node.position);
                }
                loadAddress = (int) destination;
            }
        } else {
            node.setAddress(currentAddress);
            node.replaceChild(node.getChild(0), List.of(size));
            node.setInitializers(Arrays.copyOf(initializers, Math.min(capacity, fillCount)));
            advance(node, size.value);
        }
    }

    @Override
    public void visit(DataIncbin node) {
        Evaluated offset = evaluate(node.getChild(0));
        Evaluated length = node.getChildrenCount() == 2 ? evaluate(node.getChild(1)) : null;
        output.requireInvariant(offset, "INCBIN offset");
        output.requireInvariant(length, "INCBIN length");
        if (offset == null || (node.getChildrenCount() == 2 && length == null)) {
            deferLayout();
            return;
        }
        byte[] bytes = input.readBinary(sourcePath, node, offset.value, length == null ? null : length.value, inputFiles);
        if (bytes.length == 0) {
            warn(node, "Requested to include no data (length=0)");
        } else {
            node.setAddress(currentAddress);
            node.setBytes(bytes);
            advance(node, bytes.length);
        }
    }

    private Evaluated evaluate(Node operand) {
        Evaluated value = operand.eval(getCurrentAddress(), env);
        if (value == null) {
            defer(operand);
        }
        return value;
    }

    private void collectUnknownNames(Node node) {
        if (node instanceof ExprId) {
            String id = ((ExprId) node).id;
            String key = id.toLowerCase(Locale.ENGLISH);
            if (!env.isDefined(key)) {
                unknownNames.put(new CompilerMessage(CompilerMessage.Type.ERROR, "Not defined: " + id, node.position), key);
            }
        }
        node.getChildren().forEach(this::collectUnknownNames);
    }

    @Override
    protected void defer(Node node) {
        if (!(node instanceof PseudoMacroCall)) {
            collectUnknownNames(node);
        }
        pendingExpressions.add(node.position);
        deferred++;
    }

    private void warn(Node node, String message) {
        warnings.add(new CompilerMessage(CompilerMessage.Type.WARNING, message, node.position));
    }

    private static final class Macro {
        final List<String> parameters;
        final SourceStatement definition;

        Macro(List<String> parameters, SourceStatement definition) {
            this.parameters = parameters;
            this.definition = definition;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Macro && definition == ((Macro) other).definition;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(definition);
        }
    }
}
