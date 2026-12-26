package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.TriangleMesh;
import java.util.Objects;

/// A mesh in local logical coordinates, clipped to its layout box.
@NotNullByDefault
@SuppressWarnings("exports")
public class MeshWidget extends Widget implements OverlayPainter {
    /// Immutable current geometry.
    private TriangleMesh mesh;

    /// Uses the mesh extent as the preferred size.
    public MeshWidget(TriangleMesh mesh) { this.mesh = Objects.requireNonNull(mesh); }

    /// Replaces the mesh without relayout when the extent is stable.
    public void setMesh(TriangleMesh value) {
        checkMutation();
        boolean resized = !mesh.bounds().equals(value.bounds());
        mesh = value;
        markDirty(resized ? DirtyDomain.LAYOUT : DirtyDomain.PAINT);
    }

    /// Allocates the positive quadrant of the local mesh.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        var r = mesh.bounds();
        var size = constraints.constrain(new Size(Math.max(0,r.maxX()), Math.max(0,r.maxY())));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Reports the positive mesh extent so shrinkable flex items retain their natural size.
    @Override public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        var r = mesh.bounds();
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        return Math.max(0, inline != cx.writingMode().isVertical() ? r.maxX() : r.maxY());
    }

    /// Records the current snapshot.
    @Override public void paintOverlay(Canvas canvas, Rect area) { canvas.drawTriangleMesh(mesh); }
}
