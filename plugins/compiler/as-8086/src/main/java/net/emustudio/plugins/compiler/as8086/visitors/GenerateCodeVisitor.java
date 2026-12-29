/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086.visitors;

import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8086.InstructionEncoder;
import net.emustudio.plugins.compiler.as8086.ast.*;
import net.emustudio.plugins.compiler.as8086.ast.Instruction.Register;


import java.util.*;
import java.util.function.BiConsumer;

/**
 * Lays out and emits a flat 16-bit program. The layout walk records label addresses using the
 * same instruction widths as the emission walk. Forward references can supply operand values on
 * the second walk. Layout expressions such as {@code ORG} and {@code DUP} must resolve on the first.
 */
public final class GenerateCodeVisitor extends NodeVisitor {
    private static final int ADDRESS_SPACE = 0x10000;
    private static final List<List<Register>> EFFECTIVE_ADDRESSES = List.of(
            List.of(Register.BX, Register.SI), List.of(Register.BX, Register.DI),
            List.of(Register.BP, Register.SI), List.of(Register.BP, Register.DI),
            List.of(Register.SI), List.of(Register.DI), List.of(Register.BP), List.of(Register.BX)
    );

    private final CheckDeclarationsVisitor declarations;
    private final EvaluateExprVisitor evaluator;
    private final IntelHEX hex;
    private final BiConsumer<String, SourceCodePosition> warning;
    private final Map<Node, Integer> emittedAddresses = new IdentityHashMap<>();
    private final Map<Node, Integer> emittedEnds = new IdentityHashMap<>();
    private int address;
    private Integer entry;
    private boolean emit;
    private boolean codeSection = true;

    /**
     * Creates a code generation pass for one program.
     *
     * @param declarations previously collected declarations
     * @param hex          empty Intel HEX image that receives emitted bytes
     * @param warning      receives warnings about valid statements
     */
    public GenerateCodeVisitor(CheckDeclarationsVisitor declarations, IntelHEX hex,
                               BiConsumer<String, SourceCodePosition> warning) {
        this.declarations = declarations;
        this.evaluator = new EvaluateExprVisitor(declarations);
        this.hex = hex;
        this.warning = warning;
    }

    /**
     * Returns the entry specified by {@code END}, or the lowest emitted address.
     *
     * @return the entry address if specified or emitted
     */
    public OptionalInt programLocation() {
        if (entry != null) {
            return OptionalInt.of(entry);
        }
        return hex.getCode().isEmpty() ? OptionalInt.empty() : OptionalInt.of(hex.findProgramLocation());
    }

    /**
     * Looks up a label or the start of an emitted statement for source mapping.
     *
     * @param node statement or declaration from this pass's AST
     * @return its 16-bit address, or {@code null} when it has no addressable output
     */
    Integer addressOf(Node node) {
        return emittedAddresses.get(node);
    }

    /**
     * Looks up the end of an emitted statement.
     *
     * @param node statement from this pass's AST
     * @return address after its last byte, or {@code null} when it has no output
     */
    Integer endOf(Node node) {
        return emittedEnds.get(node);
    }

    /**
     * Walks the complete program for layout and again for emission. The initial counter is zero
     * on each walk. The declaration table survives between walks so forward references can resolve.
     *
     * @param program AST whose declarations have been checked
     */
    @Override
    public void visit(Program program) {
        super.visit(program);
        emit = true;
        address = 0;
        codeSection = true;
        super.visit(program);
    }

    /**
     * Associates the declaration with the current address. During emission, validates constant
     * definitions even if the program never references them.
     *
     * @param node declaration at the current location
     */
    @Override
    public void visit(Declaration node) {
        declarations.find(node.name).address = address;
        if (emit && node.constant != null) {
            node.constant.accept(evaluator, address);
        }
        if (emit && node.constant == null && address < ADDRESS_SPACE) {
            emittedAddresses.put(node, address);
        }
    }

    /**
     * Sets the location counter to the evaluated origin. The next emitted byte starts at
     * that address, leaving gaps in the Intel HEX image where no bytes were emitted.
     *
     * @param node origin directive
     */
    @Override
    public void visit(Directive.Origin node) {
        address = checkedAddress(node.address);
    }

    /**
     * Resolves an explicit entry point once label addresses are available.
     *
     * @param node end directive, with an optional entry expression
     */
    @Override
    public void visit(Directive.End node) {
        if (emit && node.entry != null) {
            entry = checkedAddress(node.entry);
        }
    }

    @Override
    public void visit(Directive.Section node) {
        codeSection = node.code;
    }

    @Override
    public void visit(Directive.Even node) {
        if ((address & 1) == 0) {
            return;
        }
        int start = address;
        write(node, new byte[]{(byte) (codeSection ? 0x90 : 0x00)});
        if (emit) {
            emittedAddresses.put(node, start);
        }
    }

    @Override
    public void visit(Directive.AssertZero node) {
        if (emit) {
            long value = node.expression.accept(evaluator, address);
            if (value != 0) {
                throw node.error(".ERRNZ expression evaluated to " + value);
            }
        }
    }

    /**
     * Advances through the directive's initializer list. Nested repetitions expand in order
     * and cannot extend past the 16-bit address space.
     *
     * @param node byte, word, or doubleword directive
     */
    @Override
    public void visit(Directive.Data node) {
        int start = address;
        for (Directive.Initializer initializer : node.initializers) {
            data(node, initializer);
        }
        if (emit && address > start) {
            emittedAddresses.put(node, start);
        }
    }

    /**
     * Resolves operand types and selects an 8086 instruction encoding. The layout walk uses
     * placeholder values for unresolved operands while retaining the final encoding width.
     *
     * @param node instruction to size or emit
     */
    @Override
    public void visit(Instruction node) {
        try {
            List<InstructionEncoder.Operand> operands = new ArrayList<>();
            for (Instruction.Operand argument : node.operands) {
                operands.add(operand(node, argument));
            }
            InstructionEncoder encoder = new InstructionEncoder(address, emit);
            byte[] bytes = encoder.encode(node.mnemonic, node.prefixes, operands);
            if (emit) {
                if (encoder.isUndefined()) {
                    warning.accept("Undefined form of " + node.mnemonic + ", the emulated CPU stops on it", node.position);
                }
                emittedAddresses.put(node, address);
            }
            write(node, bytes);
        } catch (IllegalArgumentException e) {
            throw node.error(e.getMessage());
        }
    }

    private InstructionEncoder.Operand operand(Instruction node, Instruction.Operand operand) {
        if (operand.register != null) {
            return InstructionEncoder.Operand.register(operand.register, operand.distance);
        }
        Expression expression = operand.expression;
        if (operand.farOffset != null) {
            long segment = emit ? expression.accept(evaluator, address) : 0;
            long offset = emit ? operand.farOffset.accept(evaluator, address) : 0;
            return InstructionEncoder.Operand.immediate(offset, segment, false, operand.distance);
        }
        // Symbolic values always use a word so forward references keep the same instruction size.
        boolean literal = expression.isLiteral();
        int width = operand.width != 0 ? operand.width : expression.memoryWidth(evaluator::dataWidth);
        if (operand.addressRegisters != null && !operand.addressRegisters.isEmpty()) {
            int rm = EFFECTIVE_ADDRESSES.indexOf(operand.addressRegisters);
            if (rm < 0) {
                throw node.error("Invalid 8086 address registers");
            }
            long displacement = emit || literal ? expression.accept(evaluator, address) : 0;
            int mode = 2;
            if (literal && displacement >= -128 && displacement <= 127) {
                mode = displacement == 0 && rm != 6 ? 0 : 1;
            }
            return InstructionEncoder.Operand.memory(operand.segment, width, mode, rm, displacement, operand.distance);
        }
        long offset = emit || literal ? expression.accept(evaluator, address) : 0;
        if (operand.addressRegisters != null || width != 0 || operand.segment != null
                || node.mnemonic.equals("LEA")) {
            return InstructionEncoder.Operand.memory(operand.segment, width, 0, 6, offset, operand.distance);
        }
        return InstructionEncoder.Operand.immediate(offset, null, literal, operand.distance);
    }

    private void data(Directive.Data node, Directive.Initializer initializer) {
        Expression expression = initializer.value;
        if (expression == null) {
            write(node, new byte[node.width]);
        } else if (!initializer.repeated.isEmpty()) {
            long count = expression.accept(evaluator, address);
            if (count < 0 || count > ADDRESS_SPACE) {
                throw expression.error("DUP count out of range");
            }
            for (int i = 0; i < count; i++) {
                int start = address;
                for (Directive.Initializer element : initializer.repeated) {
                    data(node, element);
                }
                if (address == start) {
                    break;
                }
            }
        } else if (node.width == 1 && expression instanceof Expression.Text) {
            int[] characters = ((Expression.Text) expression).value.codePoints().toArray();
            byte[] bytes = new byte[characters.length];
            for (int i = 0; i < characters.length; i++) {
                if (characters[i] > 0xff) {
                    throw expression.error("String character does not fit in a byte");
                }
                bytes[i] = (byte) characters[i];
            }
            write(node, bytes);
        } else {
            long value = emit ? expression.accept(evaluator, address) : 0;
            if (!InstructionEncoder.fits(value, node.width)) {
                throw expression.error("Data value out of range for " + node.width + " byte(s)");
            }
            byte[] bytes = new byte[node.width];
            for (int i = 0; i < node.width; i++) {
                bytes[i] = (byte) (value >> (i * 8));
            }
            write(node, bytes);
        }
    }

    private void write(Node node, byte[] bytes) {
        int end = address + bytes.length;
        if (end > ADDRESS_SPACE) {
            throw node.error("Output exceeds the 16-bit address space");
        }
        if (emit && bytes.length != 0) {
            Integer next = hex.getCode().ceilingKey(address);
            if (next != null && next < end) {
                throw node.error("Output overlaps an earlier statement");
            }
            hex.setNextAddress(address);
            hex.add(bytes);
            emittedEnds.put(node, end);
        }
        address = end;
    }

    private int checkedAddress(Expression expression) {
        long value = expression.accept(evaluator, address);
        if (value < 0 || value >= ADDRESS_SPACE) {
            throw expression.error("Address outside the 16-bit address space");
        }
        return (int) value;
    }
}
