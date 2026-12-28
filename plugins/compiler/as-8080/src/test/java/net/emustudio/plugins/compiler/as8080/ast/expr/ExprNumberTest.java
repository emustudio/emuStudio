/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.ast.expr;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.ast.Evaluated;
import net.emustudio.plugins.compiler.as8080.ast.NameSpace;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import org.junit.Test;

import java.nio.file.Path;

import static org.junit.Assert.*;

public class ExprNumberTest {
    private static final SourceCodePosition POS = new SourceCodePosition(Path.of("test"), 1, 0);

    @Test
    public void testEval() {
        ExprNumber expr = new ExprNumber(POS, 42);
        Evaluated result = expr.eval(null, new NameSpace());
        assertNotNull(result);
        assertEquals(42, result.value);
    }

    @Test
    public void testEvalZero() {
        ExprNumber expr = new ExprNumber(POS, 0);
        Evaluated result = expr.eval(null, new NameSpace());
        assertNotNull(result);
        assertEquals(0, result.value);
    }

    @Test
    public void testEvalNegative() {
        ExprNumber expr = new ExprNumber(POS, -1);
        Evaluated result = expr.eval(null, new NameSpace());
        assertNotNull(result);
        assertEquals(-1, result.value);
    }

    @Test
    public void testEqualsSame() {
        ExprNumber e1 = new ExprNumber(POS, 42);
        ExprNumber e2 = new ExprNumber(POS, 42);
        assertEquals(e1, e2);
    }

    @Test
    public void testNotEqualsDifferent() {
        ExprNumber e1 = new ExprNumber(POS, 42);
        ExprNumber e2 = new ExprNumber(POS, 43);
        assertNotEquals(e1, e2);
    }

    @Test
    public void testNotEqualsNull() {
        ExprNumber e = new ExprNumber(POS, 42);
        assertNotEquals(e, null);
    }

    @Test
    public void testToStringShallow() {
        ExprNumber e = new ExprNumber(POS, 42);
        assertTrue(e.toString().contains("ExprNumber(42)"));
    }

    @Test
    public void testMkCopy() {
        ExprNumber original = new ExprNumber(POS, 42);
        Node copy = original.copy();
        assertTrue(copy instanceof ExprNumber);
        assertEquals(original, copy);
    }
}
