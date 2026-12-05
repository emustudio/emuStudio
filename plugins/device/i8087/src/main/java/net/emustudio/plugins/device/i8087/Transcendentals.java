/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/** Evaluates the 8087's reduced-range functions with guard digits for the 80-bit result. */
final class Transcendentals {
    static final MathContext PRECISION = new MathContext(55, RoundingMode.HALF_EVEN);
    static final BigDecimal HALF = new BigDecimal("0.5");
    static final BigDecimal QUARTER_PI = new BigDecimal("0.7853981633974483096156608458198757210492923498437764552");
    static final BigDecimal LOG_PLUS_ONE_LIMIT = new BigDecimal("0.2928932188134524755991556378951509607151640623115259634");
    private static final BigDecimal TWO = BigDecimal.valueOf(2);
    private static final BigDecimal LOG_TWO = new BigDecimal("0.6931471805599453094172321214581765680755001343602552541");

    private Transcendentals() { }

    static BigDecimal exp2MinusOne(BigDecimal x) {
        BigDecimal argument = x.multiply(LOG_TWO, PRECISION);
        BigDecimal term = argument;
        BigDecimal sum = term;
        for (int n = 2; ; n++) {
            term = term.multiply(argument, PRECISION).divide(BigDecimal.valueOf(n), PRECISION);
            BigDecimal next = sum.add(term, PRECISION);
            if (next.compareTo(sum) == 0) return sum;
            sum = next;
        }
    }

    static BigDecimal log2(ExtendedReal x) {
        int exponent = x.binaryExponent();
        BigDecimal unit = new BigDecimal(x.magnitude()).divide(TWO.pow(exponent - x.scale()), PRECISION);
        BigDecimal ratio = unit.subtract(BigDecimal.ONE).divide(unit.add(BigDecimal.ONE), PRECISION);
        return logFromRatio(ratio).add(BigDecimal.valueOf(exponent), PRECISION);
    }

    static BigDecimal log2PlusOne(BigDecimal x) {
        return logFromRatio(x.divide(TWO.add(x, PRECISION), PRECISION));
    }

    private static BigDecimal logFromRatio(BigDecimal ratio) {
        return oddSeries(ratio, false).multiply(TWO, PRECISION).divide(LOG_TWO, PRECISION);
    }

    static BigDecimal atan(BigDecimal x) {
        if (x.compareTo(HALF) <= 0) return oddSeries(x, true);
        BigDecimal ratio = x.subtract(BigDecimal.ONE).divide(x.add(BigDecimal.ONE), PRECISION);
        return QUARTER_PI.add(oddSeries(ratio, true), PRECISION);
    }

    private static BigDecimal oddSeries(BigDecimal x, boolean alternating) {
        BigDecimal squared = x.multiply(x, PRECISION);
        if (alternating) squared = squared.negate();
        BigDecimal power = x;
        BigDecimal sum = x;
        for (int n = 3; ; n += 2) {
            power = power.multiply(squared, PRECISION);
            BigDecimal next = sum.add(power.divide(BigDecimal.valueOf(n), PRECISION), PRECISION);
            if (next.compareTo(sum) == 0) return sum;
            sum = next;
        }
    }

    static BigDecimal[] tangentRatio(BigDecimal x) {
        BigDecimal negativeSquared = x.multiply(x, PRECISION).negate();
        return new BigDecimal[] {
                trigonometricSeries(x, negativeSquared, 2),
                trigonometricSeries(BigDecimal.ONE, negativeSquared, 1)
        };
    }

    private static BigDecimal trigonometricSeries(BigDecimal term, BigDecimal multiplier, int start) {
        BigDecimal sum = term;
        for (int n = start; ; n += 2) {
            term = term.multiply(multiplier, PRECISION).divide(BigDecimal.valueOf((long) n * (n + 1)), PRECISION);
            BigDecimal next = sum.add(term, PRECISION);
            if (next.compareTo(sum) == 0) return sum;
            sum = next;
        }
    }
}
