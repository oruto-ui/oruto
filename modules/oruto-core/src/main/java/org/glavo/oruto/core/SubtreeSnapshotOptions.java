package org.glavo.oruto.core;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Configuration controlling how {@link UIRuntime#captureSubtreeScene} extracts a widget subtree snapshot.
@NotNullByDefault
public record SubtreeSnapshotOptions(
        Color backgroundColor,
        float scaleFactor,
        float padding,
        boolean includeVisualOverflow
) {
    /// Transparent bounds-tight snapshot inheriting the runtime scale factor.
    private static final SubtreeSnapshotOptions DEFAULTS =
            new SubtreeSnapshotOptions(Color.TRANSPARENT, 0f, 0f, false);
    /// Transparent snapshot expanding bounds to include visual overflow such as outer shadows.
    private static final SubtreeSnapshotOptions VISUAL_OVERFLOW =
            new SubtreeSnapshotOptions(Color.TRANSPARENT, 0f, 0f, true);

    /// Validates background, scale factor (`0f` means inherit runtime scale), and padding.
    public SubtreeSnapshotOptions {
        Objects.requireNonNull(backgroundColor, "backgroundColor");
        if (!Float.isFinite(scaleFactor) || scaleFactor < 0f) {
            throw new IllegalArgumentException("scaleFactor must be 0 (inherit) or finite positive");
        }
        if (!Float.isFinite(padding) || padding < 0f) {
            throw new IllegalArgumentException("padding must be finite and non-negative");
        }
    }

    /// Returns default options (transparent background, runtime scale, no padding, layout bounds only).
    public static SubtreeSnapshotOptions defaults() {
        return DEFAULTS;
    }

    /// Returns options expanding capture bounds to encompass visual overflow such as outer drop shadows.
    public static SubtreeSnapshotOptions visualOverflow() {
        return VISUAL_OVERFLOW;
    }

    /// Returns a copy with the requested background clear color.
    public SubtreeSnapshotOptions withBackgroundColor(Color color) {
        return new SubtreeSnapshotOptions(color, scaleFactor, padding, includeVisualOverflow);
    }

    /// Returns a copy overriding the scale factor (`0f` inherits the runtime scale).
    public SubtreeSnapshotOptions withScaleFactor(float scale) {
        return new SubtreeSnapshotOptions(backgroundColor, scale, padding, includeVisualOverflow);
    }

    /// Returns a copy adding symmetric logical padding around the captured bounds.
    public SubtreeSnapshotOptions withPadding(float padding) {
        return new SubtreeSnapshotOptions(backgroundColor, scaleFactor, padding, includeVisualOverflow);
    }

    /// Returns a copy controlling whether visual overflow beyond layout bounds is included.
    public SubtreeSnapshotOptions withVisualOverflow(boolean include) {
        return new SubtreeSnapshotOptions(backgroundColor, scaleFactor, padding, include);
    }
}
