package org.glavo.oruto.core.input;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Drag motion in logical units relative to both the last sample and the initial press.
@SuppressWarnings("exports")
@NotNullByDefault
public record DragUpdateEvent(Widget owner, @Nullable PartId partId, int pointerId, PointerKind kind,
                              float x, float y, float deltaX, float deltaY,
                              float totalDeltaX, float totalDeltaY,
                              int modifiersMask, long timestampNanos) {}
