package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.jetbrains.annotations.NotNullByDefault;

/// Enforces a positive finite {@code width / height} aspect ratio against incoming constraints
/// using a deterministic single-pass solver.
@NotNullByDefault
public final class AspectRatioWidget extends ContainerWidget {
    /// Positive finite width-to-height ratio.
    private float aspectRatio = 1f;

    /// Creates an aspect-ratio container enforcing {@code ratio}.
    public AspectRatioWidget(float ratio) {
        aspectRatio(ratio);
    }

    /// Creates an aspect-ratio container wrapping {@code child}.
    public static AspectRatioWidget of(float ratio, WidgetSource child) {
        return new AspectRatioWidget(ratio).child(child);
    }

    /// Updates the width-to-height ratio (strictly positive and finite).
    public AspectRatioWidget aspectRatio(float ratio) {
        checkMutation();
        if (!(ratio > 0f) || !Float.isFinite(ratio)) {
            throw new IllegalArgumentException("aspectRatio must be finite and > 0: " + ratio);
        }
        aspectRatio = ratio;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Returns the configured width-to-height ratio.
    public float aspectRatio() {
        return aspectRatio;
    }

    /// Replaces the single child widget.
    public AspectRatioWidget child(WidgetSource source) {
        super.children(Objects.requireNonNull(source, "source"));
        return this;
    }

    /// Deterministic single-pass solver picking the largest finite size matching {@code ratio} inside {@code limits}.
    public static Size resolveSize(BoxConstraints limits, float ratio) {
        if (limits.minWidth() == limits.maxWidth() && limits.minHeight() == limits.maxHeight()) {
            return new Size(limits.minWidth(), limits.minHeight());
        }
        float minW = limits.minWidth();
        float maxW = limits.maxWidth();
        float minH = limits.minHeight();
        float maxH = limits.maxHeight();

        if (Float.isFinite(maxW)) {
            float w = maxW;
            float h = w / ratio;
            if (h >= minH && h <= maxH) return new Size(w, h);
        }
        if (Float.isFinite(maxH)) {
            float h = maxH;
            float w = h * ratio;
            if (w >= minW && w <= maxW) return new Size(w, h);
        }
        if (minW > 0f && Float.isFinite(minW)) {
            float w = minW;
            float h = w / ratio;
            if (h >= minH && h <= maxH) return new Size(w, h);
        }
        if (minH > 0f && Float.isFinite(minH)) {
            float h = minH;
            float w = h * ratio;
            if (w >= minW && w <= maxW) return new Size(w, h);
        }
        float fallbackW = Float.isFinite(minW) ? minW : 0f;
        float fallbackH = Float.isFinite(minH) ? minH : 0f;
        if (Float.isFinite(maxW) && fallbackW > maxW) fallbackW = maxW;
        if (Float.isFinite(maxH) && fallbackH > maxH) fallbackH = maxH;
        return limits.constrain(new Size(fallbackW, fallbackH));
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        Size resolved = resolveSize(limits, aspectRatio);
        if (!children().isEmpty()) {
            var child = children().getFirst();
            // When both axes are unbounded, fall back cleanly to the child's preferred extent.
            if (!Float.isFinite(limits.maxWidth()) && !Float.isFinite(limits.maxHeight())
                    && resolved.width() == 0f && resolved.height() == 0f) {
                var pref = cx.preferredSize(child);
                float w = pref.width();
                float h = w > 0f ? w / aspectRatio : pref.height();
                if (w == 0f && h > 0f) w = h * aspectRatio;
                resolved = limits.constrain(new Size(w, h));
            }
            cx.layout(child, BoxConstraints.tightFor(resolved.width(), resolved.height()), false);
            cx.place(child, 0f, 0f);
        }
        return LayoutMetrics.of(resolved.width(), resolved.height());
    }

    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        boolean horizontal = (kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE)
                != cx.writingMode().isVertical();
        if (Float.isFinite(crossExtent) && crossExtent > 0f) {
            return horizontal ? crossExtent * aspectRatio : crossExtent / aspectRatio;
        }
        return children().isEmpty() ? 0f : cx.intrinsic(children().getFirst());
    }
}
