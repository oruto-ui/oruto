package org.glavo.oruto.scene;

import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable clipping geometry in local coordinates.
@SuppressWarnings("exports")
@NotNullByDefault
public sealed interface ClipShape permits RectClip, RoundedRectClip, PathClip {
    /// Conservative local bounds.
    Rect bounds();
}
