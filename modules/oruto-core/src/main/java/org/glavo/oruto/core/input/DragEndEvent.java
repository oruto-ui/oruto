package org.glavo.oruto.core.input;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Final position and velocity in logical units per second. Cancellation reports zero velocity.
@SuppressWarnings("exports")
@NotNullByDefault
public record DragEndEvent(Widget owner, @Nullable PartId partId, int pointerId, PointerKind kind,
                           float x, float y, float velocityX, float velocityY, boolean cancelled,
                           int modifiersMask, long timestampNanos) {}
