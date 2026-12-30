package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Visual layout style of a {@link ButtonMatrixWidget}.
@NotNullByDefault
public enum ButtonMatrixStyle {
    /// Independent tactile tiles separated by configurable row and column gaps.
    SEPARATED,
    /// Zero-gap 2D segmented matrix with shared 1px interior hairlines and outer rounded corners.
    CONNECTED
}
