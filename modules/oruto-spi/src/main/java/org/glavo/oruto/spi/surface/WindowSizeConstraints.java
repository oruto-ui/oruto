package org.glavo.oruto.spi.surface;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Size;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Logical client bounds. Null and zero axes impose no limit.
@NotNullByDefault
public record WindowSizeConstraints(@Nullable Size minLogicalSize, @Nullable Size maxLogicalSize) {
    /// No minimum or maximum.
    public static final WindowSizeConstraints UNCONSTRAINED = new WindowSizeConstraints(null, null);

    /// Size already guarantees finite nonnegative axes.
    public WindowSizeConstraints {
        if (minLogicalSize != null && maxLogicalSize != null &&
                ((maxLogicalSize.width() > 0 && minLogicalSize.width() > maxLogicalSize.width())
                || (maxLogicalSize.height() > 0 && minLogicalSize.height() > maxLogicalSize.height()))) {
            throw new IllegalArgumentException("Minimum exceeds maximum");
        }
    }

    /// Lower bound only.
    public static WindowSizeConstraints min(Size value) { return new WindowSizeConstraints(Objects.requireNonNull(value), null); }
    /// Upper bound only.
    public static WindowSizeConstraints max(Size value) { return new WindowSizeConstraints(null, Objects.requireNonNull(value)); }
    /// Both bounds.
    public static WindowSizeConstraints between(Size min, Size max) {
        return new WindowSizeConstraints(Objects.requireNonNull(min), Objects.requireNonNull(max));
    }

    /// Lower bound with zero for unspecified axes.
    public Size minimum() { return minLogicalSize == null ? Size.ZERO : minLogicalSize; }
    /// Upper bound with zero for unspecified axes.
    public Size maximum() { return maxLogicalSize == null ? Size.ZERO : maxLogicalSize; }
    /// Clamps both logical axes independently.
    public Size constrain(Size size) {
        Size min = minimum(), max = maximum();
        return new Size(Math.clamp(size.width(), min.width(), max.width() > 0 ? max.width() : Float.MAX_VALUE),
                Math.clamp(size.height(), min.height(), max.height() > 0 ? max.height() : Float.MAX_VALUE));
    }
}
