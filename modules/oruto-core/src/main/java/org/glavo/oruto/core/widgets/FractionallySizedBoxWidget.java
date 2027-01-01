package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.text.TextDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Sizes its single child to a bounded fraction of available parent constraints and aligns it
/// inside the incoming space (matching Flutter {@code FractionallySizedBox} / Compose {@code fillMaxWidth(fraction)}).
@NotNullByDefault
public final class FractionallySizedBoxWidget extends ContainerWidget {
    /// Horizontal fraction of bounded parent width, or NaN for passthrough.
    private float widthFactor = Float.NaN;
    /// Vertical fraction of bounded parent height, or NaN for passthrough.
    private float heightFactor = Float.NaN;
    /// Placement inside the available space (horizontally mirrored in RTL).
    private Alignment alignment = Alignment.CENTER;

    /// Creates an empty fractional box.
    public FractionallySizedBoxWidget() {}

    /// Creates a fractional box with optional width and height factors (`Float.NaN` leaves axis unchanged).
    public static FractionallySizedBoxWidget of(float widthFactor, float heightFactor) {
        return new FractionallySizedBoxWidget().widthFactor(widthFactor).heightFactor(heightFactor);
    }

    /// Creates a fractional box from boxed nullable factors.
    public static FractionallySizedBoxWidget of(@Nullable Float widthFactor, @Nullable Float heightFactor) {
        return of(widthFactor == null ? Float.NaN : widthFactor,
                heightFactor == null ? Float.NaN : heightFactor);
    }

    /// Validates an optional nonnegative finite fraction.
    private static float validateFactor(float value) {
        if (Float.isNaN(value)) return Float.NaN;
        if (!Float.isFinite(value) || value < 0f) {
            throw new IllegalArgumentException("Factor must be finite and >= 0 (or NaN): " + value);
        }
        return value;
    }

    /// Sets the horizontal fraction (`>= 0`, or `Float.NaN` to leave width unconstrained).
    public FractionallySizedBoxWidget widthFactor(float factor) {
        checkMutation();
        widthFactor = validateFactor(factor);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the vertical fraction (`>= 0`, or `Float.NaN` to leave height unconstrained).
    public FractionallySizedBoxWidget heightFactor(float factor) {
        checkMutation();
        heightFactor = validateFactor(factor);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets alignment of the child within available space.
    public FractionallySizedBoxWidget alignment(Alignment value) {
        checkMutation();
        alignment = Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Replaces the single child widget.
    public FractionallySizedBoxWidget child(WidgetSource source) {
        super.children(Objects.requireNonNull(source, "source"));
        return this;
    }

    /// Returns the horizontal factor, or `Float.NaN` when unset.
    public float widthFactor() {
        return widthFactor;
    }

    /// Returns the vertical factor, or `Float.NaN` when unset.
    public float heightFactor() {
        return heightFactor;
    }

    /// Returns the configured alignment.
    public Alignment alignment() {
        return alignment;
    }

    /// Measures child once with tightened fractional bounds when parent axes are bounded.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float cMinW = limits.minWidth();
        float cMaxW = limits.maxWidth();
        float cMinH = limits.minHeight();
        float cMaxH = limits.maxHeight();
        boolean tightW = Float.isFinite(widthFactor) && Float.isFinite(limits.maxWidth());
        boolean tightH = Float.isFinite(heightFactor) && Float.isFinite(limits.maxHeight());
        // Clamp fractional targets to [0, max] rather than [min, max] so tight parents still
        // allow a child to occupy a smaller fraction and be aligned within the parent bounds.
        float targetW = tightW ? Math.clamp(limits.maxWidth() * widthFactor, 0f, limits.maxWidth()) : Float.NaN;
        float targetH = tightH ? Math.clamp(limits.maxHeight() * heightFactor, 0f, limits.maxHeight()) : Float.NaN;
        if (tightW) {
            cMinW = cMaxW = targetW;
        }
        if (tightH) {
            cMinH = cMaxH = targetH;
        }
        var childLimits = new BoxConstraints(cMinW, cMaxW, cMinH, cMaxH);

        if (children().isEmpty()) {
            Size empty = limits.constrain(new Size(
                    tightW ? targetW : 0f,
                    tightH ? targetH : 0f));
            return LayoutMetrics.of(empty.width(), empty.height());
        }

        var child = children().getFirst();
        var cm = cx.layout(child, childLimits, false);
        Size resolved = limits.constrain(new Size(
                Float.isFinite(limits.maxWidth()) ? Math.max(cm.width(), limits.minWidth()) : cm.width(),
                Float.isFinite(limits.maxHeight()) ? Math.max(cm.height(), limits.minHeight()) : cm.height()));
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float fx = rtl ? 1f - alignment.x : alignment.x;
        float dx = (resolved.width() - cm.width()) * fx;
        float dy = (resolved.height() - cm.height()) * alignment.y;
        cx.place(child, dx, dy);
        return LayoutMetrics.of(resolved.width(), resolved.height());
    }

    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        if (children().isEmpty()) return 0f;
        float base = cx.intrinsic(children().getFirst());
        boolean horizontal = (kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE)
                != cx.writingMode().isVertical();
        float factor = horizontal ? widthFactor : heightFactor;
        if (Float.isFinite(factor) && factor > 0f) return base / factor;
        return base;
    }
}
