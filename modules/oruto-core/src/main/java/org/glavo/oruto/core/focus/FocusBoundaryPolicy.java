package org.glavo.oruto.core.focus;

import org.jetbrains.annotations.*;

/// Traversal behavior at the edge of a focus scope.
@NotNullByDefault
public enum FocusBoundaryPolicy {
    WRAP, CLAMP, EXIT_TO_PARENT
}
