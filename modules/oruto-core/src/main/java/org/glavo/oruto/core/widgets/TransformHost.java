package org.glavo.oruto.core.widgets;

import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.scene.composition.MotionTransformTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Internal single-child host carrying a constant {@link MotionTransformTrack} so parent containers
/// can apply static scale or quarter-turn transforms (and independent clips) across both scene
/// projection and inverse pointer hit testing with zero dynamic composition overhead.
@NotNullByDefault
final class TransformHost extends ContainerWidget {
    /// Lazily allocated slot identity for the static transform track.
    private long transformSlot;
    /// Translation along X applied after scale and rotation.
    private float tx;
    /// Translation along Y applied after scale and rotation.
    private float ty;
    /// Scale along X around the host's top-left origin.
    private float sx = 1f;
    /// Scale along Y around the host's top-left origin.
    private float sy = 1f;
    /// Rotation in radians around the host's top-left origin.
    private float rotationRadians;
    /// Child constraints installed by the owning container prior to measuring this host.
    private BoxConstraints childConstraints = BoxConstraints.unbounded();

    /// Replaces the single wrapped child widget, or clears it when {@code null}.
    void setChild(@Nullable Widget child) {
        if (child == null) children(List.of());
        else children(child);
    }

    /// Configures constraints forwarded once to the child during {@link #measure}.
    void setChildConstraints(BoxConstraints constraints) {
        this.childConstraints = constraints;
    }

    /// Updates the constant affine components emitted by {@link #compositionBinding},
    /// invalidating scene projection only when a component actually changes.
    void setTransform(float tx, float ty, float sx, float sy, float rotationRadians) {
        if (this.tx == tx && this.ty == ty && this.sx == sx && this.sy == sy
                && this.rotationRadians == rotationRadians) {
            return;
        }
        this.tx = tx;
        this.ty = ty;
        this.sx = sx;
        this.sy = sy;
        this.rotationRadians = rotationRadians;
        markSubtreePaintDirty();
    }

    /// Forces scene re-projection of this host's constant transform when parent parameters change.
    void markTransformDirty() {
        markDirty(DirtyDomain.PAINT);
    }

    @Override
    protected @Nullable CompositionBinding compositionBinding(Rect bounds, long nowNanos) {
        if (tx == 0f && ty == 0f && sx == 1f && sy == 1f && rotationRadians == 0f) return null;
        if (transformSlot == 0L) transformSlot = CompositionSlot.allocate().id();
        return new CompositionBinding(new MotionTransformTrack(
                transformSlot,
                new ScalarMotion.Constant(tx),
                new ScalarMotion.Constant(ty),
                new ScalarMotion.Constant(sx),
                new ScalarMotion.Constant(sy),
                new ScalarMotion.Constant(rotationRadians),
                bounds.x(), bounds.y()), null, null);
    }

    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        if (children().isEmpty()) return 0f;
        return cx.intrinsic(children().getFirst());
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        if (children().isEmpty()) {
            return LayoutMetrics.of(0f, 0f);
        }
        var child = children().getFirst();
        var metrics = cx.layout(child, childConstraints, false);
        cx.place(child, 0f, 0f);
        return metrics;
    }
}
