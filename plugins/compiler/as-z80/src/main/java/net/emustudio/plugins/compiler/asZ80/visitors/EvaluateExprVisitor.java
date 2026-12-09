/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.visitors;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.plugins.compiler.asZ80.ast.Evaluated;
import net.emustudio.plugins.compiler.asZ80.ast.Node;
import net.emustudio.plugins.compiler.asZ80.ast.Program;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDB;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDS;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDW;
import net.emustudio.plugins.compiler.asZ80.ast.expr.*;
import net.emustudio.plugins.compiler.asZ80.ast.pseudo.*;
import net.emustudio.plugins.compiler.asZ80.ast.instr.*;

import java.util.*;

import static net.emustudio.plugins.compiler.asZ80.CompileError.ambiguousExpression;
import static net.emustudio.plugins.compiler.asZ80.CompileError.directiveError;
import static net.emustudio.plugins.compiler.asZ80.CompileError.expressionIsBiggerThanExpected;
import static net.emustudio.plugins.compiler.asZ80.CompileError.valueOutOfBounds;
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
 * - no PseudoLabel
 */
public class EvaluateExprVisitor extends NodeVisitor {
    private static final int ADDRESS_SPACE_SIZE = 0x10000;

    private final Map<String, Evaluated> firstVariableValues = new HashMap<>();
    private final Set<String> assignedVariables = new HashSet<>();
    private final Map<String, List<String>> macroArguments = new HashMap<>();
    private final List<Map.Entry<Integer, String>> labels = new ArrayList<>();
    protected int currentAddress = 0;
    private int sizeBytes = 0;
    protected boolean doNotEvaluateCurrentAddress = false;
    private Evaluated latestEval;
    // Track unresolved nodes by identity and keep the underlying operand for repeat diagnostics.
    private Map<Node, Node> unresolved = new IdentityHashMap<>();
    private String currentMacroId;

    public List<Map.Entry<Integer, String>> labels() { return List.copyOf(labels); }

    @Override
    public void visit(Program node) {
        if (env == null) {
            this.env = node.env();
        }

        visitPass(node);

        while (!unresolved.isEmpty()) {
            Map<Node, Node> previous = unresolved;
            unresolved = new IdentityHashMap<>();

            visitPass(node);

            if (previous.keySet().stream().allMatch(unresolved::containsKey)) {
                unresolved.values().forEach(operand -> error(ambiguousExpression(operand)));
                break;
            }
        }
    }

    private void visitPass(Program program) {
        currentAddress = 0;
        doNotEvaluateCurrentAddress = false;
        // Unseen variables resolve to their first assignment from the previous pass.
        firstVariableValues.forEach(env::put);
        assignedVariables.clear();
        visitChildren(program);
    }

    @Override
    public void visit(DataDB node) {
        evaluateData(node, 1);
    }

    @Override
    public void visit(DataDW node) {
        evaluateData(node, 2);
    }

    private void evaluateData(Node node, int operandSize) {
        node.setAddress(currentAddress);
        for (Node operand : node.getChildren()) {
            sizeBytes = operandSize;
            operand.accept(this);
        }
    }

    @Override
    public void visit(DataDS node) {
        node.setAddress(currentAddress);
        Evaluated size = resolveOperand(node, 0);
        if (size == null) {
            doNotEvaluateCurrentAddress = true;
        } else if (size.value < 0) {
            fatalError(directiveError(node, "DS size must be nonnegative"));
        } else {
            advance(node, size.value);
        }
    }

    private Evaluated resolveOperand(Node node, int index) {
        Node operand = node.getChild(index);
        if (operand instanceof Evaluated) {
            return (Evaluated) operand;
        }

        Evaluated result = operand.eval(getCurrentAddress(), env);
        if (result == null) {
            unresolved.put(operand, operand);
        } else {
            result = new Evaluated(operand.position, result.value, result.isAddress);
            node.replaceChild(operand, List.of(result));
        }
        return result;
    }

    protected void advance(Node node, int bytes) {
        if (!doNotEvaluateCurrentAddress && bytes > 0) {
            checkSpan(node, currentAddress, bytes);
            currentAddress += bytes;
        }
    }

    private void checkSpan(Node node, int startAddress, int bytes) {
        if (startAddress < 0 || (long) startAddress + bytes > ADDRESS_SPACE_SIZE) {
            fatalError(directiveError(node, "Emission exceeds address 0xFFFF"));
        }
    }

    @Override
    public void visit(PseudoEqu node) {
        sizeBytes = 0; // expected number of bytes will be known on usage (DB, DW, DS, instruction with expr, ORG)
        visitChildren(node);
        env.put(normalizeId(node.id), latestEval);

        if (latestEval != null) {
            // we don't need to re-evaluate the constant
            node.remove();
        }
    }

    @Override
    public void visit(PseudoVar node) {
        sizeBytes = 0;
        latestEval = null;
        visitChildren(node);
        String id = normalizeId(node.id);
        env.put(id, latestEval);
        if (assignedVariables.add(id)) {
            firstVariableValues.put(id, latestEval);
        }
    }

    @Override
    public void visit(PseudoLabel node) {
        Evaluated eval = node.eval(getCurrentAddress(), env);
        env.put(normalizeId(node.label), eval);
        if (eval != null) {
            labels.add(new AbstractMap.SimpleImmutableEntry<>(eval.value, node.label));
            // we don't need to re-evaluate label
            node.exclude();
        } else {
            defer(node);
        }
        visitChildren(node);
    }

    @Override
    public void visit(PseudoOrg node) {
        node.setAddress(currentAddress);
        sizeBytes = 0;
        visitChildren(node);
        if (latestEval != null) {
            if (latestEval.value < 0 || latestEval.value >= ADDRESS_SPACE_SIZE) {
                fatalError(valueOutOfBounds(node, 0, ADDRESS_SPACE_SIZE - 1));
            }
            currentAddress = latestEval.value;
            doNotEvaluateCurrentAddress = false;
        } else {
            doNotEvaluateCurrentAddress = true;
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

        boolean includeBlock = expr.filter(p -> p.value != 0).isPresent();
        boolean excludeBlock = expr.filter(p -> p.value == 0).isPresent();

        if (includeBlock) {
            node.removeChild(node.getChild(0));
            node.exclude();
            visitChildren(node);
        } else if (excludeBlock) {
            node.remove();
        } else {
            // expr needs more pass - it means all exprCurrentAddress and pseudoLabel evaluations below must be ignored
            // until this expr is evaluated
            doNotEvaluateCurrentAddress = true;
        }
    }

    @Override
    public void visit(Instr node) {
        node.setAddress(currentAddress);
        sizeBytes = 0;
        visitChildren(node);
        Integer sb = node.getSizeBytes();
        if (sb != null) {
            advance(node, sb);
        }
    }

    @Override
    public void visit(InstrCB node) {
        node.setAddress(currentAddress);
        sizeBytes = 0;
        visitChildren(node);
        Integer sb = node.getSizeBytes();
        if (sb != null) {
            advance(node, sb);
        }
    }

    @Override
    public void visit(InstrED node) {
        node.setAddress(currentAddress);
        sizeBytes = 0;
        visitChildren(node);
        Integer sb = node.getSizeBytes();
        if (sb != null) {
            advance(node, sb);
        }
    }

    @Override
    public void visit(InstrXD node) {
        node.setAddress(currentAddress);
        sizeBytes = 0;
        visitChildren(node);
        Integer sb = node.getSizeBytes();
        if (sb != null) {
            advance(node, sb);
        }
    }

    @Override
    public void visit(InstrXDCB node) {
        node.setAddress(currentAddress);
        sizeBytes = 0;
        visitChildren(node);
        Integer sb = node.getSizeBytes();
        if (sb != null) {
            advance(node, sb);
        }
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
        advance(node, sizeBytes);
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
    }

    @Override
    public void visit(ExprString node) {
        int length = node.string.length();
        List<Node> values = new ArrayList<>();
        if (sizeBytes == 2) {
            if (length > sizeBytes) {
                error(expressionIsBiggerThanExpected(node, sizeBytes, length));
            }
            advance(node, sizeBytes);
            if (length == 0) {
                throw new CompileException(node.position, "Expected a one- or two-character string");
            }
            int result = node.string.charAt(0);
            if (length > 1) {
                result |= (node.string.charAt(1) << 8);
            }
            values.add(new Evaluated(node.position, result).setSizeBytes(2));
        } else {
            if (sizeBytes != 0) {
                advance(node, length);
            }
            Integer maxValue = node.getMaxValue();
            if (maxValue != null && length > 1) {
                error(expressionIsBiggerThanExpected(node, 1, length));
            }
            int byteMax = maxValue == null ? 0xFF : Math.min(maxValue, 0xFF);
            for (int i = 0; i < length; i++) {
                values.add(new Evaluated(node.position, node.string.charAt(i)).setMaxValue(byteMax));
            }
        }
        latestEval = values.size() == 1 ? (Evaluated) values.get(0) : null;
        node.getParent().ifPresent(parent -> parent.replaceChild(node, values));
    }

    protected void defer(Node node) {
        unresolved.put(node, node);
    }

    protected Integer getCurrentAddress() {
        return doNotEvaluateCurrentAddress ? null : currentAddress;
    }

    private void evalExpr(Node node) {
        latestEval = node.eval(getCurrentAddress(), env);
        if (latestEval != null) {
            // Defensive copy: env may return the same Evaluated object for different references to the same label.
            // Without copying, setMaxValue on one reference (e.g. from CALL with sizeBytes=2) would mutate the
            // object already attached as a child of another instruction (e.g. JR with sizeBytes=1).
            latestEval = (Evaluated) latestEval.copy();
            Integer maxVal = node.getMaxValue();
            if (maxVal != null) {
                latestEval.setMaxValue(maxVal);
            }
            node.getParent().ifPresent(p -> p.replaceChild(node, List.of(latestEval)));
        } else {
            defer(node);
        }
        advance(node, sizeBytes);
    }
}
