package org.glavo.oruto.shader.emit;

import org.glavo.oruto.shader.ir.BinaryOp;
import org.jetbrains.annotations.NotNullByDefault;

/// Shared literal and operator formatting helpers for text-based shader emitters.
@NotNullByDefault
final class TextEmitterSupport {
    /// Static utility class.
    private TextEmitterSupport() {}

    /// Formats a signed 32-bit integer literal without overflowing {@code Integer.MIN_VALUE}.
    static String integer(int value) {
        return value == Integer.MIN_VALUE ? "(-2147483647 - 1)" : Integer.toString(value);
    }

    /// Returns the infix operator spelling shared by HLSL, MSL, GLSL, and scalar WGSL.
    static String symbol(BinaryOp op) {
        return switch (op) {
            case ADD -> "+";
            case SUB -> "-";
            case MUL -> "*";
            case DIV -> "/";
            case MOD -> "%";
            case BIT_AND -> "&";
            case BIT_OR -> "|";
            case BIT_XOR -> "^";
            case SHL -> "<<";
            case SHR -> ">>";
            case EQ -> "==";
            case NE -> "!=";
            case LT -> "<";
            case LE -> "<=";
            case GT -> ">";
            case GE -> ">=";
            case AND -> "&&";
            case OR -> "||";
        };
    }
}
