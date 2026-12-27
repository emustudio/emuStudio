/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation.debugger;

import net.emustudio.emulib.plugin.debugger.Debugging;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;

import java.util.*;

/**
 * Observed control flow used by the listing and repeated-instruction folding. Only an explicit successful CPU
 * reset clears observations.
 */
public final class FlowAnalysis {
    private static final int MAX_CACHED_BLOCKS = 4096;
    private static final int MAX_CACHED_STEPS = 16384;
    private final NavigableMap<Integer, DecodedInstruction> instructions = new TreeMap<>();
    private final Map<Integer, Set<Integer>> successors = new TreeMap<>();
    private final Map<Integer, Set<Integer>> predecessors = new TreeMap<>();
    // Reuse immutable block and step facts until any executed instruction changes the current code facts.
    private final Map<Debugging.Block, Long> mergedBlocks = new IdentityHashMap<>();
    private final Map<DecodedInstruction, MergedStep> mergedSteps = new IdentityHashMap<>();
    private long revision, generation;

    FlowAnalysis() {
    }

    /**
     * Presentation equality, independent of CPU opcodes or instruction classifications.
     */
    public static boolean identicalAdjacentInstructions(DecodedInstruction before, DecodedInstruction next) {
        return before != null && next != null
                && (long) before.address() + before.length() == next.address() && before.length() == next.length()
                && !next.mnemonic().isBlank() && before.mnemonic().equals(next.mnemonic())
                && !next.encoding().isBlank() && before.encoding().equals(next.encoding());
    }

    synchronized void executed(DecodedInstruction instruction, OptionalInt nextAddress) {
        revision++;
        int next = nextAddress.orElse(-1);
        MergedStep merged = mergedSteps.get(instruction);
        if (merged != null && merged.generation == generation && merged.next == next) return;
        putInstruction(instruction);
        if (next >= 0) addEdge(instruction.address(), next);
        if (merged == null) {
            if (mergedSteps.size() >= MAX_CACHED_STEPS) mergedSteps.clear();
            merged = new MergedStep();
            mergedSteps.put(instruction, merged);
        }
        merged.generation = generation;
        merged.next = next;
    }

    /**
     * A compact block supplies executed facts, not an instruction ordering to infer edges from.
     */
    synchronized void executed(Debugging.Block block) {
        revision++;
        Long merged = mergedBlocks.get(block);
        if (merged != null && merged == generation) return;
        for (DecodedInstruction instruction : block.instructions()) putInstruction(instruction);
        for (Debugging.Block.Transition transition : block.transitions()) addEdge(transition.from(), transition.to());
        if (merged == null && mergedBlocks.size() >= MAX_CACHED_BLOCKS) mergedBlocks.clear();
        mergedBlocks.put(block, generation);
    }

    private void putInstruction(DecodedInstruction instruction) {
        DecodedInstruction previous = instructions.get(instruction.address());
        if (previous == null || previous.length() != instruction.length()
                || !previous.mnemonic().equals(instruction.mnemonic())
                || !previous.encoding().equals(instruction.encoding())) {
            instructions.put(instruction.address(), instruction);
            generation++;
        }
    }

    private void addEdge(int from, int to) {
        successors.computeIfAbsent(from, ignored -> new TreeSet<>()).add(to);
        predecessors.computeIfAbsent(to, ignored -> new TreeSet<>()).add(from);
    }

    public synchronized void reset() {
        revision++;
        instructions.clear();
        successors.clear();
        predecessors.clear();
        mergedBlocks.clear();
        mergedSteps.clear();
        generation = 0;
    }

    public synchronized long revision() {
        return revision;
    }

    /**
     * Address runs of identical adjacent instructions joined by a single observed fall-through.
     */
    public synchronized List<List<Integer>> instructionRuns() {
        List<List<Integer>> runs = new ArrayList<>();
        Integer previous = null;
        List<Integer> run = null;
        for (Map.Entry<Integer, DecodedInstruction> entry : instructions.entrySet()) {
            int address = entry.getKey();
            Set<Integer> in = predecessors.get(address), out = previous == null ? null : successors.get(previous);
            boolean extendsRun = previous != null
                    && identicalAdjacentInstructions(instructions.get(previous), entry.getValue())
                    && in != null && in.size() == 1 && in.contains(previous)
                    && out != null && out.size() == 1 && out.contains(address);
            if (!extendsRun) {
                run = new ArrayList<>();
                runs.add(run);
            }
            run.add(address);
            previous = address;
        }
        return runs;
    }

    public synchronized List<Edge> edgesAt(int address) {
        List<Edge> edges = new ArrayList<>();
        for (int from : predecessors.getOrDefault(address, Set.of())) {
            if (from != address) edges.add(new Edge(from, address));
        }
        for (int to : successors.getOrDefault(address, Set.of())) edges.add(new Edge(address, to));
        edges.sort(Comparator.comparingInt((Edge edge) -> edge.from).thenComparingInt(edge -> edge.to));
        return List.copyOf(edges);
    }

    public synchronized List<Integer> instructionsBefore(int address, int count) {
        List<Integer> previous = new ArrayList<>();
        for (int at : instructions.headMap(address, false).descendingKeySet()) {
            if (previous.size() == count) break;
            previous.add(at);
        }
        Collections.reverse(previous);
        return previous;
    }

    public synchronized int nextInstruction(int address) {
        Integer next = instructions.higherKey(address);
        return next == null ? -1 : next;
    }

    public static final class Edge {
        public final int from, to;

        public Edge(int from, int to) {
            this.from = from;
            this.to = to;
        }

        @Override
        public String toString() {
            return String.format("%04X → %04X", from, to);
        }
    }

    private static final class MergedStep {
        long generation;
        int next;
    }
}
