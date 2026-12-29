/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.visitors;

import net.emustudio.plugins.compiler.asm.AsmParserBaseVisitor;
import net.emustudio.plugins.compiler.asm.ast.Node;
import org.antlr.v4.runtime.ParserRuleContext;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class CreateVisitors {
    private final static Map<Path, CreatePseudoVisitor> PSEUDO_CACHE = new ConcurrentHashMap<>();
    private final static Map<Path, CreateExprVisitor> EXPR_CACHE = new ConcurrentHashMap<>();
    private final static Map<Path, AsmParserBaseVisitor<Node>> INSTR_8080_CACHE = new ConcurrentHashMap<>();
    private final static Map<Path, AsmParserBaseVisitor<Node>> INSTR_Z80_CACHE = new ConcurrentHashMap<>();
    private final static Map<Path, CreateDataVisitor> DATA_CACHE = new ConcurrentHashMap<>();
    private final static Map<Path, CreateLineVisitor> LINE_CACHE = new ConcurrentHashMap<>();

    static CreatePseudoVisitor pseudo(Path sourceFileName) {
        PSEUDO_CACHE.putIfAbsent(sourceFileName, new CreatePseudoVisitor(sourceFileName));
        return PSEUDO_CACHE.get(sourceFileName);
    }

    static CreateExprVisitor expr(Path sourceFileName) {
        EXPR_CACHE.putIfAbsent(sourceFileName, new CreateExprVisitor(sourceFileName));
        return EXPR_CACHE.get(sourceFileName);
    }

    /**
     * Creates an instruction.
     *
     * @param i8080 instruction of 8080; null if the instruction is not of 8080
     * @param z80   instruction of Z80; null if the instruction is not of Z80
     */
    static Node instruction(Path sourceFileName, ParserRuleContext i8080, ParserRuleContext z80) {
        if (i8080 != null) {
            return INSTR_8080_CACHE.computeIfAbsent(sourceFileName,
                    net.emustudio.plugins.compiler.asm.i8080.CreateInstrVisitor::new).visit(i8080);
        }
        return INSTR_Z80_CACHE.computeIfAbsent(sourceFileName,
                net.emustudio.plugins.compiler.asm.z80.CreateInstrVisitor::new).visit(z80);
    }

    static CreateDataVisitor data(Path sourceFileName) {
        DATA_CACHE.putIfAbsent(sourceFileName, new CreateDataVisitor(sourceFileName));
        return DATA_CACHE.get(sourceFileName);
    }

    static CreateLineVisitor line(Path sourceFileName) {
        LINE_CACHE.putIfAbsent(sourceFileName, new CreateLineVisitor(sourceFileName));
        return LINE_CACHE.get(sourceFileName);
    }
}
