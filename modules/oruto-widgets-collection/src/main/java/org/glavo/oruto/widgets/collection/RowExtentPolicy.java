package org.glavo.oruto.widgets.collection;

import org.glavo.oruto.base.reactive.ToFloatFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Row height sizing strategy for {@link VirtualTableWidget}.
///
/// {@link Fixed} preserves the O(1) zero-allocation arithmetic fast path, while {@link Variable}
/// uses a Fenwick-tree {@code VariableExtentIndex} with anchor-stable scroll compensation.
@NotNullByDefault
public sealed interface RowExtentPolicy<T> permits RowExtentPolicy.Fixed, RowExtentPolicy.Variable {
    /// Uniform row height using exact O(1) multiplication without allocating an extent index.
    @NotNullByDefault
    record Fixed<T>(float rowHeight) implements RowExtentPolicy<T> {
        /// Validates a positive finite uniform row height.
        public Fixed {
            if (!Float.isFinite(rowHeight) || rowHeight <= 0f) {
                throw new IllegalArgumentException("rowHeight must be finite and > 0");
            }
        }
    }

    /// Per-row measured heights bounded within {@code [minRowHeight, maxRowHeight]}.
    @NotNullByDefault
    record Variable<T>(
            float estimatedRowHeight,
            float minRowHeight,
            float maxRowHeight,
            @Nullable ToFloatFunction<? super T> heightHint
    ) implements RowExtentPolicy<T> {
        /// Validates extent bounds and initial estimate.
        public Variable {
            if (!Float.isFinite(estimatedRowHeight) || estimatedRowHeight <= 0f) {
                throw new IllegalArgumentException("estimatedRowHeight must be finite and > 0");
            }
            if (!Float.isFinite(minRowHeight) || minRowHeight < 0f
                    || Float.isNaN(maxRowHeight) || maxRowHeight < minRowHeight) {
                throw new IllegalArgumentException("Invalid row height bounds");
            }
        }
    }

    /// Creates a fixed uniform row height policy.
    static <T> Fixed<T> fixed(float rowHeight) {
        return new Fixed<>(rowHeight);
    }

    /// Creates a variable row height policy with unbounded maximum height and no hint.
    static <T> Variable<T> variable(float estimatedRowHeight) {
        return new Variable<>(estimatedRowHeight, 1f, Float.POSITIVE_INFINITY, null);
    }

    /// Creates a variable row height policy seeded by an optional per-item {@code heightHint}.
    static <T> Variable<T> variable(float estimatedRowHeight, @Nullable ToFloatFunction<? super T> heightHint) {
        return new Variable<>(estimatedRowHeight, 1f, Float.POSITIVE_INFINITY, heightHint);
    }
}
