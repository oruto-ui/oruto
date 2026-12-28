package org.glavo.oruto.core.layout;

import org.jetbrains.annotations.NotNullByDefault;

/// Natural size requested along a writing axis.
@NotNullByDefault
public enum IntrinsicKind {
    /// Narrowest inline extent.
    MIN_INLINE,
    /// Unwrapped inline extent.
    MAX_INLINE,
    /// Minimum line stack.
    MIN_BLOCK,
    /// Preferred line stack.
    MAX_BLOCK
}
