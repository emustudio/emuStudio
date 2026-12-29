/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80;

import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.ast.Program;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static net.emustudio.plugins.compiler.asm.AsmParser.*;

public class Utils extends net.emustudio.plugins.compiler.asm.Utils {
    public static Map<String, Integer> registers = Map.of(
            "a", REG_A,
            "b", REG_B,
            "c", REG_C,
            "d", REG_D,
            "e", REG_E,
            "h", REG_H,
            "l", REG_L,
            "(HL)", REG_HL
    );

    public static Map<String, Integer> regPairs = Map.of(
            "bc", REG_BC,
            "de", REG_DE,
            "hl", REG_HL,
            "sp", REG_SP
    );

    public static Map<String, Integer> regPairs2 = Map.of(
            "bc", REG_BC,
            "de", REG_DE,
            "hl", REG_HL,
            "af", REG_AF
    );

    public static Map<String, Integer> rot = Map.of(
            "rlc", OPCODE_Z80_RLC,
            "rrc", OPCODE_Z80_RRC,
            "rl", OPCODE_Z80_RL,
            "rr", OPCODE_Z80_RR,
            "sla", OPCODE_Z80_SLA,
            "sra", OPCODE_Z80_SRA,
            "sll", OPCODE_Z80_SLL,
            "srl", OPCODE_Z80_SRL
    );

    public static Map<String, Integer> prefixReg = Map.of(
            "IX", REG_IX,
            "IY", REG_IY
    );

    public static Map<String, Integer> prefixReg8 = Map.of(
            "IXH", REG_IXH,
            "IYH", REG_IYH,
            "IXL", REG_IXL,
            "IYL", REG_IYL
    );

    public static List<Token> getTokens(String variation) {
        return getTokens(Dialect.Z80, variation);
    }

    public static ParseTree parse(String program) {
        return parse(Dialect.Z80, program);
    }

    public static Program parseProgram(String program) {
        return parseProgram(Dialect.Z80, program);
    }

    public static void assertTokenTypes(String variation, int... expectedTypes) {
        assertTokenTypes(Dialect.Z80, variation, expectedTypes);
    }

    public static void assertTokenTypesIgnoreCase(String base, int... expectedTypes) {
        assertTokenTypesIgnoreCase(Dialect.Z80, base, expectedTypes);
    }

    public static void forRegister(Consumer<Pair<String, Integer>> f) {
        forX(f, registers);
    }

    public static void forRot(Consumer<Pair<String, Integer>> f) {
        forX(f, rot);
    }

    public static void forRegPair(Consumer<Pair<String, Integer>> f) {
        forX(f, regPairs);
    }

    public static void forRegPair2(Consumer<Pair<String, Integer>> f) {
        forX(f, regPairs2);
    }

    public static void forPrefixReg(Consumer<Pair<String, Integer>> f) {
        forX(f, prefixReg);
    }

    public static void forPrefixReg8(Consumer<Pair<String, Integer>> f) {
        forX(f, prefixReg8);
    }

    public static void forX(Consumer<Pair<String, Integer>> f, Map<String, Integer> x) {
        for (Map.Entry<String, Integer> regPair : x.entrySet()) {
            f.accept(Pair.of(regPair.getKey(), regPair.getValue()));
        }
    }
}
