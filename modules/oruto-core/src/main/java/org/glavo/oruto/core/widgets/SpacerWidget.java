package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.jetbrains.annotations.NotNullByDefault;

/// Growable whitespace filler for {@link FlexWidget} rows and columns with zero cross-axis inflation,
/// no hit testing, no focus, and no semantic node.
@NotNullByDefault
public final class SpacerWidget extends Widget {
    /// Minimum extent along the layout axis in logical dp.
    private float minExtent;
    /// Flex grow weight attached via {@link FlexLayoutData}.
    private float flex;

    /// Creates a spacer with {@code flex} weight and optional {@code minExtent}.
    private SpacerWidget(float flex, float minExtent) {
        if (!(flex > 0f) || !Float.isFinite(flex)) {
            throw new IllegalArgumentException("Spacer flex must be finite and > 0: " + flex);
        }
        if (!(minExtent >= 0f) || !Float.isFinite(minExtent)) {
            throw new IllegalArgumentException("Spacer minExtent must be finite and >= 0: " + minExtent);
        }
        this.flex = flex;
        this.minExtent = minExtent;
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        focusable(false);
        FlexLayoutData.grow(flex).applyTo(this);
    }

    /// Creates a spacer with flex weight {@code 1.0} and zero minimum extent.
    public static SpacerWidget create() {
        return new SpacerWidget(1f, 0f);
    }

    /// Creates a spacer with an explicit positive flex grow weight.
    public static SpacerWidget flex(float factor) {
        return new SpacerWidget(factor, 0f);
    }

    /// Creates a spacer with flex weight {@code 1.0} and the given minimum extent.
    public static SpacerWidget minExtent(float extent) {
        return new SpacerWidget(1f, extent);
    }

    /// Updates the minimum extent along both constraints without inflating intrinsics.
    public SpacerWidget setMinExtent(float value) {
        checkMutation();
        if (!(value >= 0f) || !Float.isFinite(value)) {
            throw new IllegalArgumentException("Spacer minExtent must be finite and >= 0: " + value);
        }
        minExtent = value;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Updates the flex grow weight applied to the enclosing {@link FlexWidget}.
    public SpacerWidget setFlex(float value) {
        checkMutation();
        if (!(value > 0f) || !Float.isFinite(value)) {
            throw new IllegalArgumentException("Spacer flex must be finite and > 0: " + value);
        }
        flex = value;
        FlexLayoutData.grow(value).applyTo(this);
        return this;
    }

    /// Returns the configured flex grow weight.
    public float flex() {
        return flex;
    }

    /// Returns the configured minimum extent in logical dp.
    public float minExtent() {
        return minExtent;
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        boolean tightW = limits.minWidth() == limits.maxWidth();
        boolean tightH = limits.minHeight() == limits.maxHeight();
        float w = tightW ? limits.minWidth() : (tightH ? limits.minWidth() : Math.clamp(minExtent, limits.minWidth(), limits.maxWidth()));
        float h = tightH ? limits.minHeight() : (tightW ? limits.minHeight() : Math.clamp(minExtent, limits.minHeight(), limits.maxHeight()));
        return LayoutMetrics.of(w, h);
    }

    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return 0f;
    }
}
