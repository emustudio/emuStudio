/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.visitors;

import net.emustudio.plugins.compiler.asm.ProgramImage;
import net.emustudio.plugins.compiler.as8080.ast.Evaluated;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.ast.Program;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDB;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDS;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDW;
import net.emustudio.plugins.compiler.as8080.ast.expr.*;
import net.emustudio.plugins.compiler.as8080.ast.instr.*;
import net.emustudio.plugins.compiler.as8080.ast.pseudo.*;

import java.util.*;

import static net.emustudio.plugins.compiler.as8080.CompileError.ambiguousExpression;
import static net.emustudio.plugins.compiler.as8080.CompileError.expressionIsBiggerThanExpected;
import static net.emustudio.emulib.plugin.compiler.antlr.ParsingUtils.normalizeId;

/**
 * The goal is to replace all Expr* with Evaluated
 * <p>
 * - replace ExprId (referencing PseudoEqu, PseudoSet, PseudoLabel or PseudoMacroArgument) with value
 * - replace ExprCurrentAddress with the current address
 * - address changes after processing Expr*, DataDS, PseudoOrg
 * - eliminate or include code block of PseudoIf if expr evaluates to 1
 * <p>
 * After finishing this visitor, there should be:
 * - no PseudoEqu
 * - no ExprId
 * - no PseudoIf
 */
public class EvaluateExprVisitor extends NodeVisitor {
    private enum Displacement {
        INACTIVE, ACTIVE, UNKNOWN
    }

    private final ProgramImage image;
    private final Set<String> doNotEvaluateVariables = new HashSet<>();
    private final Set<String> forwardReferences = new HashSet<>();
    private final Map<String, List<String>> macroArguments = new HashMap<>();
    private final Set<PseudoLabel> evaluatedLabels = Collections.newSetFromMap(new IdentityHashMap<>());
    private Integer logicalAddress;
    private Integer physicalAddress;
    private Displacement displacement;
    private int sizeBytes = 0;
    private Evaluated latestEval;
    // tracks unresolved nodes by identity: equal-looking nodes at different places must stay distinct
    private Set<Node> needMorePassThings = Collections.newSetFromMap(new IdentityHashMap<>());
    private String currentMacroId;

    public EvaluateExprVisitor() {
        this(null);
    }

    public EvaluateExprVisitor(ProgramImage image) {
        this.image = image;
    }

    @Override
    public void visit(Program node) {
        if (env == null) {
            this.env = node.env();
        }

        resetAddresses();
        visitChildren(node);

        Set<Node> oldNeedMorePass;
        while (!needMorePassThings.isEmpty()) {
            oldNeedMorePass = needMorePassThings;
            needMorePassThings = Collections.newSetFromMap(new IdentityHashMap<>());

            resetAddresses();
            doNotEvaluateVariables.clear();
            forwardReferences.clear();

            visitChildren(node);

            // at least one thing must disappear from "oldNeedMorePass";
            // doesn't matter if something is added - since the source code is final, also additions must be final.
            boolean atLeastOneResolved = false;
            for (Node oldNode : oldNeedMorePass) {
                if (!needMorePassThings.contains(oldNode)) {
                    atLeastOneResolved = true;
                    break;
                }
            }
            if (!atLeastOneResolved) {
                // there is a cycle
                for (Node unresolved : needMorePassThings) {
                    error(ambiguousExpression(unresolved));
                }
                break;
            }
        }
    }

    @Override
    public void visit(DataDB node) {
        setAddress(node);
        sizeBytes = 1;
        visitChildren(node);
    }

    @Override
    public void visit(DataDW node) {
        setAddress(node);
        sizeBytes = 2;
        visitChildren(node);
    }

    @Override
    public void visit(DataDS node) {
        setAddress(node);
        sizeBytes = 0;
        visitChildren(node);
        if (latestEval != null) {
            requireInvariant(latestEval, node, "DS count");
            advanceAddresses(latestEval.value);
        } else {
            logicalAddress = null;
            physicalAddress = null;
        }
    }

    @Override
    public void visit(PseudoEqu node) {
        sizeBytes = 0; // expected number of bytes will be known on usage (DB, DW, DS, instruction with expr, ORG)
        visitChildren(node);
        env.put(normalizeId(node.id), latestEval);

        // we don't need to re-evaluate the constant
        if (latestEval != null) {
            node.remove();
        }
    }

    @Override
    public void visit(PseudoSet node) {
        sizeBytes = 0; // expected number of bytes will be known on usage (DB, DW, DS, instruction with expr, ORG)
        String normalizedId = normalizeId(node.id);
        if (!doNotEvaluateVariables.contains(normalizedId)) {
            visitChildren(node);
            env.put(normalizedId, latestEval);

            if (forwardReferences.contains(normalizedId)) {
                // if there are forward references for this ID and the variable is redefined (defined more than once),
                // the second pass would evaluate the reference with the latest variable redefinition instead of the
                // first definition which appears after the reference. The reason is that references are evaluated by
                // looking at env - and env contains previously defined values which are "inherited" in upcoming passes.
                // So in the second pass env would contain the latest definition from the previous pass.
                doNotEvaluateVariables.add(normalizedId);
            }
        }
    }

    @Override
    public void visit(PseudoLabel node) {
        if (!evaluatedLabels.contains(node)) {
            Evaluated eval = node.eval(logicalAddress, env);
            env.put(normalizeId(node.label), eval);
            if (eval == null) {
                needMorePassThings.add(node);
            } else {
                evaluatedLabels.add(node);
            }
        }
        visitChildren(node);
    }

    @Override
    public void visit(PseudoOrg node) {
        setAddress(node);
        if (node.kind == PseudoOrg.Kind.ENT) {
            logicalAddress = physicalAddress;
            displacement = Displacement.INACTIVE;
            return;
        }

        if (node.kind == PseudoOrg.Kind.DISP) {
            if (displacement == Displacement.ACTIVE) {
                return;
            }
            if (displacement == Displacement.UNKNOWN) {
                needMorePassThings.add(node);
                logicalAddress = null;
                return;
            }
            displacement = Displacement.ACTIVE;
        }

        sizeBytes = 0;
        visitChildren(node);
        Optional<Evaluated> origin = node.collectChild(Evaluated.class);
        origin.ifPresent(value -> requireInvariant(value, node, "origin"));
        logicalAddress = origin.map(value -> value.value).orElse(null);
        if (node.kind == PseudoOrg.Kind.ORG && displacement == Displacement.INACTIVE) {
            physicalAddress = logicalAddress;
        }
    }

    @Override
    public void visit(PseudoIf node) {
        sizeBytes = 0;
        Optional<Evaluated> expr = node
                .collectChild(PseudoIfExpression.class)
                .flatMap(p -> {
                    visitChildren(p);
                    return p.collectChild(Evaluated.class);
                });

        if (expr.isEmpty()) {
            // Until the condition resolves, this block's size is unknown.
            logicalAddress = null;
            physicalAddress = null;
            if (canChangeDisplacement(node)) {
                displacement = Displacement.UNKNOWN;
            }
            return;
        }
        requireInvariant(expr.get(), node, "IF condition");
        if (expr.get().value == 0) {
            node.remove();
        } else {
            node.getChild(0).remove();
            visitChildren(node);
            node.exclude();
        }
    }

    @Override
    public void visit(InstrExpr node) {
        setAddress(node);
        sizeBytes = node.getExprSizeBytes();
        visitChildren(node);
        advanceAddresses(1); // opcode
    }

    @Override
    public void visit(InstrRegExpr node) {
        setAddress(node);
        sizeBytes = 1;
        visitChildren(node);
        advanceAddresses(1); // opcode
    }

    @Override
    public void visit(InstrRegPairExpr node) {
        setAddress(node);
        sizeBytes = 2;
        visitChildren(node);
        advanceAddresses(1); // opcode
    }

    @Override
    public void visit(InstrNoArgs node) {
        setAddress(node);
        advanceAddresses(1);
    }

    @Override
    public void visit(InstrRegReg node) {
        setAddress(node);
        advanceAddresses(1);
    }

    @Override
    public void visit(InstrReg node) {
        setAddress(node);
        advanceAddresses(1);
    }

    @Override
    public void visit(InstrRegPair node) {
        setAddress(node);
        advanceAddresses(1);
    }

    @Override
    public void visit(PseudoMacroCall node) {
        // save old current macro, including its params
        String oldCurrentMacroId = currentMacroId;
        Map<String, Evaluated> oldMacroParams = new HashMap<>();
        if (oldCurrentMacroId != null) {
            for (String macroParameter : macroArguments.get(oldCurrentMacroId)) {
                oldMacroParams.put(macroParameter, env.get(macroParameter));
            }
        }

        currentMacroId = normalizeId(node.id);
        macroArguments.put(currentMacroId, new ArrayList<>());
        visitChildren(node);

        // on macro exit, remove current macro arguments from env
        for (String macroParameter : macroArguments.get(currentMacroId)) {
            env.remove(macroParameter);
        }
        // and put back old current macro arguments to env
        oldMacroParams.forEach((macroParam, expr) -> env.put(macroParam, expr));

        macroArguments.remove(currentMacroId);
        currentMacroId = oldCurrentMacroId;
    }

    @Override
    public void visit(PseudoMacroArgument node) {
        sizeBytes = 0; // expected number of bytes will be known on usage (DB, DW, DS, instruction with expr, ORG)
        visitChildren(node, 1); // expected two children: ExprId and Expr*

        node.collectChild(ExprId.class)
                .ifPresent(exprId -> {
                    String macroParameter = normalizeId(exprId.id);
                    macroArguments.get(currentMacroId).add(macroParameter);
                    env.put(macroParameter, latestEval);
                });
    }

    @Override
    public void visit(Evaluated node) {
        latestEval = node;
        advanceAddresses(sizeBytes);
    }

    @Override
    public void visit(ExprInfix node) {
        evalExpr(node);
    }

    @Override
    public void visit(ExprNumber node) {
        evalExpr(node);
    }

    @Override
    public void visit(ExprUnary node) {
        evalExpr(node);
    }

    @Override
    public void visit(ExprCurrentAddress node) {
        evalExpr(node);
    }

    @Override
    public void visit(ExprId node) {
        evalExpr(node);
        if (latestEval == null) {
            forwardReferences.add(normalizeId(node.id));
        }
    }

    @Override
    public void visit(ExprString node) {
        if (node.getParent().filter(PseudoOrg.class::isInstance).isPresent()) {
            evalExpr(node);
            return;
        }
        // 2-byte sized strings are merged, for simplicity. 1-bytes will be added byte per byte.
        // hopefully this covers all cases.

        int strLen = node.string.length();
        if (sizeBytes == 2) {
            if (strLen > sizeBytes) {
                error(expressionIsBiggerThanExpected(node, sizeBytes, strLen));
            }
            int result = node.string.charAt(0);
            if (strLen > 1) {
                result |= (node.string.charAt(1) << 8);
            }
            Node evaluated = new Evaluated(node.position, result);
            node.addChild(evaluated);
            advanceAddresses(sizeBytes);
        } else {
            for (int i = 0; i < strLen; i++) {
                Node evaluated = new Evaluated(node.position, node.string.charAt(i));
                node.addChild(evaluated);
            }
            if (sizeBytes != 0) {
                advanceAddresses(strLen);
            }
        }
        node.exclude();
    }

    private void resetAddresses() {
        logicalAddress = 0;
        physicalAddress = 0;
        displacement = Displacement.INACTIVE;
    }

    private void setAddress(Node node) {
        if (logicalAddress != null) {
            node.setAddress(logicalAddress);
        }
    }

    private void advanceAddresses(int size) {
        if (logicalAddress != null) {
            logicalAddress += size;
        }
        if (physicalAddress != null) {
            physicalAddress += size;
        }
    }

    private static boolean canChangeDisplacement(Node node) {
        if (node instanceof PseudoOrg && ((PseudoOrg) node).kind != PseudoOrg.Kind.ORG) {
            return true;
        }
        return node.getChildren().stream().anyMatch(EvaluateExprVisitor::canChangeDisplacement);
    }

    private void requireInvariant(Evaluated value, Node node, String operand) {
        if (image != null) {
            image.requireInvariant(value.relocation, node.position, operand);
        }
    }

    private void evalExpr(Node node) {
        latestEval = node.eval(logicalAddress, env);
        if (latestEval != null) {
            latestEval = (Evaluated) latestEval.copy();
            node.replaceWith(latestEval);
        } else {
            needMorePassThings.add(node);
        }
        advanceAddresses(sizeBytes);
    }
}
