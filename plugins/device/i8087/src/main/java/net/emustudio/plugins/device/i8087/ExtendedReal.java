/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;

import static java.math.BigInteger.ONE;

/** The stored 80-bit format and the shared rounding rules for binary results. */
final class ExtendedReal {
    static final int BIAS = 16383;
    static final int MIN_EXPONENT = 1 - BIAS, MAX_EXPONENT = BIAS;
    static final long INTEGER_BIT = Long.MIN_VALUE;
    static final ExtendedReal ZERO = zero(false);
    static final ExtendedReal UNIT = new ExtendedReal(BIAS, INTEGER_BIT);
    static final ExtendedReal INDEFINITE = new ExtendedReal(0xffff, 0xc000000000000000L);
    private static final BigInteger TWO = BigInteger.valueOf(2);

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

    boolean negative() { return (signExponent & 0x8000) != 0; }
    int exponent() { return signExponent & 0x7fff; }
    int scale() { return (isDenormal() ? 1 : exponent()) - BIAS - 63; }
    boolean isZero() { return exponent() == 0 && significand == 0; }
    boolean isDenormal() { return exponent() == 0 && significand > 0; }
    boolean isInfinity() { return exponent() == 0x7fff && significand == INTEGER_BIT; }
    boolean isNaN() { return exponent() == 0x7fff && significand != INTEGER_BIT; }
    boolean isUnnormal() { return exponent() > 0 && exponent() < 0x7fff && significand >= 0; }

    ExtendedReal negate() { return new ExtendedReal(signExponent ^ 0x8000, significand); }
    ExtendedReal abs() { return negative() ? negate() : this; }

    BigInteger magnitude() {
        BigInteger lowBits = BigInteger.valueOf(significand & Long.MAX_VALUE);
        return significand < 0 ? lowBits.setBit(63) : lowBits;
    }

    BigInteger signedSignificand() {
        return negative() ? magnitude().negate() : magnitude();
    }

    int binaryExponent() { return scale() + magnitude().bitLength() - 1; }

    BigDecimal decimal(MathContext precision) {
        return new BigDecimal(signedSignificand()).multiply(BigDecimal.valueOf(2).pow(scale(), precision), precision);
    }

    static ExtendedReal integer(BigInteger value) {
        return round(value.abs(), ONE, 0, value.signum() < 0, 64, MIN_EXPONENT, MAX_EXPONENT, 0).extended();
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
        return round(BigInteger.valueOf(coefficient), ONE, scale, negative, 64, MIN_EXPONENT, MAX_EXPONENT, 0).extended();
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
        int half = division[1].multiply(TWO).compareTo(denominator);
        boolean increment = inexact && (mode == 0 && (half > 0 || half == 0 && division[0].testBit(0))
                || mode == 1 && negative || mode == 2 && !negative);
        return new Quotient(increment ? division[0].add(ONE) : division[0], inexact, increment);
    }

    static final class Quotient {
        final BigInteger value;
        final boolean inexact;
        final boolean incremented;

        private Quotient(BigInteger value, boolean inexact, boolean incremented) {
            this.value = value;
            this.inexact = inexact;
            this.incremented = incremented;
        }
    }

    static final class Rounded {
        final BigInteger significand;
        final int exponent;
        final int precision;
        final boolean negative, inexact, incremented, overflow, tiny;

        private Rounded(BigInteger significand, int exponent, int precision, boolean negative,
                        boolean inexact, boolean incremented, boolean overflow, boolean tiny) {
            this.significand = significand;
            this.exponent = exponent;
            this.precision = precision;
            this.negative = negative;
            this.inexact = inexact;
            this.incremented = incremented;
            this.overflow = overflow;
            this.tiny = tiny;
        }

        ExtendedReal extended() {
            if (overflow && incremented) return infinity(negative);
            int biased = exponent > MIN_EXPONENT || significand.bitLength() == precision ? exponent + BIAS : 0;
            return new ExtendedReal((negative ? 0x8000 : 0) | biased, significand.shiftLeft(64 - precision).longValue());
        }

        long binary(int exponentBits) {
            long bias = (1L << (exponentBits - 1)) - 1;
            long sign = negative ? 1L << (precision - 1 + exponentBits) : 0;
            long mantissa = significand.clearBit(precision - 1).longValue();
            if (overflow && incremented) return sign | ((2 * bias + 1) << (precision - 1));
            long biased = significand.bitLength() == precision ? exponent + bias : 0;
            return sign | (biased << (precision - 1)) | mantissa;
        }
    }
}
