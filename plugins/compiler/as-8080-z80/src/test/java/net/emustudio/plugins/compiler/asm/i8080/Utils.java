/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080;

import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.ast.Program;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;

import java.util.List;
import java.util.Map;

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
            "m", REG_M
    );

    public static Map<String, Integer> regPairsBD = Map.of(
            "b", REG_B,
            "d", REG_D
    );
    public static Map<String, Integer> regPairsBDHSP = Map.of(
            "b", REG_B,
            "d", REG_D,
            "h", REG_H,
            "sp", REG_SP
    );
    public static Map<String, Integer> regPairsBDHPSW = Map.of(
            "b", REG_B,
            "d", REG_D,
            "h", REG_H,
            "psw", REG_PSW
    );

    public static List<Token> getTokens(String variation) {
        return getTokens(Dialect.I8080, variation);
    }

    public static ParseTree parse(String program) {
        return parse(Dialect.I8080, program);
    }

    public static Program parseProgram(String program) {
        return parseProgram(Dialect.I8080, program);
    }

    public static void assertTokenTypes(String variation, int... expectedTypes) {
        assertTokenTypes(Dialect.I8080, variation, expectedTypes);
    }

    public static void assertTokenTypesIgnoreCase(String base, int... expectedTypes) {
        assertTokenTypesIgnoreCase(Dialect.I8080, base, expectedTypes);
    }
}
