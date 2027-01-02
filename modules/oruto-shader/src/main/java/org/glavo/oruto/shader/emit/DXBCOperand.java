package org.glavo.oruto.shader.emit;

import org.glavo.oruto.shader.ir.ShaderType;
import org.jetbrains.annotations.NotNullByDefault;

/// One SM 5 operand. Matrix values refer to the first column of a consecutive run.
@NotNullByDefault
record DXBCOperand(int file, int index, int offset, int swizzle, int modifier) {
    /// Register file codes in bits 12 through 19 of an operand.
    static final int TEMP = 0, INPUT = 1, OUTPUT = 2, LITERAL = 4, SAMPLER = 6, RESOURCE = 7, BUFFER = 8, NULL = 13,
            UAV = 30, THREAD_ID = 32, GROUP_ID = 33, LOCAL_THREAD_ID = 34, GROUP_INDEX = 36;

    /// Returns whether this register file encodes a zero-dimensional compute system value.
    boolean isComputeBuiltIn() {
        return file == THREAD_ID || file == GROUP_ID || file == LOCAL_THREAD_ID || file == GROUP_INDEX;
    }

    /// A scalar immediate broadcasts to all active lanes.
    static DXBCOperand literal(int bits) {
        return new DXBCOperand(LITERAL, bits, 0, 0, 0);
    }

    /// Width of one column in lanes.
    static int width(ShaderType type) {
        return type.isMatrix() ? type.std140Size() / 16 : type.componentCount();
    }

    /// Destination mask of a scalar or one vector column.
    static int mask(ShaderType type) { return (1 << width(type)) - 1; }

    /// Selects the given consecutive lanes, padding unused lanes with the first.
    static DXBCOperand register(int file, int index, int offset, int first, int width) {
        int swizzle = first * 0x55;
        for (int i = 1; i < width; i++) swizzle ^= (first ^ (first + i)) << (i * 2);
        return new DXBCOperand(file, index, offset, swizzle, 0);
    }

    /// Selects another column in a matrix.
    DXBCOperand column(int n) {
        if (n == 0) return this;
        return file == BUFFER ? new DXBCOperand(file, index, offset + n, swizzle, modifier)
                : new DXBCOperand(file, index + n, offset, swizzle, modifier);
    }

    /// Maps a logical component to its physical source lane.
    int lane(int component) { return swizzle >> (2 * component) & 3; }

    /// Selects a scalar component.
    DXBCOperand scalar(int component) { return shuffle(lane(component) * 0x55); }

    /// Uses an already composed physical swizzle.
    DXBCOperand shuffle(int lanes) { return new DXBCOperand(file, index, offset, lanes, modifier); }

    /// Composes a source swizzle without copying any lanes.
    DXBCOperand select(String components) {
        int lanes = 0;
        for (int i = 0; i < 4; i++) {
            char c = components.charAt(i < components.length() ? i : 0);
            lanes |= lane("xyzwrgba".indexOf(c) % 4) << (2 * i);
        }
        return shuffle(lanes);
    }

    /// Folds a floating-point sign change into the operand.
    DXBCOperand neg() {
        return file == LITERAL ? literal(index ^ Integer.MIN_VALUE)
                : new DXBCOperand(file, index, offset, swizzle, modifier ^ 1);
    }

    /// Folds floating-point absolute value into the operand.
    DXBCOperand abs() {
        return file == LITERAL ? literal(index & Integer.MAX_VALUE)
                : new DXBCOperand(file, index, offset, swizzle, 2);
    }
}
