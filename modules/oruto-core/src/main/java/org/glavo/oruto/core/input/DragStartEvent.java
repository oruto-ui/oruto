package org.glavo.oruto.core.input;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// First accepted drag sample. Deltas include all movement since the initial press.
@SuppressWarnings("exports")
@NotNullByDefault
public record DragStartEvent(Widget owner, @Nullable PartId partId, int pointerId, PointerKind kind,
                             float startX, float startY, float x, float y, float deltaX, float deltaY,
                             int modifiersMask, long timestampNanos) {}
