/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.device.i8087.api.Coprocessor8087;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import static java.math.BigInteger.ONE;
import static net.emustudio.plugins.device.i8087.EscapeInstruction.Format;
import static net.emustudio.plugins.device.i8087.EscapeInstruction.Operation;
import static net.emustudio.plugins.device.i8087.ExtendedReal.*;

final class NumericCoprocessor implements Coprocessor8087 {
    private static final int INVALID = 1, DENORMAL = 2, ZERO_DIVIDE = 4;
    private static final int OVERFLOW = 8, UNDERFLOW = 16, PRECISION = 32, EXCEPTIONS = 63;
    private static final int INTERRUPT = 0x80, BUSY = 0x8000, INTERRUPT_MASK = 0x80;
    private static final int C0 = 0x100, C1 = 0x200, C2 = 0x400, C3 = 0x4000;
    private static final int CONDITION_CODES = C0 | C1 | C2 | C3;
    private static final int VALID = 0, ZERO = 1, SPECIAL = 2, EMPTY = 3;
    private static final int ADDRESS_MASK = 0xfffff;
    private static final int[] PRECISIONS = {24, 64, 53, 64};
    private static final BigInteger BCD_MAX = BigInteger.TEN.pow(18).subtract(ONE);
    private static final ExtendedReal[] CONSTANTS = {
            ExtendedReal.UNIT, new ExtendedReal(0x4000, 0xd49a784bcd1b8afeL),
            new ExtendedReal(0x3fff, 0xb8aa3b295c17f0bcL), new ExtendedReal(0x4000, 0xc90fdaa22168c235L),
            new ExtendedReal(0x3ffd, 0x9a209a84fbcff799L), new ExtendedReal(0x3ffe, 0xb17217f7d1cf79acL),
            ExtendedReal.ZERO
    };

    private final boolean installed;
    private final ExtendedReal[] registers = new ExtendedReal[8];
    private int control, status, tags, top;
    private int instructionAddress, operandAddress, opcode;
    private boolean waitOverridesInterruptMask;
    private Command command, queued, immediateStore;

    NumericCoprocessor(boolean installed) {
        this.installed = installed;
        reset();
    }

    private static int savedRegisterOffset(int register) {
        return Format.ENVIRONMENT.size + register * Format.REAL80.size;
    }

    private static ExtendedReal readExtended(ByteBuffer data, int offset) {
        return new ExtendedReal(data.getShort(offset + 8) & 0xffff, data.getLong(offset));
    }

    private static void writeExtended(ByteBuffer data, int offset, ExtendedReal value) {
        data.putLong(offset, value.significand);
        data.putShort(offset + 8, (short) value.signExponent);
    }

    synchronized void reset() {
        Arrays.fill(registers, ExtendedReal.ZERO);
        command = queued = immediateStore = null;
        status = 0;
        initialize();
    }

    private void initialize() {
        control = 0x03ff;
        status &= CONDITION_CODES;
        top = instructionAddress = operandAddress = opcode = 0;
        tags = 0xffff;
        waitOverridesInterruptMask = false;
    }

    @Override
    public String getName() {
        return "Intel 8087";
    }

    @Override
    public boolean isInstalled() {
        return installed;
    }

    @Override
    public synchronized void escape(int opcode, int modRm, int instructionAddress, int operandAddress, int firstWord) {
        if (!installed) return;
        EscapeInstruction decoded = EscapeInstruction.decode(opcode, modRm);
        if (decoded == null) return;
        Command next = new Command(decoded, instructionAddress, operandAddress, (opcode & 7) << 8 | modRm, firstWord);
        switch (decoded.operation) {
            case STORE_STATUS:
            case STORE_CONTROL:
                // These no-wait forms can be used to examine a busy or faulted processor.
                next.data.putShort(0, (short) (decoded.operation == Operation.STORE_STATUS ? statusWord() : control));
                next.storing = true;
                immediateStore = next;
                break;
            case CLEAR:
                status &= ~EXCEPTIONS;
                waitOverridesInterruptMask = false;
                break;
            case ENABLE_INTERRUPTS:
                control &= ~INTERRUPT_MASK;
                break;
            case DISABLE_INTERRUPTS:
                control |= INTERRUPT_MASK;
                waitOverridesInterruptMask = false;
                break;
            default:
                if (command == null) command = next;
                else if (decoded.operation.control()) queued = next;
                break;
        }
    }

    @Override
    public synchronized boolean testWhileWaiting() {
        if (hasPendingException()) waitOverridesInterruptMask = true;
        return command != null || immediateStore != null || hasPendingException();
    }

    @Override
    public boolean interruptRequested() {
        return hasPendingException() && ((control & INTERRUPT_MASK) == 0 || waitOverridesInterruptMask);
    }

    private boolean hasPendingException() {
        return (status & ~control & EXCEPTIONS) != 0;
    }

    @Override
    public synchronized void advance(int clocks) {
        while (command != null && !command.requestingBus() && clocks >= command.clocks) {
            clocks -= command.clocks;
            try {
                execute(command);
                if (command.instruction.writesMemory) {
                    command.storing = true;
                    return;
                }
            } catch (UnmaskedException ignored) {
                // Leave the exception pending for the guest's handler.
            }
            finishCommand();
        }
        if (command != null && !command.requestingBus()) command.clocks -= clocks;
    }

    @Override
    public boolean isBusRequested() {
        return immediateStore != null || command != null && command.requestingBus();
    }

    @Override
    public synchronized boolean grantBusCycle(MemoryContext<Byte> memory, boolean wideBus) {
        Command transfer = immediateStore != null ? immediateStore : command;
        if (transfer == null || !transfer.requestingBus()) return false;
        if (++transfer.busClocks < 4) return true;
        transfer.busClocks = 0;
        int address = (transfer.operandAddress + transfer.transferred) & ADDRESS_MASK;
        int width = wideBus && (address & 1) == 0 ? 2 : 1;
        for (int i = 0; i < width && transfer.requestingBus(); i++) {
            if (transfer.storing) memory.write(address + i, transfer.data.get(transfer.transferred));
            else transfer.data.put(transfer.transferred, memory.read(address + i));
            transfer.transferred++;
        }
        if (!transfer.requestingBus() && transfer.storing) {
            if (transfer == immediateStore) immediateStore = null;
            else finishCommand();
        }
        return false;
    }

    private void finishCommand() {
        command = queued;
        queued = null;
    }

    private void execute(Command command) {
        EscapeInstruction instruction = command.instruction;
        Operation operation = instruction.operation;
        if (!operation.control()) {
            instructionAddress = command.instructionAddress;
            if (command.operandAddress >= 0) operandAddress = command.operandAddress;
            opcode = command.opcode;
        }
        int register = instruction.register;
        ByteBuffer data = command.data;
        Format format = instruction.format;
        switch (operation) {
            case ADD:
            case MUL:
            case SUB:
            case SUB_REVERSE:
            case DIV:
            case DIV_REVERSE:
                int destination = instruction.registerDestination ? register : 0;
                ExtendedReal source = operand(format, data, instruction.registerDestination ? 0 : register);
                set(destination, arithmetic(operation, read(destination), source));
                if (instruction.pop) pop();
                break;
            case COMPARE:
            case COMPARE_POP:
            case COMPARE_POP_TWICE:
                compare(read(0), operand(format, data, register));
                if (operation != Operation.COMPARE) pop();
                if (operation == Operation.COMPARE_POP_TWICE) pop();
                break;
            case LOAD:
                push(pushable(operand(format, data, register)));
                break;
            case STORE:
            case STORE_POP:
                ExtendedReal value = read(0);
                if (format == Format.REGISTER) set(register, value);
                else store(format, data, value);
                if (operation == Operation.STORE_POP) pop();
                break;
            case EXCHANGE:
                ExtendedReal first = read(0);
                ExtendedReal other = read(register);
                set(0, other);
                set(register, first);
                break;
            case FREE:
                setTag(index(register), EMPTY);
                break;
            case CHANGE_SIGN:
                set(0, read(0).negate());
                break;
            case ABS:
                set(0, read(0).abs());
                break;
            case TEST:
                compare(read(0), ExtendedReal.ZERO);
                break;
            case EXAMINE:
                examine();
                break;
            case CONSTANT:
                push(pushable(CONSTANTS[register]));
                break;
            case DECREMENT_TOP:
                top = (top - 1) & 7;
                break;
            case INCREMENT_TOP:
                top = (top + 1) & 7;
                break;
            case REMAINDER:
                remainder();
                break;
            case SQRT:
                squareRoot();
                break;
            case ROUND:
                roundToInteger();
                break;
            case EXTRACT:
                extract();
                break;
            case SCALE:
                scale();
                break;
            case EXPONENT:
            case LOG:
            case LOG_PLUS_ONE:
            case TAN:
            case ATAN:
                transcendental(operation);
                break;
            case INITIALIZE:
                initialize();
                break;
            case LOAD_CONTROL:
                loadControl(data.getShort(0));
                break;
            case LOAD_ENV:
            case RESTORE:
                readEnvironment(data);
                if (operation == Operation.RESTORE) {
                    for (int i = 0; i < registers.length; i++) {
                        registers[index(i)] = readExtended(data, savedRegisterOffset(i));
                    }
                }
                break;
            case STORE_ENV:
            case SAVE:
                writeEnvironment(data);
                if (operation == Operation.SAVE) {
                    for (int i = 0; i < registers.length; i++) {
                        writeExtended(data, savedRegisterOffset(i), registers[index(i)]);
                    }
                    initialize();
                } else {
                    control |= EXCEPTIONS;
                    waitOverridesInterruptMask = false;
                }
                break;
            case NOP:
                break;
            default:
                throw new AssertionError(operation);
        }
    }

    private int statusWord() {
        return status | top << 11 | (hasPendingException() ? INTERRUPT : 0)
                | (command != null || immediateStore != null || hasPendingException() ? BUSY : 0);
    }

    synchronized Snapshot snapshot() {
        return new Snapshot(control, statusWord(), tags, top, interruptRequested(), registers.clone());
    }

    private void writeEnvironment(ByteBuffer data) {
        data.putShort(0, (short) control);
        data.putShort(2, (short) (statusWord() & ~BUSY | (hasPendingException() ? BUSY : 0)));
        data.putShort(4, (short) tags);
        data.putShort(6, (short) instructionAddress);
        data.putShort(8, (short) ((instructionAddress >>> 16) << 12 | opcode));
        data.putShort(10, (short) operandAddress);
        data.putShort(12, (short) ((operandAddress >>> 16) << 12));
    }

    private void readEnvironment(ByteBuffer data) {
        loadControl(data.getShort(0));
        int word = data.getShort(2) & 0xffff;
        top = word >>> 11 & 7;
        status = word & (CONDITION_CODES | EXCEPTIONS);
        tags = data.getShort(4) & 0xffff;
        int instructionHigh = data.getShort(8) & 0xffff;
        opcode = instructionHigh & 0x7ff;
        instructionAddress = (instructionHigh & 0xf000) << 4 | (data.getShort(6) & 0xffff);
        operandAddress = (data.getShort(12) & 0xf000) << 4 | (data.getShort(10) & 0xffff);
    }

    private void loadControl(int word) {
        control = word & 0x1fbf | 0x40;
        waitOverridesInterruptMask = false;
    }

    private int index(int register) {
        return (top + register) & 7;
    }

    private int tag(int index) {
        return tags >>> (index * 2) & 3;
    }

    private void setTag(int index, int tag) {
        tags = (tags & ~(3 << (index * 2))) | tag << (index * 2);
    }

    private ExtendedReal read(int register) {
        int index = index(register);
        if (tag(index) == EMPTY) return invalid();
        return registers[index];
    }

    private void set(int register, ExtendedReal value) {
        int index = index(register);
        registers[index] = value;
        setTag(index, value.isZero() ? ZERO : value.isDenormal() || !value.isFinite() ? SPECIAL : VALID);
    }

    /**
     * Returns the value to push: the indefinite if the push would overwrite a full register.
     */
    private ExtendedReal pushable(ExtendedReal value) {
        return tag((top - 1) & 7) == EMPTY ? value : invalid();
    }

    private void push(ExtendedReal value) {
        top = (top - 1) & 7;
        set(0, value);
    }

    private void pop() {
        setTag(top, EMPTY);
        top = (top + 1) & 7;
    }

    private ExtendedReal operand(Format format, ByteBuffer data, int sourceRegister) {
        switch (format) {
            case REGISTER:
                return read(sourceRegister);
            case REAL32:
                return loadBinary(data.getInt(0) & 0xffffffffL, 23, 8);
            case REAL64:
                return loadBinary(data.getLong(0), 52, 11);
            case REAL80:
                return readExtended(data, 0);
            case INT16:
                return ExtendedReal.integer(data.getShort(0));
            case INT32:
                return ExtendedReal.integer(data.getInt(0));
            case INT64:
                return ExtendedReal.integer(data.getLong(0));
            case BCD:
                return loadBcd(data);
            default:
                throw new AssertionError(format);
        }
    }

    private ExtendedReal loadBinary(long bits, int fractionBits, int exponentBits) {
        long magnitude = bits & ((1L << (fractionBits + exponentBits)) - 1);
        if (magnitude != 0 && magnitude >>> fractionBits == 0) raise(DENORMAL);
        return ExtendedReal.fromBinary(bits, fractionBits, exponentBits);
    }

    private ExtendedReal loadBcd(ByteBuffer data) {
        long value = 0;
        for (int i = 8; i >= 0; i--) {
            int digits = data.get(i) & 0xff;
            if ((digits & 15) > 9 || (digits >>> 4) > 9) return invalid();
            value = value * 100 + (digits >>> 4) * 10 + (digits & 15);
        }
        return ExtendedReal.exact(BigInteger.valueOf(value), 0, data.get(9) < 0);
    }

    private void store(Format format, ByteBuffer data, ExtendedReal value) {
        switch (format) {
            case REAL32:
                data.putInt(0, (int) binary(value, 24, 8));
                break;
            case REAL64:
                data.putLong(0, binary(value, 53, 11));
                break;
            case REAL80:
                writeExtended(data, 0, value);
                break;
            case INT16:
                data.putShort(0, (short) integer(value, 16));
                break;
            case INT32:
                data.putInt(0, (int) integer(value, 32));
                break;
            case INT64:
                data.putLong(0, integer(value, 64));
                break;
            case BCD:
                storeBcd(data, value);
                break;
            default:
                throw new AssertionError(format);
        }
    }

    private long binary(ExtendedReal value, int precision, int exponentBits) {
        int exponent = (1 << (exponentBits - 1)) - 1;
        if (value.isUnnormal() && value.binaryExponent() >= 1 - exponent) value = invalid();
        if (value.isDenormal() || value.isUnnormal()) raise(UNDERFLOW);
        if (value.isInfinity() || value.isNaN()) {
            long sign = value.negative() ? 1L << (exponentBits + precision - 1) : 0;
            long infinite = ((1L << exponentBits) - 1) << (precision - 1);
            long payload = (value.significand & Long.MAX_VALUE) >>> (64 - precision);
            return sign | infinite | (payload == 0 && value.isNaN() ? 1 : payload);
        }
        ExtendedReal.Rounded rounded = ExtendedReal.round(value.magnitude(), ONE, value.scale(), value.negative(),
                precision, 1 - exponent, exponent, rounding());
        if (rounded.overflow && (rounding() == 0 || rounding() == 3 || (control & OVERFLOW) == 0)) raise(OVERFLOW);
        if (rounded.tiny) raise(UNDERFLOW);
        reportPrecision(rounded);
        return rounded.binary(exponentBits);
    }

    private long integer(ExtendedReal value, int width) {
        BigInteger limit = ONE.shiftLeft(width - 1);
        BigInteger magnitude = storedInteger(value, value.negative() ? limit : limit.subtract(ONE));
        if (magnitude == null) return 1L << (width - 1);
        return value.negative() ? magnitude.negate().longValue() : magnitude.longValue();
    }

    private void storeBcd(ByteBuffer data, ExtendedReal value) {
        BigInteger magnitude = storedInteger(value, BCD_MAX);
        if (magnitude == null) {
            data.put(7, (byte) 0xc0);
            data.put(8, (byte) 0xff);
            data.put(9, (byte) 0xff);
            return;
        }
        long digits = magnitude.longValue();
        for (int i = 0; i < 9; i++) {
            data.put(i, (byte) (((digits / 10) % 10 << 4) | digits % 10));
            digits /= 100;
        }
        data.put(9, (byte) (value.negative() ? 0x80 : 0));
    }

    /**
     * Rounds the magnitude for an integer store, or returns null when the caller must store the indefinite.
     */
    private BigInteger storedInteger(ExtendedReal value, BigInteger max) {
        ExtendedReal.Quotient rounded = value.isNormalizedOrZero() ? value.toInteger(rounding()) : null;
        if (rounded == null || rounded.value.compareTo(max) > 0) {
            raise(INVALID);
            return null;
        }
        reportPrecision(rounded);
        return rounded.value;
    }

    private int rounding() {
        return control >>> 10 & 3;
    }

    private int precision() {
        return PRECISIONS[control >>> 8 & 3];
    }

    private boolean projective() {
        return (control & 0x1000) == 0;
    }

    private ExtendedReal arithmetic(Operation operation, ExtendedReal left, ExtendedReal right) {
        if ((operation == Operation.DIV && (right.isDenormal() || right.isUnnormal()))
                || (operation == Operation.DIV_REVERSE && (left.isDenormal() || left.isUnnormal()))) return invalid();
        ExtendedReal nan = checkOperands(left, right);
        if (nan != null) return nan;
        switch (operation) {
            case ADD:
                return add(left, right);
            case SUB:
                return add(left, right.negate());
            case SUB_REVERSE:
                return add(right, left.negate());
            case MUL:
                return multiply(left, right);
            case DIV:
                return divide(left, right);
            case DIV_REVERSE:
                return divide(right, left);
            default:
                throw new AssertionError(operation);
        }
    }

    private ExtendedReal checkOperands(ExtendedReal left, ExtendedReal right) {
        if (left.isNaN() || right.isNaN()) {
            raise(INVALID);
            // Return the operand with the greater NaN payload if both are NaNs.
            if (left.isNaN() && (!right.isNaN() || left.magnitude().compareTo(right.magnitude()) >= 0)) return left;
            return right;
        }
        if (left.isDenormal() || right.isDenormal()) raise(DENORMAL);
        return null;
    }

    private ExtendedReal add(ExtendedReal left, ExtendedReal right) {
        if (left.isInfinity() && right.isInfinity() && (projective() || left.negative() != right.negative())) {
            return invalid();
        }
        if (left.isInfinity()) return left;
        if (right.isInfinity()) return right;
        int scale = Math.min(left.scale(), right.scale());
        BigInteger leftValue = left.aligned(scale), rightValue = right.aligned(scale);
        BigInteger sum = leftValue.add(rightValue);
        boolean negative = sum.signum() < 0 || sum.signum() == 0
                && (left.negative() == right.negative() ? left.negative() : rounding() == 1);
        ExtendedReal dominant = leftValue.abs().compareTo(rightValue.abs()) >= 0 ? left : right;
        int floor = dominant.isUnnormal() ? dominant.exponent() - ExtendedReal.BIAS : MIN_EXPONENT;
        return roundedRegister(sum.abs(), ONE, scale, negative, precision(), floor);
    }

    private ExtendedReal multiply(ExtendedReal left, ExtendedReal right) {
        boolean negative = left.negative() != right.negative();
        if (left.isInfinity() || right.isInfinity()) {
            return left.isZero() || right.isZero() ? invalid() : ExtendedReal.infinity(negative);
        }
        int floor = left.isUnnormal() || right.isUnnormal()
                ? left.exponent() + right.exponent() - 2 * ExtendedReal.BIAS : MIN_EXPONENT;
        return roundedRegister(left.magnitude().multiply(right.magnitude()), ONE, left.scale() + right.scale(),
                negative, precision(), floor);
    }

    private ExtendedReal divide(ExtendedReal numerator, ExtendedReal denominator) {
        boolean negative = numerator.negative() != denominator.negative();
        if (numerator.isInfinity() && denominator.isInfinity()
                || numerator.isZero() && denominator.isZero()) return invalid();
        if (numerator.isInfinity()) return ExtendedReal.infinity(negative);
        if (denominator.isInfinity()) return ExtendedReal.zero(negative);
        if (denominator.isZero()) {
            raise(ZERO_DIVIDE);
            return ExtendedReal.infinity(negative);
        }
        int floor = numerator.isUnnormal() ? numerator.exponent() - denominator.exponent() : MIN_EXPONENT;
        return roundedRegister(numerator.magnitude(), denominator.magnitude(), numerator.scale() - denominator.scale(),
                negative, precision(), floor);
    }

    /**
     * Rounds a register result; an unnormal operand raises exponentFloor above the normal minimum.
     */
    private ExtendedReal roundedRegister(BigInteger numerator, BigInteger denominator, int scale,
                                         boolean negative, int precision, int exponentFloor) {
        ExtendedReal.Rounded rounded = ExtendedReal.round(numerator, denominator, scale, negative, precision,
                Math.min(MAX_EXPONENT, Math.max(MIN_EXPONENT, exponentFloor)), MAX_EXPONENT, rounding());
        boolean underflow = rounded.tiny && exponentFloor <= MIN_EXPONENT;
        if (rounded.overflow && (control & OVERFLOW) == 0 || underflow && (control & UNDERFLOW) == 0) {
            int exception = rounded.overflow ? OVERFLOW : UNDERFLOW;
            status |= exception;
            int adjustment = rounded.overflow ? -24576 : 24576;
            rounded = ExtendedReal.round(numerator, denominator, scale + adjustment, negative, precision,
                    MIN_EXPONENT, MAX_EXPONENT, rounding());
            // The register receives the wrapped result before delivery of an unmasked range exception.
            if (rounded.inexact) status |= PRECISION;
            return rounded.extended();
        }
        if (rounded.overflow && (rounding() == 0 || rounding() == 3)) raise(OVERFLOW);
        if (underflow) raise(UNDERFLOW);
        reportPrecision(rounded);
        return rounded.extended();
    }

    private void reportPrecision(ExtendedReal.Quotient rounded) {
        status = status & ~C1 | (rounded.incremented ? C1 : 0);
        if (rounded.inexact) status |= PRECISION;
    }

    private void compare(ExtendedReal left, ExtendedReal right) {
        if (left.isNaN() || right.isNaN() || projective() && left.isInfinity() != right.isInfinity()) {
            status = status & ~CONDITION_CODES | C0 | C2 | C3;
            raise(INVALID);
            return;
        }
        if (left.isDenormal() || right.isDenormal() || left.isUnnormal() && left.significand != 0
                || right.isUnnormal() && right.significand != 0) raise(DENORMAL);
        int order;
        if (left.isInfinity() && right.isInfinity()) {
            order = projective() ? 0 : Boolean.compare(right.negative(), left.negative());
        } else if (left.isInfinity()) {
            order = left.negative() ? -1 : 1;
        } else if (right.isInfinity()) {
            order = right.negative() ? 1 : -1;
        } else {
            int scale = Math.min(left.scale(), right.scale());
            order = left.aligned(scale).compareTo(right.aligned(scale));
        }
        status = status & ~CONDITION_CODES | (order < 0 ? C0 : order == 0 ? C3 : 0);
    }

    private void examine() {
        ExtendedReal value = registers[top];
        int condition;
        if (tag(top) == EMPTY) condition = C3 | C0;
        else if (value.isUnnormal()) condition = 0;
        else if (value.isNaN()) condition = C0;
        else if (value.isInfinity()) condition = C2 | C0;
        else if (value.isZero()) condition = C3;
        else if (value.isDenormal()) condition = C3 | C2;
        else condition = C2;
        status = status & ~CONDITION_CODES | condition | (value.negative() ? C1 : 0);
    }

    private void remainder() {
        ExtendedReal dividend = read(0);
        ExtendedReal divisor = read(1);
        if (divisor.isUnnormal() || divisor.isDenormal()) {
            set(0, invalid());
            return;
        }
        ExtendedReal nan = checkOperands(dividend, divisor);
        if (nan != null || dividend.isInfinity() || divisor.isZero()) {
            set(0, nan == null ? invalid() : nan);
            return;
        }
        status &= ~C2;
        if (dividend.isZero() || divisor.isInfinity()) {
            status &= ~(C0 | C1 | C3);
            return;
        }
        int difference = dividend.binaryExponent() - divisor.binaryExponent();
        int reduction = Math.max(0, difference - 63);
        int divisorScale = divisor.scale() + reduction;
        int scale = Math.min(dividend.scale(), divisorScale);
        BigInteger numerator = dividend.magnitude().shiftLeft(dividend.scale() - scale);
        BigInteger denominator = divisor.magnitude().shiftLeft(divisorScale - scale);
        BigInteger[] result = numerator.divideAndRemainder(denominator);
        set(0, roundedRegister(result[1], ONE, scale, dividend.negative(), 64, MIN_EXPONENT));
        if (reduction != 0) {
            status |= C2;
        } else {
            int q = result[0].intValue() & 7;
            status = status & ~(C0 | C1 | C3) | ((q & 4) != 0 ? C0 : 0)
                    | ((q & 2) != 0 ? C3 : 0) | ((q & 1) != 0 ? C1 : 0);
        }
    }

    private void squareRoot() {
        ExtendedReal value = read(0);
        ExtendedReal nan = checkOperands(value, ExtendedReal.ZERO);
        if (nan != null) {
            set(0, nan);
            return;
        }
        if (value.isZero()) return;
        if (value.negative() || value.isUnnormal() || value.isDenormal() || value.isInfinity() && projective()) {
            set(0, invalid());
            return;
        }
        if (value.isInfinity()) return;
        int scale = value.scale();
        int guardBits = 80;
        BigInteger operand = value.magnitude().shiftLeft(guardBits * 2 + (scale & 1));
        BigInteger[] root = operand.sqrtAndRemainder();
        BigInteger significand = root[0].shiftLeft(1);
        if (root[1].signum() != 0) significand = significand.setBit(0);
        set(0, roundedRegister(significand, ONE, (scale >> 1) - guardBits - 1, false, precision(), MIN_EXPONENT));
    }

    private void roundToInteger() {
        ExtendedReal value = read(0);
        ExtendedReal nan = checkOperands(value, ExtendedReal.ZERO);
        if (nan != null) set(0, nan);
        if (nan != null || value.isInfinity() || value.isZero() || value.scale() >= 0) return;
        ExtendedReal.Quotient rounded = value.toInteger(rounding());
        reportPrecision(rounded);
        set(0, ExtendedReal.exact(rounded.value, 0, value.negative()));
    }

    private void extract() {
        ExtendedReal value = read(0);
        ExtendedReal nan = checkOperands(value, ExtendedReal.ZERO);
        ExtendedReal exponent;
        ExtendedReal fraction;
        if (nan != null) {
            exponent = fraction = nan;
        } else if (value.isZero()) {
            exponent = fraction = value;
        } else if (value.isInfinity()) {
            exponent = fraction = invalid();
        } else {
            exponent = ExtendedReal.integer(value.binaryExponent());
            fraction = new ExtendedReal((value.signExponent & 0x8000) | ExtendedReal.BIAS,
                    value.significand << Long.numberOfLeadingZeros(value.significand));
        }
        fraction = pushable(fraction);
        set(0, exponent);
        push(fraction);
    }

    private void scale() {
        ExtendedReal value = read(0);
        ExtendedReal factor = read(1);
        ExtendedReal nan = checkOperands(value, factor);
        if (nan != null) {
            set(0, nan);
        } else if (factor.isInfinity() && !value.isZero()) {
            set(0, invalid());
        } else if (factor.isFinite() && !value.isInfinity() && !value.isZero()) {
            BigInteger power = factor.toInteger(3).value;
            if (power.compareTo(BigInteger.valueOf(factor.negative() ? 32768 : 32767)) > 0) return;
            int delta = factor.negative() ? -power.intValue() : power.intValue();
            int floor = value.isUnnormal() ? value.exponent() - ExtendedReal.BIAS + delta : MIN_EXPONENT;
            set(0, roundedRegister(value.magnitude(), ONE, value.scale() + delta, value.negative(), 64, floor));
        }
    }

    /**
     * Arguments outside the documented reduced ranges leave the stack unchanged.
     */
    private void transcendental(Operation operation) {
        ExtendedReal x = read(0);
        if (!x.isNormalizedOrZero()) return;
        BigDecimal argument = x.decimal();
        switch (operation) {
            case EXPONENT:
                if (argument.signum() >= 0 && argument.compareTo(ExtendedReal.HALF) <= 0) {
                    set(0, fromDecimal(ExtendedReal.exp2MinusOne(argument)));
                }
                break;
            case TAN:
                if (argument.signum() >= 0 && argument.compareTo(ExtendedReal.QUARTER_PI) < 0) {
                    BigDecimal[] ratio = ExtendedReal.tangentRatio(argument);
                    ExtendedReal divisor = pushable(fromDecimal(ratio[1]));
                    set(0, fromDecimal(ratio[0]));
                    push(divisor);
                }
                break;
            case ATAN:
            case LOG:
            case LOG_PLUS_ONE:
                ExtendedReal y = read(1);
                if (!y.isNormalizedOrZero()) return;
                BigDecimal second = y.decimal();
                BigDecimal result;
                if (operation == Operation.ATAN) {
                    if (second.signum() < 0 || second.compareTo(argument) >= 0) return;
                    result = ExtendedReal.atan(second.divide(argument, DECIMAL));
                } else if (operation == Operation.LOG) {
                    if (argument.signum() <= 0) return;
                    result = second.multiply(x.log2(), DECIMAL);
                } else {
                    if (argument.abs().compareTo(ExtendedReal.LOG_PLUS_ONE_LIMIT) >= 0) return;
                    result = second.multiply(ExtendedReal.log2PlusOne(argument), DECIMAL);
                }
                ExtendedReal rounded = fromDecimal(result);
                pop();
                set(0, rounded);
                break;
            default:
                throw new AssertionError(operation);
        }
    }

    private ExtendedReal fromDecimal(BigDecimal value) {
        BigInteger numerator = value.unscaledValue().abs();
        int scale = value.scale();
        if (scale < 0) numerator = numerator.multiply(BigInteger.TEN.pow(-scale));
        return roundedRegister(numerator, BigInteger.TEN.pow(Math.max(0, scale)), 0, value.signum() < 0, 64,
                MIN_EXPONENT);
    }

    private void raise(int exception) {
        status |= exception;
        if ((control & exception) == 0) throw UnmaskedException.INSTANCE;
    }

    private ExtendedReal invalid() {
        raise(INVALID);
        return ExtendedReal.INDEFINITE;
    }

    private static final class UnmaskedException extends RuntimeException {
        static final UnmaskedException INSTANCE = new UnmaskedException();

        private UnmaskedException() {
            super(null, null, false, false);
        }
    }

    private static final class Command {
        final EscapeInstruction instruction;
        final int instructionAddress, operandAddress, opcode;
        final ByteBuffer data;
        int clocks, transferred, busClocks;
        boolean storing;

        private Command(EscapeInstruction instruction, int instructionAddress, int operandAddress, int opcode, int firstWord) {
            this.instruction = instruction;
            this.instructionAddress = instructionAddress;
            this.operandAddress = operandAddress;
            this.opcode = opcode;
            clocks = instruction.operation.clocks;
            data = ByteBuffer.allocate(instruction.format.size).order(ByteOrder.LITTLE_ENDIAN);
            if (instruction.readsMemory) {
                data.putShort(0, (short) firstWord);
                transferred = 2;
            }
        }

        boolean requestingBus() {
            return (storing || instruction.readsMemory) && transferred < data.capacity();
        }
    }

    static final class Snapshot {
        final int control, status, tags, top;
        final boolean interrupt;
        private final ExtendedReal[] registers;

        Snapshot(int control, int status, int tags, int top, boolean interrupt, ExtendedReal[] registers) {
            this.control = control;
            this.status = status;
            this.tags = tags;
            this.top = top;
            this.interrupt = interrupt;
            this.registers = registers;
        }

        boolean busy() {
            return (status & BUSY) != 0;
        }

        int tag(int register) {
            return tags >>> (((top + register) & 7) * 2) & 3;
        }

        ExtendedReal register(int register) {
            return registers[(top + register) & 7];
        }
    }
}
