/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086.visitors;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.antlr.SyntaxErrorListener;
import net.emustudio.plugins.compiler.as8086.As8086BaseVisitor;
import net.emustudio.plugins.compiler.as8086.As8086Parser;
import net.emustudio.plugins.compiler.as8086.visitors.ExpandIncludesVisitor.SourceItem;
import net.emustudio.plugins.compiler.as8086.visitors.ExpandIncludesVisitor.SourceProgram;
import org.antlr.v4.runtime.*;
import org.antlr.v4.runtime.tree.TerminalNode;

import java.util.*;
import java.util.function.Consumer;

import static net.emustudio.plugins.compiler.as8086.As8086Parser.*;
import static net.emustudio.plugins.compiler.as8086.visitors.CreateExprVisitor.position;
import static net.emustudio.plugins.compiler.as8086.visitors.CreateExprVisitor.upper;
import static net.emustudio.plugins.compiler.as8086.visitors.ExpandIncludesVisitor.isEnd;

/**
 * Collects macro definitions before expanding calls in source order. Each expanded line is parsed
 * again so a parameter can stand for an expression, register, memory operand, or complete list
 * of data initializers. The resulting lines go through the normal declaration and code generation passes.
 */
public final class ExpandMacrosVisitor extends As8086BaseVisitor<Void> {
    private final Consumer<CompilerMessage> messages;
    private final Map<String, Macro> macros = new HashMap<>();
    private final Set<String> occupiedNames = new HashSet<>();
    private final Set<String> activeMacros = new HashSet<>();
    private final List<LineContext> expanded = new ArrayList<>();
    private CommonTokenStream source;
    private int nextLocal;
    private boolean ended;

    /**
     * Creates the visitor.
     *
     * @param messages receives syntax errors in expanded lines, at the position of the macro call
     */
    public ExpandMacrosVisitor(Consumer<CompilerMessage> messages) {
        this.messages = messages;
    }

    private static List<Token> substitute(List<Token> body, Map<String, List<Token>> replacements, Token invocation) {
        List<Token> result = new ArrayList<>();
        for (Token token : body) {
            List<Token> replacement = token.getType() == ID ? replacements.get(upper(token.getText())) : null;
            for (Token original : replacement == null ? List.of(token) : replacement) {
                CommonToken copy = new CommonToken(invocation);
                copy.setType(original.getType());
                copy.setText(original.getText());
                result.add(copy);
            }
        }
        return result;
    }

    private static List<Token> tokens(CommonTokenStream input, ParserRuleContext context, int trim) {
        List<Token> result = new ArrayList<>();
        for (int i = context.start.getTokenIndex() + trim; i <= context.stop.getTokenIndex() - trim; i++) {
            Token token = input.get(i);
            if (token.getChannel() == Token.DEFAULT_CHANNEL) {
                result.add(token);
            }
        }
        return result;
    }

    private static CompileException error(Token token, String message) {
        return new CompileException(message, position(token));
    }

    /**
     * Expands the parsed program through the first effective {@code END}.
     *
     * @param program parsed source with includes already expanded
     * @return ordinary source lines and expanded macro bodies in emission order
     */
    public List<LineContext> expand(SourceProgram program) {
        Set<CommonTokenStream> sources = new HashSet<>();
        for (SourceItem item : program.items) {
            source = item.tokens;
            if (sources.add(source)) {
                for (Token token : source.getTokens()) {
                    if (token.getType() == ID) {
                        occupiedNames.add(upper(token.getText()));
                    }
                }
            }
            if (item.tree.macroDefinition() != null) {
                visit(item.tree.macroDefinition());
            }
        }
        for (SourceItem item : program.items) {
            source = item.tokens;
            if (item.tree.line() != null) {
                visit(item.tree.line());
            }
            if (ended) {
                break;
            }
        }
        return List.copyOf(expanded);
    }

    /**
     * Returns the macro names for checking collisions with program declarations.
     *
     * @return case-folded names of the collected macros
     */
    public Set<String> names() {
        return Set.copyOf(macros.keySet());
    }

    /**
     * Records the ordered parameter names, local declarations, and body tokens for one macro.
     */
    @Override
    public Void visitMacroDefinition(MacroDefinitionContext definition) {
        List<String> parameters = new ArrayList<>();
        Map<String, Token> locals = new LinkedHashMap<>();
        Set<String> names = new HashSet<>();
        if (definition.macroNames() != null) {
            for (TerminalNode parameter : definition.macroNames().ID()) {
                parameters.add(uniqueName(names, parameter.getSymbol()));
            }
        }
        for (MacroLocalContext declaration : definition.macroLocal()) {
            for (TerminalNode local : declaration.macroNames().ID()) {
                Token token = local.getSymbol();
                locals.put(uniqueName(names, token), token);
            }
        }
        List<List<Token>> body = new ArrayList<>();
        for (MacroBodyLineContext line : definition.macroBodyLine()) {
            body.add(tokens(source, line, 0));
        }
        Token name = definition.ID().getSymbol();
        if (macros.putIfAbsent(upper(name.getText()), new Macro(parameters, locals, body)) != null) {
            throw error(name, "Duplicate macro " + name.getText());
        }
        return null;
    }

    @Override
    public Void visitLine(LineContext line) {
        expandLine(line, source);
        return null;
    }

    private void expandLine(LineContext line, CommonTokenStream input) {
        MacroCallContext call = line.macroCall();
        if (call == null) {
            expanded.add(line);
            ended = isEnd(line);
            return;
        }
        if (!line.label().isEmpty()) {
            expanded.add(line);
        }
        Token invocation = call.ID().getSymbol();
        String name = upper(invocation.getText());
        Macro macro = macros.get(name);
        if (macro == null) {
            throw error(invocation, "Undefined macro " + invocation.getText());
        }
        List<MacroArgumentContext> arguments = call.macroArgument();
        if (arguments.size() != macro.parameters.size()) {
            throw error(invocation, "Macro " + invocation.getText() + " expects " + macro.parameters.size()
                    + " argument(s), got " + arguments.size());
        }
        if (!activeMacros.add(name)) {
            throw error(invocation, "Recursive macro call " + invocation.getText());
        }
        try {
            Map<String, List<Token>> replacements = new HashMap<>();
            for (int i = 0; i < arguments.size(); i++) {
                MacroArgumentContext argument = arguments.get(i);
                replacements.put(macro.parameters.get(i), tokens(input, argument, argument.macroText() == null ? 0 : 1));
            }
            macro.locals.forEach((local, token) -> replacements.put(local, List.of(localName(token))));
            String sourceName = invocation.getInputStream().getSourceName();
            SyntaxErrorListener errors = new SyntaxErrorListener(position(invocation).getFile(), messages);
            for (List<Token> lineTokens : macro.body) {
                List<Token> substituted = substitute(lineTokens, replacements, invocation);
                if (!substituted.isEmpty()) {
                    CommonTokenStream expandedTokens = new CommonTokenStream(new ListTokenSource(substituted, sourceName));
                    As8086Parser parser = new As8086Parser(expandedTokens);
                    parser.removeErrorListeners();
                    parser.addErrorListener(errors);
                    LineContext expandedLine = parser.expandedLine().line();
                    if (parser.getNumberOfSyntaxErrors() != 0) {
                        break;
                    }
                    if (expandedLine.includeDirective() != null) {
                        throw error(invocation, "INCLUDE is only allowed in source lines outside macro definitions");
                    }
                    expandLine(expandedLine, expandedTokens);
                }
                if (ended) {
                    break;
                }
            }
        } finally {
            activeMacros.remove(name);
        }
    }

    private Token localName(Token declaration) {
        String name;
        do {
            name = "??" + upper(Integer.toHexString(nextLocal++));
        } while (!occupiedNames.add(name));
        CommonToken token = new CommonToken(declaration);
        token.setText(name);
        return token;
    }

    private String uniqueName(Set<String> names, Token token) {
        String name = upper(token.getText());
        if (!names.add(name)) {
            throw error(token, "Duplicate macro parameter or local name " + token.getText());
        }
        return name;
    }

    private static final class Macro {
        final List<String> parameters;
        final Map<String, Token> locals;
        final List<List<Token>> body;

        Macro(List<String> parameters, Map<String, Token> locals, List<List<Token>> body) {
            this.parameters = parameters;
            this.locals = locals;
            this.body = body;
        }
    }
}
