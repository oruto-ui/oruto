package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.Nullable;

/// Initial focal point of a combined gesture in surface coordinates.
@SuppressWarnings("exports")
@NotNullByDefault
public record ScaleStartEvent(Widget owner, @Nullable PartId partId,
                              float focalPointX, float focalPointY,
                              int pointerCount, int modifiersMask,
                              long timestampNanos) {}
