/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;

import static java.math.BigInteger.ONE;

/**
 * The stored 80-bit format, its rounding rules, and the reduced-range series of the transcendental instructions.
 */
final class ExtendedReal {
    static final int BIAS = 16383;
    static final int MIN_EXPONENT = 1 - BIAS, MAX_EXPONENT = BIAS;
    static final long INTEGER_BIT = Long.MIN_VALUE;
    static final ExtendedReal ZERO = zero(false);
    static final ExtendedReal UNIT = new ExtendedReal(BIAS, INTEGER_BIT);
    static final ExtendedReal INDEFINITE = new ExtendedReal(0xffff, 0xc000000000000000L);

    // Series use guard digits beyond the 64-bit significand.
    static final MathContext DECIMAL = new MathContext(55, RoundingMode.HALF_EVEN);
    static final BigDecimal HALF = new BigDecimal("0.5");
    static final BigDecimal QUARTER_PI = new BigDecimal("0.7853981633974483096156608458198757210492923498437764552");
    static final BigDecimal LOG_PLUS_ONE_LIMIT = new BigDecimal("0.2928932188134524755991556378951509607151640623115259634");
    // A 64-bit significand has a bit more than 19 decimal digits
    private static final MathContext SHOWN = new MathContext(19, RoundingMode.HALF_EVEN);
    private static final int MAX_LEADING_ZEROS = 4;
    private static final BigDecimal TWO = BigDecimal.valueOf(2);
    private static final BigDecimal LOG_TWO = new BigDecimal("0.6931471805599453094172321214581765680755001343602552541");

    final int signExponent;
    final long significand;

    ExtendedReal(int signExponent, long significand) {
        this.signExponent = signExponent;
        this.significand = significand;
    }

    static ExtendedReal zero(boolean negative) {
        return new ExtendedReal(negative ? 0x8000 : 0, 0);
    }

    static ExtendedReal infinity(boolean negative) {
        return new ExtendedReal(negative ? 0xffff : 0x7fff, INTEGER_BIT);
    }

    /**
     * Converts a value with at most 64 significant bits.
     */
    static ExtendedReal exact(BigInteger magnitude, int scale, boolean negative) {
        return round(magnitude, ONE, scale, negative, 64, MIN_EXPONENT, MAX_EXPONENT, 0).extended();
    }

    static ExtendedReal integer(long value) {
        return exact(BigInteger.valueOf(value).abs(), 0, value < 0);
    }

    static ExtendedReal fromBinary(long bits, int fractionBits, int exponentBits) {
        long fraction = bits & ((1L << fractionBits) - 1);
        int exponentMask = (1 << exponentBits) - 1;
        int exponent = (int) (bits >>> fractionBits) & exponentMask;
        boolean negative = ((bits >>> (fractionBits + exponentBits)) & 1) != 0;
        if (exponent == exponentMask) {
            long significand = INTEGER_BIT | (fraction << (63 - fractionBits));
            return new ExtendedReal(negative ? 0xffff : 0x7fff, significand);
        }
        if (exponent == 0 && fraction != 0) {
            long significand = fraction << (63 - fractionBits);
            return new ExtendedReal((negative ? 0x8000 : 0) | (BIAS + 1 - (exponentMask >>> 1)), significand);
        }
        long coefficient = exponent == 0 ? fraction : fraction | (1L << fractionBits);
        int scale = Math.max(1, exponent) - (exponentMask >>> 1) - fractionBits;
        return exact(BigInteger.valueOf(coefficient), scale, negative);
    }

    static Rounded round(BigInteger numerator, BigInteger denominator, int scale, boolean negative,
                         int precision, int minExponent, int maxExponent, int mode) {
        if (numerator.signum() == 0) {
            return new Rounded(BigInteger.ZERO, minExponent, precision, negative, false, false, false, false);
        }
        int exponent = numerator.bitLength() - denominator.bitLength();
        int order = exponent >= 0 ? numerator.compareTo(denominator.shiftLeft(exponent))
                : numerator.shiftLeft(-exponent).compareTo(denominator);
        if (order < 0) exponent--;
        exponent += scale;
        boolean tiny = exponent < minExponent;
        int unit = Math.max(exponent, minExponent) - precision + 1;
        Quotient rounded = quotient(numerator, denominator, scale - unit, negative, mode);
        BigInteger significand = rounded.value;
        if (significand.bitLength() > precision) {
            significand = significand.shiftRight(1);
            unit++;
        }
        exponent = unit + precision - 1;
        if (exponent > maxExponent) {
            boolean infinity = mode == 0 || mode == 3 || mode == 1 && negative || mode == 2 && !negative;
            return new Rounded(ONE.shiftLeft(precision).subtract(ONE), maxExponent, precision,
                    negative, true, infinity, true, false);
        }
        return new Rounded(significand, exponent, precision, negative, rounded.inexact,
                rounded.incremented, false, tiny);
    }

    static Quotient quotient(BigInteger numerator, BigInteger denominator, int scale, boolean negative, int mode) {
        if (scale >= 0) numerator = numerator.shiftLeft(scale);
        else denominator = denominator.shiftLeft(-scale);
        BigInteger[] division = numerator.divideAndRemainder(denominator);
        boolean inexact = division[1].signum() != 0;
        int half = division[1].shiftLeft(1).compareTo(denominator);
        boolean increment = inexact && (mode == 0 && (half > 0 || half == 0 && division[0].testBit(0))
                || mode == 1 && negative || mode == 2 && !negative);
        return new Quotient(increment ? division[0].add(ONE) : division[0], inexact, increment);
    }

    static BigDecimal exp2MinusOne(BigDecimal x) {
        BigDecimal argument = x.multiply(LOG_TWO, DECIMAL);
        BigDecimal term = argument;
        BigDecimal sum = term;
        for (int n = 2; ; n++) {
            term = term.multiply(argument, DECIMAL).divide(BigDecimal.valueOf(n), DECIMAL);
            BigDecimal next = sum.add(term, DECIMAL);
            if (next.compareTo(sum) == 0) return sum;
            sum = next;
        }
    }

    static BigDecimal log2PlusOne(BigDecimal x) {
        return logFromRatio(x.divide(TWO.add(x, DECIMAL), DECIMAL));
    }

    private static BigDecimal logFromRatio(BigDecimal ratio) {
        return oddSeries(ratio, false).multiply(TWO, DECIMAL).divide(LOG_TWO, DECIMAL);
    }

    static BigDecimal atan(BigDecimal x) {
        if (x.compareTo(HALF) <= 0) return oddSeries(x, true);
        BigDecimal ratio = x.subtract(BigDecimal.ONE).divide(x.add(BigDecimal.ONE), DECIMAL);
        return QUARTER_PI.add(oddSeries(ratio, true), DECIMAL);
    }

    private static BigDecimal oddSeries(BigDecimal x, boolean alternating) {
        BigDecimal squared = x.multiply(x, DECIMAL);
        if (alternating) squared = squared.negate();
        BigDecimal power = x;
        BigDecimal sum = x;
        for (int n = 3; ; n += 2) {
            power = power.multiply(squared, DECIMAL);
            BigDecimal next = sum.add(power.divide(BigDecimal.valueOf(n), DECIMAL), DECIMAL);
            if (next.compareTo(sum) == 0) return sum;
            sum = next;
        }
    }

    /**
     * Returns {sin x, cos x}; FPTAN stores the tangent as their ratio.
     */
    static BigDecimal[] tangentRatio(BigDecimal x) {
        BigDecimal negativeSquared = x.multiply(x, DECIMAL).negate();
        return new BigDecimal[]{
                trigonometricSeries(x, negativeSquared, 2),
                trigonometricSeries(BigDecimal.ONE, negativeSquared, 1)
        };
    }

    private static BigDecimal trigonometricSeries(BigDecimal term, BigDecimal multiplier, int start) {
        BigDecimal sum = term;
        for (int n = start; ; n += 2) {
            term = term.multiply(multiplier, DECIMAL).divide(BigDecimal.valueOf((long) n * (n + 1)), DECIMAL);
            BigDecimal next = sum.add(term, DECIMAL);
            if (next.compareTo(sum) == 0) return sum;
            sum = next;
        }
    }

    boolean negative() {
        return (signExponent & 0x8000) != 0;
    }

    int exponent() {
        return signExponent & 0x7fff;
    }

    int scale() {
        return (isDenormal() ? 1 : exponent()) - BIAS - 63;
    }

    boolean isZero() {
        return exponent() == 0 && significand == 0;
    }

    boolean isDenormal() {
        return exponent() == 0 && significand > 0;
    }

    boolean isInfinity() {
        return exponent() == 0x7fff && significand == INTEGER_BIT;
    }

    boolean isNaN() {
        return exponent() == 0x7fff && significand != INTEGER_BIT;
    }

    boolean isUnnormal() {
        return exponent() > 0 && exponent() < 0x7fff && significand >= 0;
    }

    boolean isFinite() {
        return exponent() != 0x7fff;
    }

    boolean isNormalizedOrZero() {
        return isFinite() && (significand < 0 || isZero());
    }

    ExtendedReal negate() {
        return new ExtendedReal(signExponent ^ 0x8000, significand);
    }

    ExtendedReal abs() {
        return negative() ? negate() : this;
    }

    BigInteger magnitude() {
        BigInteger lowBits = BigInteger.valueOf(significand & Long.MAX_VALUE);
        return significand < 0 ? lowBits.setBit(63) : lowBits;
    }

    BigInteger signedSignificand() {
        return negative() ? magnitude().negate() : magnitude();
    }

    /**
     * The signed significand expressed in units of 2^scale, where scale is not above this value's scale.
     */
    BigInteger aligned(int scale) {
        return signedSignificand().shiftLeft(scale() - scale);
    }

    int binaryExponent() {
        return scale() + magnitude().bitLength() - 1;
    }

    Quotient toInteger(int mode) {
        return quotient(magnitude(), ONE, scale(), negative(), mode);
    }

    BigDecimal decimal() {
        return new BigDecimal(signedSignificand()).multiply(TWO.pow(scale(), DECIMAL), DECIMAL);
    }

    /**
     * Formats the value for people, with 19 significant digits. Very large and small values have an exponent.
     */
    String format() {
        String sign = negative() ? "-" : "";
        if (isNaN()) return "NaN";
        if (isInfinity()) return sign + "Infinity";
        if (significand == 0) return sign + "0";
        BigDecimal value = decimal().round(SHOWN).stripTrailingZeros();
        int exponent = value.precision() - value.scale() - 1;
        if (exponent >= -MAX_LEADING_ZEROS && exponent < SHOWN.getPrecision()) return value.toPlainString();
        return value.movePointLeft(exponent).toPlainString() + "E" + exponent;
    }

    BigDecimal log2() {
        int exponent = binaryExponent();
        BigDecimal unit = new BigDecimal(magnitude()).divide(TWO.pow(exponent - scale()), DECIMAL);
        BigDecimal ratio = unit.subtract(BigDecimal.ONE).divide(unit.add(BigDecimal.ONE), DECIMAL);
        return logFromRatio(ratio).add(BigDecimal.valueOf(exponent), DECIMAL);
    }

    static class Quotient {
        final BigInteger value;
        final boolean inexact, incremented;

        private Quotient(BigInteger value, boolean inexact, boolean incremented) {
            this.value = value;
            this.inexact = inexact;
            this.incremented = incremented;
        }
    }

    /**
     * A rounded binary result; {@link #value} holds the significand.
     */
    static final class Rounded extends Quotient {
        final int exponent, precision;
        final boolean negative, overflow, tiny;

        private Rounded(BigInteger significand, int exponent, int precision, boolean negative,
                        boolean inexact, boolean incremented, boolean overflow, boolean tiny) {
            super(significand, inexact, incremented);
            this.exponent = exponent;
            this.precision = precision;
            this.negative = negative;
            this.overflow = overflow;
            this.tiny = tiny;
        }

        ExtendedReal extended() {
            if (overflow && incremented) return infinity(negative);
            int biased = exponent > MIN_EXPONENT || value.bitLength() == precision ? exponent + BIAS : 0;
            return new ExtendedReal((negative ? 0x8000 : 0) | biased, value.shiftLeft(64 - precision).longValue());
        }

        long binary(int exponentBits) {
            long bias = (1L << (exponentBits - 1)) - 1;
            long sign = negative ? 1L << (precision - 1 + exponentBits) : 0;
            long mantissa = value.clearBit(precision - 1).longValue();
            if (overflow && incremented) return sign | ((2 * bias + 1) << (precision - 1));
            long biased = value.bitLength() == precision ? exponent + bias : 0;
            return sign | (biased << (precision - 1)) | mantissa;
        }
    }
}
