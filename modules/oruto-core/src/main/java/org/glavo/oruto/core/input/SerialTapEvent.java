package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.Nullable;

/// A press or release in a series, timed from its first press.
@SuppressWarnings("exports")
@NotNullByDefault
public record SerialTapEvent(Widget owner, @Nullable PartId partId, int pointerId, PointerKind kind,
                             float x, float y, int button, int count, int modifiersMask,
                             long firstTimestampNanos, long timestampNanos) {}
