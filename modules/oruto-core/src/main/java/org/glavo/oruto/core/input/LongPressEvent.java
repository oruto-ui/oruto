package org.glavo.oruto.core.input;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Long-press position and origin in logical window coordinates on the monotonic timeline.
@SuppressWarnings("exports")
@NotNullByDefault
public record LongPressEvent(Widget owner, @Nullable PartId partId, int pointerId, PointerKind kind,
                             float startX, float startY, float x, float y,
                             int modifiersMask, long timestampNanos) {}
