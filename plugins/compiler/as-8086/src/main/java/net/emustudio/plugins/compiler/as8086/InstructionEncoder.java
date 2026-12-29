/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086;

import net.emustudio.plugins.compiler.as8086.ast.Instruction.Distance;
import net.emustudio.plugins.compiler.as8086.ast.Instruction.Register;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;

public final class InstructionEncoder {
    private static final Map<String, Integer> IMPLICIT = Map.ofEntries(
            Map.entry("AAA", 0x37), Map.entry("AAS", 0x3f), Map.entry("DAA", 0x27), Map.entry("DAS", 0x2f),
            Map.entry("CBW", 0x98), Map.entry("CWD", 0x99), Map.entry("WAIT", 0x9b), Map.entry("PUSHF", 0x9c),
            Map.entry("POPF", 0x9d), Map.entry("SAHF", 0x9e), Map.entry("LAHF", 0x9f), Map.entry("NOP", 0x90),
            Map.entry("INT3", 0xcc), Map.entry("INTO", 0xce), Map.entry("IRET", 0xcf), Map.entry("XLAT", 0xd7),
            Map.entry("XLATB", 0xd7), Map.entry("HLT", 0xf4), Map.entry("CMC", 0xf5), Map.entry("CLC", 0xf8),
            Map.entry("STC", 0xf9), Map.entry("CLI", 0xfa), Map.entry("STI", 0xfb), Map.entry("CLD", 0xfc),
            Map.entry("STD", 0xfd), Map.entry("SALC", 0xd6)
    );
    private static final Map<String, Integer> PREFIXES = Map.of(
            "LOCK", 0xf0, "REPNE", 0xf2, "REPNZ", 0xf2, "REP", 0xf3, "REPE", 0xf3, "REPZ", 0xf3,
            "ES", 0x26, "CS", 0x2e, "SS", 0x36, "DS", 0x3e
    );
    private static final Map<String, Integer> STRING = Map.of(
            "MOVSB", 0xa4, "MOVSW", 0xa5, "CMPSB", 0xa6, "CMPSW", 0xa7, "STOSB", 0xaa,
            "STOSW", 0xab, "LODSB", 0xac, "LODSW", 0xad, "SCASB", 0xae, "SCASW", 0xaf
    );
    private static final Map<String, Integer> ALU = Map.of(
            "ADD", 0, "OR", 1, "ADC", 2, "SBB", 3, "AND", 4, "SUB", 5, "XOR", 6, "CMP", 7
    );
    private static final Map<String, Integer> UNARY = Map.of(
            "NOT", 2, "NEG", 3, "MUL", 4, "IMUL", 5, "DIV", 6, "IDIV", 7
    );
    private static final Map<String, Integer> SHIFT = Map.of(
            "ROL", 0, "ROR", 1, "RCL", 2, "RCR", 3, "SHL", 4, "SAL", 4, "SHR", 5, "SETMO", 6, "SETMOC", 6, "SAR", 7
    );
    private static final Map<String, Integer> SHORT_BRANCH = Map.ofEntries(
            Map.entry("JO", 0x70), Map.entry("JNO", 0x71),
            Map.entry("JB", 0x72), Map.entry("JC", 0x72), Map.entry("JNAE", 0x72),
            Map.entry("JAE", 0x73), Map.entry("JNB", 0x73), Map.entry("JNC", 0x73),
            Map.entry("JE", 0x74), Map.entry("JZ", 0x74), Map.entry("JNE", 0x75), Map.entry("JNZ", 0x75),
            Map.entry("JBE", 0x76), Map.entry("JNA", 0x76), Map.entry("JA", 0x77), Map.entry("JNBE", 0x77),
            Map.entry("JS", 0x78), Map.entry("JNS", 0x79),
            Map.entry("JP", 0x7a), Map.entry("JPE", 0x7a), Map.entry("JNP", 0x7b), Map.entry("JPO", 0x7b),
            Map.entry("JL", 0x7c), Map.entry("JNGE", 0x7c), Map.entry("JGE", 0x7d), Map.entry("JNL", 0x7d),
            Map.entry("JLE", 0x7e), Map.entry("JNG", 0x7e), Map.entry("JG", 0x7f), Map.entry("JNLE", 0x7f),
            Map.entry("LOOPNE", 0xe0), Map.entry("LOOPNZ", 0xe0), Map.entry("LOOPE", 0xe1), Map.entry("LOOPZ", 0xe1),
            Map.entry("LOOP", 0xe2), Map.entry("JCXZ", 0xe3)
    );
    private final ByteArrayOutputStream code = new ByteArrayOutputStream();
    private final int address;
    private final boolean emit;
    private boolean undefined;

    public InstructionEncoder(int address, boolean emit) {
        this.address = address;
        this.emit = emit;
    }

    /**
     * Indicates whether the CPU has no defined behavior for the last encoded instruction.
     *
     * @return whether the instruction is an undefined form of a documented one
     */
    public boolean isUndefined() {
        return undefined;
    }

    private static boolean direct(Operand operand) {
        return operand.mode == 0 && operand.rm == 6;
    }

    private static boolean accumulator(Operand operand) {
        return operand.register == Register.AL || operand.register == Register.AX;
    }

    private static int width(Operand left, Operand right) {
        int width = Math.max(left.width, right.width);
        require(width != 0, "Specify BYTE PTR or WORD PTR for this memory operand");
        require(width <= 2 && left.accepts(width) && right.accepts(width), "Operand sizes do not match");
        return width;
    }

    public static boolean fits(long value, int width) {
        int bits = width * 8;
        return value >= -(1L << (bits - 1)) && value < (1L << bits);
    }

    private static void require(boolean valid) {
        require(valid, "Invalid operands");
    }

    private static void require(boolean valid, String message) {
        if (!valid) {
            throw new IllegalArgumentException(message);
        }
    }

    public byte[] encode(String mnemonic, List<String> prefixes, List<Operand> operands) {
        Operand left = operands.isEmpty() ? Operand.NONE : operands.get(0);
        Operand right = operands.size() < 2 ? Operand.NONE : operands.get(1);
        for (Operand operand : operands) {
            if (operand.distance != Distance.DEFAULT || operand.farSegment != null) {
                require(mnemonic.equals("JMP") || mnemonic.equals("CALL") || SHORT_BRANCH.containsKey(mnemonic));
            }
        }
        for (String prefix : prefixes) {
            code.write(PREFIXES.get(prefix));
        }
        Register segment = left.segment != null ? left.segment : right.segment;
        if (segment != null) {
            code.write(PREFIXES.get(segment.name()));
        }
        Integer implicit = IMPLICIT.getOrDefault(mnemonic, STRING.get(mnemonic));
        if (implicit != null) {
            require(operands.isEmpty());
            code.write(implicit);
        } else if (ALU.containsKey(mnemonic)) {
            require(operands.size() == 2);
            alu(ALU.get(mnemonic), left, right);
        } else if (SHIFT.containsKey(mnemonic)) {
            require(operands.size() == 2 && left.rm());
            boolean byCl = right.register == Register.CL;
            require(byCl || (!mnemonic.equals("SETMOC") && right.immediate() && (!emit || right.value == 1)));
            int width = width(left, Operand.NONE);
            rm(0xd0 + (byCl ? 2 : 0) + width - 1, SHIFT.get(mnemonic), left);
        } else if (UNARY.containsKey(mnemonic)) {
            require(operands.size() == 1 && left.rm());
            rm(0xf6 + width(left, Operand.NONE) - 1, UNARY.get(mnemonic), left);
        } else if (SHORT_BRANCH.containsKey(mnemonic)) {
            require(operands.size() == 1 && left.immediate()
                    && (left.distance == Distance.DEFAULT || left.distance == Distance.SHORT));
            relative(SHORT_BRANCH.get(mnemonic), left, 1);
        } else {
            encodeOther(mnemonic, operands.size(), left, right);
        }
        return code.toByteArray();
    }

    private void encodeOther(String mnemonic, int count, Operand left, Operand right) {
        switch (mnemonic) {
            case "MOV":
                require(count == 2);
                mov(left, right);
                break;
            case "TEST":
                require(count == 2);
                test(left, right);
                break;
            case "XCHG":
                require(count == 2);
                exchange(left, right);
                break;
            case "INC":
            case "DEC":
                require(count == 1 && left.rm());
                int group = mnemonic.equals("INC") ? 0 : 1;
                int width = width(left, Operand.NONE);
                if (left.general() && width == 2) {
                    code.write(0x40 + group * 8 + left.rm);
                } else {
                    rm(0xfe + width - 1, group, left);
                }
                break;
            case "PUSH":
            case "POP":
                require(count == 1);
                stack(left, mnemonic.equals("POP"));
                break;
            case "LEA":
            case "LDS":
            case "LES":
                require(count == 2 && left.general() && left.width == 2 && right.rm());
                undefined = right.general();
                require(undefined ? right.width == 2 : mnemonic.equals("LEA") || right.accepts(4));
                rm(mnemonic.equals("LEA") ? 0x8d : mnemonic.equals("LES") ? 0xc4 : 0xc5, left.rm, right);
                break;
            case "JMP":
            case "CALL":
                require(count == 1);
                transfer(left, mnemonic.equals("CALL"));
                break;
            case "RET":
            case "RETN":
            case "RETF":
                require(count == 0 || (count == 1 && left.immediate()));
                code.write((mnemonic.equals("RETF") ? 0xca : 0xc2) + (count == 0 ? 1 : 0));
                if (count != 0) {
                    unsigned(left.value, 2);
                }
                break;
            case "INT":
                require(count == 1 && left.immediate());
                code.write(0xcd);
                unsigned(left.value, 1);
                break;
            case "IN":
            case "OUT":
                require(count == 2);
                if (mnemonic.equals("IN")) {
                    port(left, right, false);
                } else {
                    port(right, left, true);
                }
                break;
            case "AAD":
            case "AAM":
                require(count == 0 || (count == 1 && left.immediate()));
                code.write(mnemonic.equals("AAM") ? 0xd4 : 0xd5);
                unsigned(count == 0 ? 10 : left.value, 1);
                break;
            case "ESC":
                require(count == 2 && left.immediate() && right.rm());
                require(!emit || left.value >= 0 && left.value <= 63);
                rm(0xd8 | ((int) left.value >> 3 & 7), (int) left.value & 7, right);
                break;
            default:
                throw new IllegalArgumentException("Unknown instruction");
        }
    }

    private void mov(Operand left, Operand right) {
        if (left.register != null && left.register.segment()) {
            require(right.rm() && right.accepts(2));
            rm(0x8e, left.rm, right);
        } else if (right.register != null && right.register.segment()) {
            require(left.rm() && left.accepts(2));
            rm(0x8c, right.rm, left);
        } else if (right.immediate()) {
            require(left.rm());
            int width = width(left, right);
            if (left.general()) {
                code.write(0xb0 + (width - 1) * 8 + left.rm);
            } else {
                rm(0xc6 + width - 1, 0, left);
            }
            integer(right.value, width);
        } else if (accumulator(left) && direct(right)) {
            code.write(0xa0 + width(left, right) - 1);
            integer(right.value, 2);
        } else if (accumulator(right) && direct(left)) {
            code.write(0xa2 + width(left, right) - 1);
            integer(left.value, 2);
        } else {
            int opcode = 0x88 + width(left, right) - 1;
            registerPair(opcode, opcode + 2, left, right);
        }
    }

    private void alu(int group, Operand left, Operand right) {
        if (right.immediate()) {
            require(left.rm());
            int width = width(left, right);
            if (accumulator(left)) {
                code.write(group * 8 + 4 + width - 1);
            } else if (width == 2 && right.signExtendsFromByte()) {
                rm(0x83, group, left);
                write(right.value, 1);
                return;
            } else {
                rm(0x80 + width - 1, group, left);
            }
            integer(right.value, width);
        } else {
            int opcode = group * 8 + width(left, right) - 1;
            registerPair(opcode, opcode + 2, left, right);
        }
    }

    private void registerPair(int toRm, int toRegister, Operand left, Operand right) {
        if (left.rm() && right.general()) {
            rm(toRm, right.rm, left);
        } else {
            require(left.general() && right.rm());
            rm(toRegister, left.rm, right);
        }
    }

    private void test(Operand left, Operand right) {
        int width = width(left, right);
        if (right.immediate()) {
            require(left.rm());
            if (accumulator(left)) {
                code.write(0xa8 + width - 1);
            } else {
                rm(0xf6 + width - 1, 0, left);
            }
            integer(right.value, width);
        } else {
            int opcode = 0x84 + width - 1;
            registerPair(opcode, opcode, left, right);
        }
    }

    private void exchange(Operand left, Operand right) {
        int width = width(left, right);
        if (width == 2 && left.general() && right.general() && (accumulator(left) || accumulator(right))) {
            code.write(0x90 + (accumulator(left) ? right.rm : left.rm));
        } else {
            int opcode = 0x86 + width - 1;
            registerPair(opcode, opcode, left, right);
        }
    }

    private void stack(Operand operand, boolean pop) {
        if (!pop && operand.rm() && operand.width == 1) {
            undefined = true;
            rm(0xfe, 6, operand);
            return;
        }
        require(operand.accepts(2));
        if (operand.general()) {
            code.write((pop ? 0x58 : 0x50) + operand.rm);
        } else if (operand.register != null) {
            code.write((pop ? 0x07 : 0x06) + operand.rm * 8);
        } else {
            require(operand.memory());
            rm(pop ? 0x8f : 0xff, pop ? 0 : 6, operand);
        }
    }

    private void transfer(Operand operand, boolean call) {
        if (operand.farSegment != null) {
            require(operand.distance == Distance.DEFAULT || operand.distance == Distance.FAR);
            code.write(call ? 0x9a : 0xea);
            unsigned(operand.value, 2);
            unsigned(operand.farSegment, 2);
        } else if (operand.rm()) {
            boolean far = operand.distance == Distance.FAR || (operand.distance == Distance.DEFAULT && operand.width == 4);
            boolean byteWide = operand.width == 1;
            require(operand.distance != Distance.SHORT
                    && (operand.general() || byteWide || operand.accepts(far ? 4 : 2)));
            undefined = byteWide || far && operand.general();
            rm(byteWide ? 0xfe : 0xff, (call ? 2 : 4) + (far ? 1 : 0), operand);
        } else {
            require(operand.immediate() && operand.distance != Distance.FAR);
            if (operand.distance == Distance.SHORT) {
                require(!call);
                relative(0xeb, operand, 1);
            } else {
                relative(call ? 0xe8 : 0xe9, operand, 2);
            }
        }
    }

    private void port(Operand accumulator, Operand port, boolean out) {
        require(accumulator(accumulator));
        boolean byDx = port.register == Register.DX;
        require(byDx || port.immediate());
        code.write((byDx ? 0xec : 0xe4) + (out ? 2 : 0) + accumulator.width - 1);
        if (!byDx) {
            unsigned(port.value, 1);
        }
    }

    private void relative(int opcode, Operand operand, int width) {
        long target = operand.value;
        // A target relative to a label or $ wraps around the segment like IP does.
        require(!emit || (operand.literal ? target >= 0 && target <= 0xffff : target >= -0x10000 && target <= 0x1ffff),
                "Branch target outside the 16-bit address space");
        code.write(opcode);
        int displacement = (short) (target - (address + code.size() + width));
        require(!emit || width == 2 || displacement >= -128 && displacement <= 127, "Short branch out of range");
        write(displacement, width);
    }

    private void rm(int opcode, int reg, Operand operand) {
        code.write(opcode);
        code.write(operand.mode << 6 | reg << 3 | operand.rm);
        if (operand.mode == 1) {
            integer(operand.value, 1);
        } else {
            if (operand.mode == 2 || direct(operand)) integer(operand.value, 2);
        }
    }

    private void unsigned(long value, int width) {
        require(!emit || value >= 0 && value <= (1L << (width * 8)) - 1, "Unsigned value out of range");
        write(value, width);
    }

    private void integer(long value, int width) {
        require(!emit || fits(value, width), "Value out of range for " + width + " byte(s)");
        write(value, width);
    }

    private void write(long value, int width) {
        for (int i = 0; i < width; i++) {
            code.write((int) (value >> (i * 8)));
        }
    }

    public static final class Operand {
        static final Operand NONE = immediate(0, null, false, Distance.DEFAULT);

        final Register register;
        final Register segment;
        final int width;
        final int mode;
        final int rm;
        final long value;
        final Long farSegment;
        final boolean literal;
        final Distance distance;

        private Operand(Register register, Register segment, int width, int mode, int rm, long value,
                        Long farSegment, boolean literal, Distance distance) {
            this.register = register;
            this.segment = segment;
            this.width = width;
            this.mode = mode;
            this.rm = rm;
            this.value = value;
            this.farSegment = farSegment;
            this.literal = literal;
            this.distance = distance;
        }

        public static Operand register(Register register, Distance distance) {
            return new Operand(register, null, register.width, 3, register.code, 0, null, false, distance);
        }

        public static Operand memory(Register segment, int width, int mode, int rm, long displacement, Distance distance) {
            return new Operand(null, segment, width, mode, rm, displacement, null, false, distance);
        }

        public static Operand immediate(long value, Long farSegment, boolean literal, Distance distance) {
            return new Operand(null, null, 0, -1, 0, value, farSegment, literal, distance);
        }

        boolean memory() {
            return mode >= 0 && mode < 3;
        }

        boolean rm() {
            return memory() || general();
        }

        boolean general() {
            return register != null && !register.segment();
        }

        boolean immediate() {
            return mode < 0 && farSegment == null;
        }

        boolean signExtendsFromByte() {
            return literal && fits(value, 2) && (byte) value == (short) value;
        }

        boolean accepts(int size) {
            return width == 0 || width == size;
        }
    }
}
