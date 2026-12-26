package org.glavo.oruto.shader.ir;

import org.jetbrains.annotations.NotNullByDefault;

/// Pairwise arithmetic, comparison and logic.
@NotNullByDefault
@SuppressWarnings("exports")
public enum BinaryOp {
    ADD, SUB, MUL, DIV, MOD, BIT_AND, BIT_OR, BIT_XOR, SHL, SHR, EQ, NE, LT, LE, GT, GE, AND, OR
}
