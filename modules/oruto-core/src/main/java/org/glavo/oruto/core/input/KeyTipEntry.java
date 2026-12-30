package org.glavo.oruto.core.input;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable KeyTip badge descriptor computed by {@link AccessKeyManager}.
@NotNullByDefault
public record KeyTipEntry(
        Widget target,
        String sequence,
        Rect anchorWorldBounds,
        Rect badgeBounds,
        boolean matchesPrefix) {}
