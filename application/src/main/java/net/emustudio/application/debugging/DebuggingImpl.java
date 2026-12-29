/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.debugging.ExpressionException;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.debugging.ValueType;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.Immutable;
import net.jcip.annotations.ThreadSafe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Symbols, debugger columns and status entries of one computer. Plugins add them while they initialize; after
 * {@link #finishInitialization()} they are compiled and fixed.
 */
@ThreadSafe
public class DebuggingImpl implements Debugging {
    private static final int DEFAULT_ADDRESS_BITS = 16;

    private final MachineImpl machine;
    @GuardedBy("this")
    private final Map<String, Symbol<?>> symbols = new LinkedHashMap<>();
    @GuardedBy("this")
    private final List<Map.Entry<String, String>> columnSources = new ArrayList<>(DEFAULT_DEBUG_COLUMNS);
    @GuardedBy("this")
    private final List<String[]> statusSources = new ArrayList<>();
    @GuardedBy("this")
    private boolean initialized;
    @GuardedBy("this")
    private List<Column> columns = List.of();
    @GuardedBy("this")
    private List<StatusEntry> statusEntries = List.of();

    public DebuggingImpl(AnnotationStore annotations) {
        this.machine = new MachineImpl(Objects.requireNonNull(annotations));
    }

    /**
     * Connects the built-in symbols to the CPU. Called before plugins are initialized; without it, the computer has no
     * CPU.
     */
    public synchronized void attach(CPU cpu, CPUContext cpuContext) {
        checkNotInitialized();
        machine.attach(cpu, cpuContext);
    }

    /**
     * Compiles debugger columns and status entries. Called after all plugins are initialized.
     */
    public synchronized void finishInitialization() {
        checkNotInitialized();
        initialized = true;
        addWordsOfMemory();
        columns = columnSources.stream()
                .map(c -> new Column(c.getKey(), compileOrInvalid(c.getValue())))
                .collect(Collectors.toUnmodifiableList());
        statusEntries = statusSources.stream()
                .map(s -> new StatusEntry(s[0], s[1], compileOrInvalid(s[2])))
                .collect(Collectors.toUnmodifiableList());
    }

    /**
     * Adds reads of 16-bit and 32-bit numbers to a memory of bytes.
     */
    @GuardedBy("this")
    private void addWordsOfMemory() {
        Symbol<?> memory = symbols.get("mem");
        if (memory == null || !memory.getType().equals(ValueType.number(8))
                || memory.getParameters().size() != 1 || !memory.getParameters().get(0).isNumber()) {
            return;
        }
        for (int bytes : new int[]{2, 4}) {
            for (boolean bigEndian : new boolean[]{false, true}) {
                Symbol<Long> word = wordOfMemory(memory, bytes, bigEndian);
                symbols.putIfAbsent(word.getName(), word);
            }
        }
    }

    private static Symbol<Long> wordOfMemory(Symbol<?> memory, int bytes, boolean bigEndian) {
        ValueType<?> address = memory.getParameters().get(0);
        int bits = 8 * bytes;
        return Symbol.function(
                "mem" + bits + (bigEndian ? "be" : ""),
                bits + "-bit number at the address (" + (bigEndian ? "big" : "little") + " endian)",
                ValueType.number(bits), List.of(address), arguments -> {
                    long value = 0;
                    for (int i = 0; i < bytes; i++) {
                        long next = address.truncate(arguments.number(0) + (bigEndian ? i : bytes - 1 - i));
                        value = (value << 8) | memory.getNumber(new AddressArgument(next));
                    }
                    return value;
                }
        );
    }

    @Override
    public synchronized void register(Symbol<?> symbol) {
        Objects.requireNonNull(symbol);
        checkNotInitialized();
        String name = symbol.getName();
        if (Builtin.byName(name).isPresent()) {
            throw new IllegalArgumentException("Symbol '" + name + "' is built in");
        }
        if (symbols.containsKey(name)) {
            throw new IllegalArgumentException("Symbol '" + name + "' is already registered");
        }
        symbols.put(name, symbol);
    }

    @Override
    public synchronized void clearDebugColumns() {
        checkNotInitialized();
        columnSources.clear();
    }

    @Override
    public synchronized void addDebugColumn(String title, String expression) {
        Objects.requireNonNull(title);
        Objects.requireNonNull(expression);
        checkNotInitialized();
        columnSources.add(Map.entry(title, expression));
    }

    @Override
    public synchronized void addStatusEntry(String group, String label, String expression) {
        Objects.requireNonNull(group);
        Objects.requireNonNull(label);
        Objects.requireNonNull(expression);
        checkNotInitialized();
        statusSources.add(new String[]{group, label, expression});
    }

    @Override
    public CompiledExpression compile(String expression) throws ExpressionException {
        Objects.requireNonNull(expression);
        Map<String, Symbol<?>> known;
        synchronized (this) {
            known = Map.copyOf(symbols);
        }
        return CompiledExpression.valid(expression, ExpressionCompiler.compile(expression, known, machine), machine);
    }

    /**
     * @return compiled expression; if it is not valid, its evaluation shows the error
     */
    public CompiledExpression compileOrInvalid(String expression) {
        try {
            return compile(expression);
        } catch (ExpressionException e) {
            return CompiledExpression.invalid(expression, e);
        }
    }

    /**
     * @return columns of the debugger, in order; empty before {@link #finishInitialization()}
     */
    public synchronized List<Column> getDebugColumns() {
        return columns;
    }

    /**
     * @return entries of the status panel, in order; empty before {@link #finishInitialization()}
     */
    public synchronized List<StatusEntry> getStatusEntries() {
        return statusEntries;
    }

    /**
     * @return built-in symbols, then symbols of plugins
     */
    public synchronized List<SymbolHelp> getSymbols() {
        List<SymbolHelp> result = Arrays.stream(Builtin.values())
                .map(b -> new SymbolHelp(b.usage(), b.text ? "text" : "number", b.description))
                .collect(Collectors.toCollection(ArrayList::new));
        for (Symbol<?> symbol : symbols.values()) {
            String usage = symbol.isFunction()
                    ? symbol.getName() + symbol.getParameters().stream()
                    .map(ValueType::toString)
                    .collect(Collectors.joining(", ", "(", ")"))
                    : symbol.getName();
            result.add(new SymbolHelp(usage, symbol.getType().toString(), symbol.getDescription()));
        }
        return List.copyOf(result);
    }

    /**
     * @return symbols registered by plugins, in order
     */
    public synchronized List<Symbol<?>> getPluginSymbols() {
        return List.copyOf(symbols.values());
    }

    @GuardedBy("this")
    private void checkNotInitialized() {
        if (initialized) {
            throw new IllegalStateException("Plugins are already initialized");
        }
    }

    static String formatFrequency(double kHz) {
        if (Double.isNaN(kHz)) {
            return "N/A";
        } else if (Double.isInfinite(kHz)) {
            return "unlimited";
        } else if (kHz >= 1_000_000) {
            return String.format(Locale.ROOT, "%.2f GHz", kHz / 1_000_000);
        } else if (kHz >= 1_000) {
            return String.format(Locale.ROOT, "%.2f MHz", kHz / 1_000);
        }
        return String.format(Locale.ROOT, "%.2f kHz", kHz);
    }

    @Immutable
    private static final class AddressArgument implements Symbol.Arguments {
        private final long address;

        AddressArgument(long address) {
            this.address = address;
        }

        @Override
        public long number(int index) {
            return address;
        }

        @Override
        public String text(int index) {
            throw new IllegalStateException("The address is a number");
        }
    }

    @Immutable
    public static final class Column {
        private final String title;
        private final CompiledExpression expression;

        Column(String title, CompiledExpression expression) {
            this.title = title;
            this.expression = expression;
        }

        public String getTitle() {
            return title;
        }

        public CompiledExpression getExpression() {
            return expression;
        }
    }

    @Immutable
    public static final class StatusEntry {
        private final String group;
        private final String label;
        private final CompiledExpression expression;

        StatusEntry(String group, String label, CompiledExpression expression) {
            this.group = group;
            this.label = label;
            this.expression = expression;
        }

        public String getGroup() {
            return group;
        }

        public String getLabel() {
            return label;
        }

        public CompiledExpression getExpression() {
            return expression;
        }

        /**
         * @param running whether the CPU runs; then only entries which use just {@code state} and {@code freq} have a value
         * @return value at the current instruction
         */
        public Evaluation evaluate(boolean running) {
            return (!running || expression.isLive()) ? expression.evaluateCurrent() : Evaluation.BLANK;
        }
    }

    /**
     * Description of a symbol for users.
     */
    @Immutable
    public static final class SymbolHelp {
        private final String usage;
        private final String type;
        private final String description;

        SymbolHelp(String usage, String type, String description) {
            this.usage = usage;
            this.type = type;
            this.description = description;
        }

        public String getUsage() {
            return usage;
        }

        public String getType() {
            return type;
        }

        public String getDescription() {
            return description;
        }
    }

    @ThreadSafe
    private static final class MachineImpl implements Machine {
        private final AnnotationStore annotations;
        private volatile CPUContext cpuContext;
        private volatile int addressSpaceSize;
        private volatile int addressBits = DEFAULT_ADDRESS_BITS;

        MachineImpl(AnnotationStore annotations) {
            this.annotations = annotations;
        }

        void attach(CPU cpu, CPUContext cpuContext) {
            this.addressSpaceSize = cpu.getAddressSpaceSize();
            this.addressBits = Math.max(1, 32 - Integer.numberOfLeadingZeros(Math.max(1, addressSpaceSize - 1)));
            this.cpuContext = Objects.requireNonNull(cpuContext);
        }

        @Override
        public int addressBits() {
            return addressBits;
        }

        @Override
        public long pc() {
            return Integer.toUnsignedLong(context().getInstructionLocation());
        }

        @Override
        public String state() {
            return String.valueOf(context().getRunState());
        }

        @Override
        public String frequency() {
            return formatFrequency(context().getMeasuredFrequencyKHz());
        }

        @Override
        public Optional<DecodedInstruction> tryDecode(long address) {
            CPUContext context = context();
            if (address < 0 || address > Integer.MAX_VALUE) {
                return Optional.empty();
            }
            try {
                return Optional.of(context.getDecoder().decode((int) address));
            } catch (InvalidInstructionException | IndexOutOfBoundsException e) {
                return Optional.empty();
            } catch (RuntimeException e) {
                throw new EvaluationException("decoder failed: " + e.getMessage());
            }
        }

        @Override
        public long next(long address) {
            long length = decode(address).getLength();
            return Long.remainderUnsigned(address + length, Integer.toUnsignedLong(addressSpaceSize));
        }

        @Override
        public String annotations(long address, Annotations.Kind kind, String separator) {
            if (address < 0 || address >= Integer.MAX_VALUE) {
                return "";
            }
            int location = (int) address;
            return annotations.get(location, location + 1).stream()
                    .filter(a -> a.getKind() == kind && !a.getText().isBlank())
                    .map(Annotation::getText)
                    .collect(Collectors.joining(separator));
        }

        private CPUContext context() {
            CPUContext context = cpuContext;
            if (context == null) {
                throw new EvaluationException("no CPU");
            }
            return context;
        }
    }
}
