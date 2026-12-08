/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.visitors;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.IncludePaths;
import net.emustudio.plugins.compiler.asZ80.ast.Evaluated;
import net.emustudio.plugins.compiler.asZ80.ast.Node;
import net.emustudio.plugins.compiler.asZ80.ast.Program;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataAlign;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDB;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataIncbin;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDS;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDW;
import net.emustudio.plugins.compiler.asZ80.ast.expr.*;
import net.emustudio.plugins.compiler.asZ80.ast.pseudo.*;
import net.emustudio.plugins.compiler.asZ80.ast.instr.*;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.*;

import static net.emustudio.plugins.compiler.asZ80.CompileError.ambiguousExpression;
import static net.emustudio.plugins.compiler.asZ80.CompileError.couldNotReadFile;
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
    private static final int MAX_REPEAT_ITERATIONS = 100_000;

    private final Map<Path, byte[]> binaries = new HashMap<>();
    private Map<Node, Node> unresolvedRepeatOperands = new IdentityHashMap<>();
    private int repeatIterations;
    private final Map<String, Evaluated> firstVariableValues = new HashMap<>();
    private final Set<String> assignedVariables = new HashSet<>();
    private final Map<String, List<String>> macroArguments = new HashMap<>();
    private final List<Map.Entry<Integer, String>> labels = new ArrayList<>();
    private int currentAddress = 0;
    private int sizeBytes = 0;
    private boolean doNotEvaluateCurrentAddress = false;
    private Evaluated latestEval;
    // tracks unresolved nodes by identity: equal-looking nodes at different places must stay distinct
    private Set<Node> needMorePassThings = Collections.newSetFromMap(new IdentityHashMap<>());
    private String currentMacroId;

    public List<Map.Entry<Integer, String>> labels() { return List.copyOf(labels); }

    @Override
    public void visit(Program node) {
        if (env == null) {
            this.env = node.env();
        }

        visitPass(node);

        Set<Node> oldNeedMorePass;
        while (!needMorePassThings.isEmpty()) {
            oldNeedMorePass = needMorePassThings;
            needMorePassThings = Collections.newSetFromMap(new IdentityHashMap<>());

            visitPass(node);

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
                    error(ambiguousExpression(unresolvedRepeatOperands.getOrDefault(unresolved, unresolved)));
                }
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
        unresolvedRepeatOperands.clear();
        repeatIterations = 0;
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
        resolveFill(node);
        if (size == null) {
            doNotEvaluateCurrentAddress = true;
        } else if (size.value < 0) {
            fatalError(directiveError(node, "DS size must be nonnegative"));
        } else {
            advance(node, size.value);
        }
    }

    @Override
    public void visit(DataAlign node) {
        node.setAddress(currentAddress);
        Evaluated boundary = resolveOperand(node, 0);
        resolveFill(node);
        if (boundary == null) {
            doNotEvaluateCurrentAddress = true;
        } else if (boundary.value <= 0) {
            fatalError(directiveError(node, "ALIGN boundary must be positive"));
        } else if (!doNotEvaluateCurrentAddress) {
            int remainder = currentAddress % boundary.value;
            int padding = remainder == 0 ? 0 : boundary.value - remainder;
            node.setPadding(padding);
            advance(node, padding);
        }
    }

    private void resolveFill(Node node) {
        if (node.getChildrenCount() == 2) {
            Node operand = node.getChild(1);
            if (operand instanceof ExprString) {
                String value = ((ExprString) operand).string;
                if (value.length() != 1) {
                    fatalError(directiveError(operand, "Fill must be a single byte"));
                }
                if (value.charAt(0) > 255) {
                    fatalError(valueOutOfBounds(operand, -128, 255));
                }
            }
            Evaluated fill = resolveOperand(node, 1);
            if (fill != null && (fill.value < -128 || fill.value > 255)) {
                fatalError(valueOutOfBounds(node.getChild(1), -128, 255));
            }
        }
    }

    @Override
    public void visit(DataIncbin node) {
        node.setAddress(currentAddress);
        if (node.bytes() == null) {
            try {
                Path path = IncludePaths.resolve(Path.of(node.position.fileName), node.filename);
                node.setBytes(binaries.computeIfAbsent(path, file -> readBinary(node, file)));
            } catch (InvalidPathException e) {
                throw new CompileException(node.position, "Invalid binary file path: " + node.filename, e);
            }
        }
        advance(node, node.bytes().length);
    }

    private byte[] readBinary(DataIncbin node, Path path) {
        try (InputStream input = Files.newInputStream(path)) {
            byte[] bytes = input.readNBytes(ADDRESS_SPACE_SIZE + 1);
            if (bytes.length > ADDRESS_SPACE_SIZE) {
                checkSpan(node, 0, bytes.length);
            }
            return bytes;
        } catch (IOException e) {
            throw new CompileException(node.position, couldNotReadFile(node, path.toString(), e).msg, e);
        }
    }

    @Override
    public void visit(PseudoAssert node) {
        Evaluated assertion = resolveOperand(node, 0);
        if (assertion != null) {
            if (assertion.value == 0) {
                throw new CompileException(node.position, node.message);
            }
            node.remove();
        }
    }

    @Override
    public void visit(PseudoRepeat node) {
        if (node.isExpanded()) {
            reserveIterations(node, node.iterations());
            advance(node, node.byteCount());
            return;
        }

        Evaluated count = resolveOperand(node, 0);
        if (count == null) {
            doNotEvaluateCurrentAddress = true;
        } else if (count.value < 0) {
            fatalError(directiveError(node, "Repeat count must be nonnegative"));
        } else if (count.value == 0) {
            node.expand(List.of(), 0, 0);
        } else if (doNotEvaluateCurrentAddress) {
            needMorePassThings.add(node);
        } else {
            expandRepeat(node, count.value);
        }
    }

    private void expandRepeat(PseudoRepeat node, int count) {
        if (count > MAX_REPEAT_ITERATIONS - repeatIterations) {
            repeatLimitExceeded(node);
        }

        int startAddress = currentAddress;
        int previousIterations = repeatIterations;
        Integer outerIndex = env.getRepeatIndex();
        Set<Node> unresolvedBeforeRepeat = needMorePassThings;
        Set<Node> unresolvedInIteration = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Node> template = node.getChildren().subList(1, node.getChildrenCount());
        PseudoRepeat output = new PseudoRepeat(node.position);
        Node unresolvedOperand = null;
        Map<Node, Node> unresolvedOutsideRepeat = unresolvedRepeatOperands;
        unresolvedRepeatOperands = new IdentityHashMap<>();
        needMorePassThings = unresolvedInIteration;
        try {
            for (int index = 0; index < count; index++) {
                reserveIterations(node, 1);
                env.setRepeatIndex(index);
                int iterationAddress = currentAddress;
                PseudoRepeat iteration = new PseudoRepeat(node.position);
                for (Node statement : template) {
                    iteration.addChild(statement.copy());
                }
                visitChildren(iteration);

                if (!unresolvedInIteration.isEmpty() && unresolvedOperand == null) {
                    Node unresolved = unresolvedInIteration.iterator().next();
                    unresolvedOperand = unresolvedRepeatOperands.getOrDefault(unresolved, unresolved);
                    output = new PseudoRepeat(node.position);
                }
                unresolvedInIteration.clear();
                unresolvedRepeatOperands.clear();
                if (doNotEvaluateCurrentAddress) {
                    break;
                }
                if (unresolvedOperand == null && currentAddress != iterationAddress) {
                    appendRepeatOutput(iteration, output);
                }
            }
        } finally {
            needMorePassThings = unresolvedBeforeRepeat;
            unresolvedRepeatOperands = unresolvedOutsideRepeat;
            env.setRepeatIndex(outerIndex);
        }
        if (unresolvedOperand == null) {
            node.expand(output.getChildren(), repeatIterations - previousIterations, currentAddress - startAddress);
        } else {
            unresolvedRepeatOperands.put(node, unresolvedOperand);
            needMorePassThings.add(node);
        }
    }

    private void appendRepeatOutput(Node block, Node output) {
        for (Node statement : block.getChildren()) {
            if (statement instanceof PseudoMacroCall || statement instanceof PseudoRepeat) {
                appendRepeatOutput(statement, output);
            } else if (emitsBytes(statement)) {
                output.addChild(statement);
            }
        }
    }

    private boolean emitsBytes(Node statement) {
        if (statement instanceof DataDS) {
            return ((Evaluated) statement.getChild(0)).value > 0;
        }
        if (statement instanceof DataAlign) {
            return ((DataAlign) statement).padding() > 0;
        }
        if (statement instanceof DataIncbin) {
            return ((DataIncbin) statement).bytes().length > 0;
        }
        if (statement instanceof DataDB || statement instanceof DataDW) {
            return statement.getChildrenCount() > 0;
        }
        return !(statement instanceof PseudoMacroArgument);
    }

    private void reserveIterations(PseudoRepeat node, int count) {
        if (count > MAX_REPEAT_ITERATIONS - repeatIterations) {
            repeatLimitExceeded(node);
        }
        repeatIterations += count;
    }

    private void repeatLimitExceeded(PseudoRepeat node) {
        fatalError(directiveError(node, "Repeat iteration limit exceeded (" + MAX_REPEAT_ITERATIONS + ")"));
    }

    private Evaluated resolveOperand(Node node, int index) {
        Node operand = node.getChild(index);
        if (operand instanceof Evaluated) {
            return (Evaluated) operand;
        }

        Evaluated result = operand.eval(getCurrentAddress(), env);
        if (result == null) {
            needMorePassThings.add(operand);
        } else {
            result = new Evaluated(operand.position, result.value, result.isAddress);
            node.replaceChild(operand, List.of(result));
        }
        return result;
    }

    private void advance(Node node, int bytes) {
        if (!doNotEvaluateCurrentAddress && bytes > 0) {
            checkSpan(node, currentAddress, bytes);
            currentAddress += bytes;
        }
    }

    private void checkSpan(Node node, int startAddress, int bytes) {
        if (bytes > ADDRESS_SPACE_SIZE - startAddress) {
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
            needMorePassThings.add(node);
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
        Integer callerIndex = env.getRepeatIndex();
        try {
            for (Node child : node.getChildren()) {
                env.setRepeatIndex(child instanceof PseudoMacroArgument ? callerIndex : null);
                child.accept(this);
            }
        } finally {
            env.setRepeatIndex(callerIndex);
        }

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
    public void visit(ExprRepeatIndex node) {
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

    private Integer getCurrentAddress() {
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
            needMorePassThings.add(node);
        }
        advance(node, sizeBytes);
    }
}
