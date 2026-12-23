package cloud.oruto.text;

import cloud.oruto.base.geometry.Point;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Physical insertion segment and an optional counterpart at a bidi transition.
@SuppressWarnings("exports")
@NotNullByDefault
public record CaretMetrics(Point start, Point end, int lineIndex, TextDirection direction,
                           @Nullable Point secondaryStart, @Nullable Point secondaryEnd) {}
