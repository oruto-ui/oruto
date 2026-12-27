package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.Nullable;

/// Cumulative scale and clockwise rotation with incremental deltas since the previous sample.
@SuppressWarnings("exports")
@NotNullByDefault
public record ScaleUpdateEvent(Widget owner, @Nullable PartId partId,
                               float focalPointX, float focalPointY,
                               float focalDeltaX, float focalDeltaY,
                               float scale, float horizontalScale, float verticalScale,
                               float scaleDelta, float rotationRadians, float rotationDeltaRadians,
                               int pointerCount, int modifiersMask,
                               long timestampNanos) {}
