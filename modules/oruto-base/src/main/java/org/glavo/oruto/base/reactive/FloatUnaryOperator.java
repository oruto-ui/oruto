package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;

/// Specialization of unary operator for {@code float} operands and results.
@FunctionalInterface
@NotNullByDefault
public interface FloatUnaryOperator {
    /// Applies this operator to {@code operand}.
    float applyAsFloat(float operand);
}
