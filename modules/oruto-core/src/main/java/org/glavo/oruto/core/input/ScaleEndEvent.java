package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.Nullable;

/// Focal velocity in logical units per second and scale change per second at release.
@SuppressWarnings("exports")
@NotNullByDefault
public record ScaleEndEvent(Widget owner, @Nullable PartId partId,
                            float focalVelocityX, float focalVelocityY,
                            float scaleVelocity, int remainingPointerCount,
                            boolean cancelled, int modifiersMask,
                            long timestampNanos) {}
