package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.MeshGradient;
import org.jetbrains.annotations.NotNullByDefault;

/// Retained leaf widget displaying an N×M {@link MeshGradient}.
@NotNullByDefault
public final class MeshGradientWidget extends Widget {
    /// Active mesh gradient specification.
    private MeshGradient gradient;

    /// Creates a leaf widget rendering {@code gradient}.
    private MeshGradientWidget(MeshGradient gradient) {
        this.gradient = Objects.requireNonNull(gradient, "gradient");
    }

    /// Creates a {@link MeshGradientWidget} for {@code gradient}.
    public static MeshGradientWidget of(MeshGradient gradient) {
        return new MeshGradientWidget(gradient);
    }

    /// Returns the active mesh gradient specification.
    public MeshGradient gradient() {
        return gradient;
    }

    /// Replaces the displayed mesh gradient and requests repaint only.
    public MeshGradientWidget gradient(MeshGradient gradient) {
        checkMutation();
        Objects.requireNonNull(gradient, "gradient");
        if (!this.gradient.equals(gradient)) {
            this.gradient = gradient;
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Fills available finite space (or collapses to minimum constraints when unbounded).
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        float w = Float.isFinite(constraints.maxWidth()) ? constraints.maxWidth() : constraints.minWidth();
        float h = Float.isFinite(constraints.maxHeight()) ? constraints.maxHeight() : constraints.minHeight();
        var size = constraints.constrain(new Size(w, h));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Mesh gradients have zero minimum intrinsic extent.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return 0f;
    }

    /// Records the mesh gradient directly into this widget's base display list.
    @Override
    public java.util.function.Consumer<org.glavo.oruto.scene.Canvas> recordPrimaryPaint(
            org.glavo.oruto.base.geometry.Rect localArea, float scale, boolean ePaper) {
        return org.glavo.oruto.core.internal.PrimaryPainters.meshGradient(gradient, localArea);
    }
}
