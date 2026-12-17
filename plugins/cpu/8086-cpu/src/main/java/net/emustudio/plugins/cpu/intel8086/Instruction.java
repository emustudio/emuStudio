/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;

import java.util.function.IntUnaryOperator;

final class Instruction {
    static final int MAX_BYTES = 15;
    static final String[] WORD = {"AX", "CX", "DX", "BX", "SP", "BP", "SI", "DI"};
    static final String[] BYTE = {"AL", "CL", "DL", "BL", "AH", "CH", "DH", "BH"};
    static final String[] SEGMENT = {"ES", "CS", "SS", "DS"};
    static final String[] EFFECTIVE = {"BX+SI", "BX+DI", "BP+SI", "BP+DI", "SI", "DI", "BP", "BX"};
    private static final String[] ALU = {"ADD", "OR", "ADC", "SBB", "AND", "SUB", "XOR", "CMP"};
    private static final String[] SHIFT = {"ROL", "ROR", "RCL", "RCR", "SHL", "SHR", "SETMO", "SAR"};
    private static final String[] CONDITIONS = {"JO", "JNO", "JB", "JAE", "JE", "JNE", "JBE", "JA",
            "JS", "JNS", "JP", "JNP", "JL", "JGE", "JLE", "JG"};
    private final int[] bytes = new int[MAX_BYTES];
    int length, prefixes, opcode, mode, reg, rm, displacement, immediate, second, segment, repeat;
    boolean lock;

    static boolean isPrefix(int opcode) {
        return isSegmentPrefix(opcode) || opcode == 0xf0 || (opcode & 0xfe) == 0xf2;
    }

    private static boolean isSegmentPrefix(int opcode) {
        return (opcode & 0xe7) == 0x26;
    }

    static DecodedInstruction describe(DecodedInstruction decoded) throws InvalidInstructionException {
        if (decoded.length() > MAX_BYTES) {
            throw new InvalidInstructionException("8086 instruction exceeds " + MAX_BYTES + " bytes");
        }
        Instruction instruction = new Instruction();
        String[] encoding = decoded.encoding().split(" ");
        instruction.read(index -> Integer.parseInt(encoding[index], 16));
        if (instruction.length != decoded.length()) throw new InvalidInstructionException("Inconsistent x86 encoding");
        return instruction.describe(decoded.address(), decoded.encoding());
    }

    private static String hex(int value) {
        return String.format("%Xh", value);
    }

    void read(IntUnaryOperator source) {
        read(source, null);
    }

    void read(IntUnaryOperator source, Runnable beforeImmediate) {
        length = 0;
        segment = -1;
        repeat = 0;
        lock = false;
        for (; ; ) {
            opcode = next(source);
            if (isSegmentPrefix(opcode)) {
                segment = (opcode >>> 3) & 3;
            } else if (opcode == 0xf2 || opcode == 0xf3) {
                repeat = opcode;
            } else if (opcode == 0xf0) {
                lock = true;
            } else {
                break;
            }
        }
        prefixes = length - 1;
        // The original decoder ignores these bits for the conditional jump and return families.
        if ((opcode & 0xf0) == 0x60) opcode |= 0x10;
        if ((opcode & 0xf6) == 0xc0) opcode |= 2;
        int op = opcode;
        int encoding = EmulatorTables.ENCODING[op];
        mode = 3;
        if ((encoding & EmulatorTables.MOD_RM) != 0) {
            int modrm = next(source);
            mode = modrm >>> 6;
            reg = (modrm >>> 3) & 7;
            if (op == 0xff && reg == 7) reg = 6; // PUSH alias
            rm = modrm & 7;
            displacement = mode == 2 || mode == 0 && rm == 6 ? word(source)
                    : mode == 1 ? (byte) next(source) : 0;
        }
        int size = encoding & 7;
        if (op >= 0xf6 && op <= 0xf7 && reg < 2) size = 1 + (op & 1);
        if (length + size > bytes.length) throw new IllegalArgumentException("Too many instruction prefixes");
        if (size != 0 && beforeImmediate != null) beforeImmediate.run();
        switch (size) {
            case 4:
                immediate = word(source);
                second = word(source);
                break;
            case 2:
                immediate = word(source);
                break;
            case 1:
                immediate = next(source);
                break;
            default:
                immediate = 0;
                break;
        }
    }

    private int next(IntUnaryOperator source) {
        if (length == bytes.length) throw new IllegalArgumentException("Too many instruction prefixes");
        int value = source.applyAsInt(length);
        bytes[length++] = value;
        return value;
    }

    private int word(IntUnaryOperator source) {
        int lo = next(source);
        return lo | next(source) << 8;
    }

    DecodedInstruction describe(int address) {
        StringBuilder encoding = new StringBuilder();
        for (int i = 0; i < length; i++) {
            if (i > 0) encoding.append(' ');
            encoding.append(String.format("%02X", bytes[i]));
        }
        return describe(address, encoding.toString());
    }

    private DecodedInstruction describe(int address, String encoding) {
        String prefix = (lock ? "LOCK " : "") + (repeat == 0xf3 ? "REP " : repeat == 0xf2 ? "REPNE " : "");
        return DecodedInstruction.of(address, length, prefix + mnemonic(), encoding);
    }

    private String operand(boolean word) {
        if (mode == 3) return (word ? WORD : BYTE)[rm];
        String base = mode == 0 && rm == 6 ? hex(displacement)
                : EFFECTIVE[rm] + (displacement == 0 ? "" : displacement < 0 ? "-" + hex(-displacement) : "+" + hex(displacement));
        return memoryOperand(base);
    }

    private String memoryOperand(String address) {
        return (segment < 0 ? "" : SEGMENT[segment] + ":") + "[" + address + "]";
    }

    private String mnemonic() {
        int op = opcode;
        boolean word = (op & 1) != 0;
        String[] registers = word ? WORD : BYTE;
        if (op < 0x40 && (op & 7) < 6) {
            String name = ALU[op >>> 3] + " ";
            if ((op & 7) >= 4) return name + registers[0] + ", " + hex(immediate);
            return (op & 2) == 0 ? name + operand(word) + ", " + registers[reg]
                    : name + registers[reg] + ", " + operand(word);
        }
        if (op >= 0x40 && op <= 0x5f) {
            return new String[]{"INC ", "DEC ", "PUSH ", "POP "}[(op - 0x40) >>> 3] + WORD[op & 7];
        }
        if (op >= 0x70 && op <= 0x7f) return CONDITIONS[op & 15] + " " + signedOffset();
        if (op >= 0x80 && op <= 0x83) return ALU[reg] + " " + operand(word) + ", " + hex(immediate);
        if (op >= 0x88 && op <= 0x8b) return (op & 2) == 0 ? "MOV " + operand(word) + ", " + registers[reg]
                : "MOV " + registers[reg] + ", " + operand(word);
        if (op >= 0x91 && op <= 0x97) return "XCHG AX, " + WORD[op & 7];
        if (op >= 0xb0 && op <= 0xbf) return "MOV " + ((op & 8) == 0 ? BYTE : WORD)[op & 7] + ", " + hex(immediate);
        if (op >= 0xd0 && op <= 0xd3) {
            boolean variable = (op & 2) != 0;
            String name = variable && reg == 6 ? "SETMOC" : SHIFT[reg];
            return name + " " + operand(word) + ", " + (variable ? "CL" : "1");
        }
        if (op >= 0xd8 && op <= 0xdf) return String.format("ESC %02Xh, ", (op & 7) << 3 | reg) + operand(true);
        if (op >= 0xe0 && op <= 0xe3)
            return new String[]{"LOOPNE", "LOOPE", "LOOP", "JCXZ"}[op & 3] + " " + signedOffset();
        if (op == 0xf6 || op == 0xf7)
            return new String[]{"TEST", "TEST", "NOT", "NEG", "MUL", "IMUL", "DIV", "IDIV"}[reg]
                    + " " + operand(word) + (reg < 2 ? ", " + hex(immediate) : "");
        if (op == 0xfe || op == 0xff)
            return new String[]{"INC", "DEC", "CALL", "CALL FAR", "JMP", "JMP FAR", "PUSH", "DB"}[reg]
                    + " " + operand(word);
        switch (op) {
            case 0x06:
            case 0x0e:
            case 0x16:
            case 0x1e:
                return "PUSH " + SEGMENT[(op >>> 3) & 3];
            case 0x07:
            case 0x0f:
            case 0x17:
            case 0x1f:
                return "POP " + SEGMENT[(op >>> 3) & 3];
            case 0x27:
                return "DAA";
            case 0x2f:
                return "DAS";
            case 0x37:
                return "AAA";
            case 0x3f:
                return "AAS";
            case 0x84:
            case 0x85:
                return "TEST " + operand(word) + ", " + registers[reg];
            case 0x86:
            case 0x87:
                return "XCHG " + operand(word) + ", " + registers[reg];
            case 0x8c:
                return "MOV " + operand(true) + ", " + SEGMENT[reg & 3];
            case 0x8d:
                return "LEA " + WORD[reg] + ", " + operand(true);
            case 0x8e:
                return "MOV " + SEGMENT[reg & 3] + ", " + operand(true);
            case 0x8f:
                return "POP " + operand(true);
            case 0x90:
                return "NOP";
            case 0x98:
                return "CBW";
            case 0x99:
                return "CWD";
            case 0x9a:
                return "CALL " + hex(second) + ":" + hex(immediate);
            case 0x9b:
                return "WAIT";
            case 0x9c:
                return "PUSHF";
            case 0x9d:
                return "POPF";
            case 0x9e:
                return "SAHF";
            case 0x9f:
                return "LAHF";
            case 0xa0:
            case 0xa1:
                return "MOV " + registers[0] + ", " + memoryOperand(hex(immediate));
            case 0xa2:
            case 0xa3:
                return "MOV " + memoryOperand(hex(immediate)) + ", " + registers[0];
            case 0xa4:
            case 0xa5:
                return word ? "MOVSW" : "MOVSB";
            case 0xa6:
            case 0xa7:
                return word ? "CMPSW" : "CMPSB";
            case 0xa8:
            case 0xa9:
                return "TEST " + registers[0] + ", " + hex(immediate);
            case 0xaa:
            case 0xab:
                return word ? "STOSW" : "STOSB";
            case 0xac:
            case 0xad:
                return word ? "LODSW" : "LODSB";
            case 0xae:
            case 0xaf:
                return word ? "SCASW" : "SCASB";
            case 0xc2:
                return "RET " + hex(immediate);
            case 0xc3:
                return "RET";
            case 0xc4:
                return "LES " + WORD[reg] + ", " + operand(true);
            case 0xc5:
                return "LDS " + WORD[reg] + ", " + operand(true);
            case 0xc6:
            case 0xc7:
                return "MOV " + operand(word) + ", " + hex(immediate);
            case 0xca:
                return "RETF " + hex(immediate);
            case 0xcb:
                return "RETF";
            case 0xcc:
                return "INT 3";
            case 0xcd:
                return "INT " + hex(immediate);
            case 0xce:
                return "INTO";
            case 0xcf:
                return "IRET";
            case 0xd4:
                return "AAM " + hex(immediate);
            case 0xd5:
                return "AAD " + hex(immediate);
            case 0xd6:
                return "SALC";
            case 0xd7:
                return "XLAT";
            case 0xe4:
            case 0xe5:
                return "IN " + registers[0] + ", " + hex(immediate);
            case 0xe6:
            case 0xe7:
                return "OUT " + hex(immediate) + ", " + registers[0];
            case 0xe8:
                return "CALL " + ((short) immediate + length);
            case 0xe9:
                return "JMP " + ((short) immediate + length);
            case 0xea:
                return "JMP " + hex(second) + ":" + hex(immediate);
            case 0xeb:
                return "JMP " + signedOffset();
            case 0xec:
            case 0xed:
                return "IN " + registers[0] + ", DX";
            case 0xee:
            case 0xef:
                return "OUT DX, " + registers[0];
            case 0xf4:
                return "HLT";
            case 0xf5:
                return "CMC";
            case 0xf8:
                return "CLC";
            case 0xf9:
                return "STC";
            case 0xfa:
                return "CLI";
            case 0xfb:
                return "STI";
            case 0xfc:
                return "CLD";
            case 0xfd:
                return "STD";
            default:
                return "DB " + hex(op);
        }
    }

    private String signedOffset() {
        return Integer.toString((byte) immediate + length);
    }
}
