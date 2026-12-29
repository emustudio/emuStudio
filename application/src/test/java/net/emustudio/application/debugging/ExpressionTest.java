/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.application.debugging.ExpressionException;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.debugging.ValueType;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ExpressionTest {
    private static final int PC = 0x1234;

    private final AnnotationStore annotations = new AnnotationStore();
    private final DebuggingImpl debugging = new DebuggingImpl(annotations);
    private final CPUContext context = mock(CPUContext.class);
    private final Decoder decoder = mock(Decoder.class);

    @Before
    public void setUp() throws InvalidInstructionException {
        CPU cpu = mock(CPU.class);
        when(cpu.getAddressSpaceSize()).thenReturn(0x10000);
        when(context.getInstructionLocation()).thenReturn(PC);
        when(context.getRunState()).thenReturn(CPU.RunState.STATE_STOPPED_BREAK);
        when(context.getMeasuredFrequencyKHz()).thenReturn(2000.0);
        when(context.getDecoder()).thenReturn(decoder);
        doThrow(new InvalidInstructionException("bad")).when(decoder).decode(anyInt());
        doReturn(new DecodedInstruction(PC, 3, "jmp 0", new byte[]{(byte) 0xC3, 0, 0})).when(decoder).decode(PC);
        doReturn(new DecodedInstruction(0xFFFF, 3, "nop", new byte[]{1, 2, 3})).when(decoder).decode(0xFFFF);
        debugging.attach(cpu, context);
    }

    private String eval(String expression) throws ExpressionException {
        return debugging.compile(expression).evaluate();
    }

    private String at(String expression, int address) throws ExpressionException {
        return debugging.compile(expression).evaluateAt(address).getText();
    }

    private void assertCompileError(String expression, String message, int position) {
        ExpressionException e = assertThrows(ExpressionException.class, () -> debugging.compile(expression));
        assertEquals(message, e.getMessage());
        assertEquals(position, e.getPosition());
    }

    @Test
    public void testFormatIsTheOutermostFunction() {
        debugging.register(Symbol.value("a", "Register A", ValueType.number(8), () -> 5));
        assertFormatted("bin(a + 1)", "a + 1", Format.BINARY);
        assertFormatted("bin(a, 4 + 4)", "hex( a, 4 + 4 )", Format.BINARY);
        assertFormatted("dec(len(a) + 1)", "hex(len(a) + 1, 8)", Format.DECIMAL);
        assertFormatted("a", "chr(a)", Format.DEFAULT);
        assertFormatted("flt(a)", "hex(a, 8)", Format.FLOAT);
        assertFormatted("hex(hex(1) == hex(2))", "hex(1) == hex(2)", Format.HEXADECIMAL);
        assertEquals(Optional.of(Format.SIGNED), debugging.compileOrInvalid("sdec(a)").getFormat());
        assertEquals(Optional.empty(), debugging.compileOrInvalid("a +").getFormat());
        assertEquals(Optional.empty(), debugging.compileOrInvalid("'text'").getFormat());
    }

    @Test
    public void testPrecedenceIsAsInC() throws ExpressionException {
        assertEquals("0x07", eval("1 + 2 * 3"));
        assertEquals("0x09", eval("(1 + 2) * 3"));
        assertEquals("0x08", eval("1 << 2 + 1"));
        assertEquals("0x03", eval("1 | 2 & 3"));
        assertEquals("0x07", eval("6 ^ 3 & 1"));
        assertEquals("0x1", eval("1 & 2 == 2"));
        assertEquals("0x1", eval("0 || 2 && 3"));
        assertEquals("0x1", eval("1 < 2 == 1"));
        assertEquals("0x05", eval("10 - 2 - 3"));
        assertEquals("0x02", eval("100 / 10 / 5"));
        assertEquals("0x04", eval("0 ? 2 : 1 ? 4 : 5"));
        assertEquals("0x03", eval(" 1+\t2 "));
    }

    @Test
    public void testUnaryOperators() throws ExpressionException {
        assertEquals("0xFFFFFFFFFFFFFFFF", eval("-1"));
        assertEquals("0xFFFFFFFFFFFFFFFF", eval("~0"));
        assertEquals("0x01", eval("- -1"));
        assertEquals("0x1", eval("!0"));
        assertEquals("0x0", eval("!5"));
        assertEquals("0x05", eval("+5"));
    }

    @Test
    public void testNumbersAreUnsigned() throws ExpressionException {
        assertEquals("0x1", eval("-1 > 1"));
        assertEquals("0x7FFFFFFFFFFFFFFF", eval("-1 / 2"));
        assertEquals("0x05", eval("-1 % 10"));
        assertEquals("0x01", eval("-1 >> 63"));
        assertEquals("0x00", eval("1 << 64"));
        assertEquals("0x00", eval("-1 >> 100"));
    }

    @Test
    public void testLiterals() throws ExpressionException {
        assertEquals("18", eval("dec(0x10 + 2)"));
        assertEquals("16", eval("dec(10h)"));
        assertEquals("16", eval("dec(0Fh + 1)"));
        assertEquals("5", eval("dec(0b101)"));
        assertEquals("5", eval("dec(101b)"));
        assertEquals("15", eval("dec(17o + 0)"));
        assertEquals("15", eval("dec(17q)"));
        assertEquals("10", eval("dec(10d)"));
        assertEquals("65", eval("dec('A')"));
        assertEquals("a b", eval("\"a b\""));
    }

    @Test
    public void testTexts() throws ExpressionException {
        assertEquals("abcd", eval("\"ab\" + \"cd\""));
        assertEquals("x0x01", eval("\"x\" + 1"));
        assertEquals("PC=0x1234", eval("\"PC=\" + pc"));
        assertEquals("0x1", eval("\"ab\" == \"ab\""));
        assertEquals("0x1", eval("\"ab\" != \"a\""));
        assertEquals("0x1", eval("state == \"breakpoint\""));
        assertEquals("yes", eval("1 ? \"yes\" : 2"));
        assertEquals("0x02", eval("0 ? \"yes\" : 2"));
    }

    @Test
    public void testLogicalOperatorsAndConditionSkipUnusedOperands() throws ExpressionException {
        assertEquals("0x0", eval("0 && 1 / 0"));
        assertEquals("0x1", eval("1 || 1 / 0"));
        assertEquals("0x05", eval("1 ? 5 : 1 / 0"));
    }

    @Test
    public void testNamesIgnoreCase() throws ExpressionException {
        debugging.register(Symbol.value("a", "Register A", ValueType.number(8), () -> 5));
        assertEquals("0x1234", eval("PC"));
        assertEquals("0x05", eval("A"));
        assertEquals("0x0005", eval("Hex(A, 16)"));
    }

    @Test
    public void testAddressBuiltins() throws ExpressionException {
        assertEquals("0x1234", eval("pc"));
        assertEquals("0x1234", eval("addr"));
        assertEquals("0x0020", at("addr", 0x20));
        assertEquals("0x1234", at("pc", 0x20));
        assertEquals("0x03", eval("len"));
        assertEquals("0x03", eval("len()"));
        assertEquals("0x1237", eval("next"));
        assertEquals("0x0002", eval("next(0xFFFF)"));
        assertEquals("0x0002", eval("next(0x1FFFF)"));
    }

    @Test
    public void testInstructionBuiltins() throws ExpressionException {
        assertEquals("jmp 0", eval("instr"));
        assertEquals("nop", at("instr()", 0xFFFF));
        assertEquals("nop", eval("instr(0xFFFF)"));
        assertEquals("C3 00 00", eval("opcode()"));
        assertEquals("unknown", eval("instr(0x10)"));
        assertEquals("", eval("opcode(0x10)"));
        assertEquals("error: no instruction at the address", eval("len(0x10)"));
        assertEquals("error: no instruction at the address", eval("next(0x10)"));
    }

    @Test
    public void testStateAndFrequency() throws ExpressionException {
        assertEquals("breakpoint", eval("state"));
        assertEquals("2.00 MHz", eval("freq"));
        assertEquals("N/A", DebuggingImpl.formatFrequency(Double.NaN));
        assertEquals("unlimited", DebuggingImpl.formatFrequency(Double.POSITIVE_INFINITY));
        assertEquals("999.50 kHz", DebuggingImpl.formatFrequency(999.5));
        assertEquals("3.50 GHz", DebuggingImpl.formatFrequency(3_500_000));
    }

    @Test
    public void testLabelsAndComments() throws ExpressionException {
        annotations.add(Annotation.ofPlugin(1, PC, PC + 1, Annotations.Kind.LABEL, "start", null));
        annotations.add(Annotation.ofPlugin(1, PC - 1, PC + 4, Annotations.Kind.LABEL, "main", null));
        annotations.add(Annotation.ofPlugin(1, PC, PC + 1, Annotations.Kind.LABEL, " ", null));
        annotations.add(Annotation.ofPlugin(1, PC - 2, PC + 1, Annotations.Kind.COMMENT, "first", null));
        annotations.add(Annotation.ofUser(PC, PC + 1, Annotations.Kind.COMMENT, "second"));

        assertEquals("main, start", eval("label()"));
        assertEquals("first; second", eval("comment"));
        assertEquals("main", eval("label(pc + 2)"));
        assertEquals("", at("comment()", 0));
    }

    @Test
    public void testFormatters() throws ExpressionException {
        debugging.register(Symbol.value("a", "Register A", ValueType.number(8), () -> 0xFF));
        assertEquals("0xFF", eval("hex(255)"));
        assertEquals("0x00FF", eval("hex(255, 16)"));
        assertEquals("0x0100", eval("hex(256)"));
        assertEquals("0xFF", eval("hex(a)"));
        assertEquals("0x1234", eval("hex(pc)"));
        assertEquals("18446744073709551615", eval("dec(-1)"));
        assertEquals("-1", eval("sdec(255, 8)"));
        assertEquals("-1", eval("sdec(a)"));
        assertEquals("255", eval("sdec(a, 16)"));
        assertEquals(Numbers.formatBinary(5, 4), eval("bin(5, 4)"));
        assertEquals(Numbers.formatBinary(0xFF, 8), eval("bin(a)"));
        assertEquals("A", eval("chr(65)"));
        assertEquals(".", eval("chr(1)"));
        assertEquals("377o", eval("oct(255)"));
        assertEquals("000377o", eval("oct(255, 16)"));
        assertEquals("1.5", eval("flt(0x3FC00000, 32)"));
        assertEquals("1.5", eval("flt(3FF8000000000000h)"));
        assertEquals("error: flt needs 32 or 64 bits, not 16", eval("flt(1, 8 + 8)"));
        assertEquals("error: flt needs 32 or 64 bits, not 8", eval("flt(a)"));
        assertEquals("error: bits must be from 1 to 64, not 65", eval("hex(1, 64 + 1)"));
    }

    @Test
    public void testPluginSymbols() throws ExpressionException {
        debugging.register(Symbol.value("a", "Register A", ValueType.number(8), () -> 0x1FF));
        debugging.register(Symbol.value("model", "Model", ValueType.TEXT, () -> "Z80"));
        debugging.register(Symbol.function("mem", "Memory", ValueType.number(8), List.of(ValueType.number(16)),
                args -> args.number(0) & 0xFF));
        debugging.register(Symbol.function("upper", "Upper case", ValueType.TEXT, List.of(ValueType.TEXT),
                args -> args.text(0).toUpperCase()));
        debugging.register(Symbol.function("fail", "Fails", ValueType.number(8), List.of(), args -> {
            throw new IllegalStateException("boom");
        }));

        assertEquals("0xFF", eval("a"));
        assertEquals("Z80", eval("model"));
        assertEquals("0x45", eval("mem(0x12345)"));
        assertEquals("ABC", eval("upper(\"abc\")"));
        assertEquals("error: fail: boom", eval("fail()"));
    }

    @Test
    public void testSignedSymbolMakesCalculationsSigned() throws ExpressionException {
        debugging.register(Symbol.value("acc", "Accumulator", ValueType.signed(32), () -> 0xFFFFFFF6L));

        assertEquals("-10", eval("acc"));
        assertEquals("0x1", eval("acc < 0"));
        assertEquals("0x0", eval("5 <= acc"));
        assertEquals("0x1", eval("acc == -10"));
        assertEquals("-5", eval("acc / 2"));
        assertEquals("-1", eval("acc % 3"));
        assertEquals("-1", eval("acc >> 64"));
        assertEquals("10", eval("-acc"));
        assertEquals("-10", eval("dec(acc)"));
        assertEquals("0xFFFFFFF6", eval("hex(acc)"));
        assertEquals("0x1", eval("-1 > pc"));
    }

    @Test
    public void testTextOfPluginIsReadAsNumberWhereNeeded() throws ExpressionException {
        List<String> registers = List.of("12", "-3", "", "'12'", "abc");
        debugging.register(Symbol.function("r", "Register", ValueType.TEXT, List.of(ValueType.number(31)),
                arguments -> registers.get((int) arguments.number(0))));

        assertEquals("0x1", eval("r(0) > 10"));
        assertEquals("0x1", eval("r(1) < r(0)"));
        assertEquals("9", eval("r(0) + r(1)"));
        assertEquals("0x0C", eval("hex(r(0))"));
        assertEquals("-3", eval("+r(r(1) + 4)"));
        assertEquals("no", eval("r(2) ? \"yes\" : \"no\""));
        assertEquals("0x1", eval("r(0) == 12"));
        assertEquals("0x1", eval("r(2) == 0"));
        assertEquals("0x1", eval("r(3) != 12"));
        assertEquals("0x1", eval("r(4) == \"abc\" && r(4) != 0"));
        assertEquals("r0=12", eval("\"r0=\" + r(0)"));
        assertEquals("error: 'abc' is not a number", eval("r(4) > 1"));
    }

    @Test
    public void testWordsAreReadFromMemoryOfBytes() throws ExpressionException {
        debugging.register(Symbol.function("mem", "Memory", ValueType.number(8), List.of(ValueType.number(16)),
                args -> args.number(0) + 1));
        debugging.register(Symbol.function("mem16", "Of the plugin", ValueType.number(16), List.of(ValueType.number(16)),
                args -> 0xBEEF));
        debugging.finishInitialization();

        assertEquals("0xBEEF", eval("mem16(0)"));
        assertEquals("0x1112", eval("mem16be(0x10)"));
        assertEquals("0x14131211", eval("mem32(0x10)"));
        assertEquals("0x11121314", eval("mem32be(0x10)"));
        assertEquals("the address wraps", "0xFF000102", eval("mem32be(0xFFFE)"));
    }

    @Test
    public void testCompileSeesOnlyRegisteredSymbols() throws ExpressionException {
        assertCompileError("a", "unknown symbol 'a'", 0);
        debugging.register(Symbol.value("a", "Register A", ValueType.number(8), () -> 1));
        assertEquals("0x01", eval("a"));
    }

    @Test
    public void testCompileErrorsHavePositions() {
        assertCompileError("", "the expression is empty", 0);
        assertCompileError("  ", "the expression is empty", 0);
        assertCompileError("1 +", "a value is missing at the end", 3);
        assertCompileError("(1", "')' is missing at the end", 2);
        assertCompileError("(1 2)", "')' expected", 3);
        assertCompileError("1 2", "unexpected 2", 2);
        assertCompileError("1 )", "unexpected )", 2);
        assertCompileError("1 + foo", "unknown symbol 'foo'", 4);
        assertCompileError("ffh", "unknown symbol 'ffh'", 0);
        assertCompileError("1 + \"abc", "missing \" at the end", 4);
        assertCompileError("'ab'", "a character must be one letter", 0);
        assertCompileError("1 $ 2", "unexpected character $", 2);
        assertCompileError("0x", "invalid number 0x", 0);
        assertCompileError("1 ? 2", "':' is missing at the end", 5);
        assertCompileError("\"a\" * 2", "operator * needs numbers, not texts", 4);
        assertCompileError("-\"a\"", "operator - needs a number, not a text", 0);
        assertCompileError("\"a\" ? 1 : 2", "the condition must be a number", 0);
        assertCompileError("hex(\"a\")", "argument 1 of 'hex' must be a number", 4);
        assertCompileError("hex()", "'hex' takes 1 or 2 arguments, not 0", 0);
        assertCompileError("dec(1, 2)", "'dec' takes 1 argument, not 2", 0);
        assertCompileError("pc(1)", "'pc' takes no arguments, not 1", 0);
        assertCompileError("hex(1, 65)", "bits must be from 1 to 64", 7);
        assertCompileError("flt(1, 16)", "bits must be 32 or 64", 7);
    }

    @Test
    public void testPluginSymbolCallsAreChecked() {
        debugging.register(Symbol.function("mem", "Memory", ValueType.number(8), List.of(ValueType.number(16)),
                args -> 0));
        assertCompileError("1 + mem", "'mem' takes 1 argument, not 0", 4);
        assertCompileError("mem(1, 2)", "'mem' takes 1 argument, not 2", 0);
        assertCompileError("mem(\"x\")", "argument 1 of 'mem' must be a number", 4);
    }

    @Test
    public void testEvaluationErrors() throws ExpressionException {
        assertEquals("error: division by zero", eval("1 / 0"));
        assertEquals("error: division by zero", eval("1 % (2 - 2)"));
    }

    @Test
    public void testWithoutCpu() throws ExpressionException {
        DebuggingImpl noCpu = new DebuggingImpl(annotations);
        assertEquals("error: no CPU", noCpu.compile("pc").evaluate());
        assertEquals("error: no CPU", noCpu.compile("instr(0)").evaluate());
        assertEquals("error: no CPU", noCpu.compile("label()").evaluate());
        assertEquals("", noCpu.compile("label(0)").evaluate());
        assertEquals("0x0005", noCpu.compile("hex(5, 16)").evaluate());
    }

    private void assertFormatted(String expected, String source, Format format) {
        assertEquals(expected, debugging.compileOrInvalid(source).withFormat(format));
    }
}
