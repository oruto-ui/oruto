package org.glavo.oruto.core.input;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Press, release or cancellation sample for a tap in logical window coordinates.
@SuppressWarnings("exports")
@NotNullByDefault
public record TapEvent(Widget owner, @Nullable PartId partId, int pointerId, PointerKind kind,
                       float x, float y, int button,
                       int modifiersMask, long timestampNanos) {}
