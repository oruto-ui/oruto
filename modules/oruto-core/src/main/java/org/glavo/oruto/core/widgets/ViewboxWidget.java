package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.scene.composition.MotionClipTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-child container scaling its subtree uniformly or non-uniformly via a constant
/// compositor transform so vectors remain sharp and pointer hit testing matches rendered coordinates.
@NotNullByDefault
public final class ViewboxWidget extends ContainerWidget {
    /// Internal host applying the computed constant scale and alignment translation.
    private final TransformHost host = new TransformHost();
    /// Scaling strategy.
    private ViewboxStretch stretch = ViewboxStretch.UNIFORM;
    /// Direction constraint applied to computed scales.
    private ViewboxStretchDirection stretchDirection = ViewboxStretchDirection.BOTH;
    /// Alignment of the scaled child inside the outer layout box.
    private Alignment alignment = Alignment.CENTER;
    /// Optional explicit clipping override; {@code null} clips only for {@link ViewboxStretch#UNIFORM_TO_FILL}.
    private @Nullable Boolean clipContent;
    /// Lazily allocated slot for the static overflow clip.
    private long clipSlot;

    /// Creates an empty viewbox with {@link ViewboxStretch#UNIFORM}, {@link ViewboxStretchDirection#BOTH},
    /// and {@link Alignment#CENTER}.
    public ViewboxWidget() {
        children(host);
    }

    /// Creates an empty viewbox.
    public static ViewboxWidget create() {
        return new ViewboxWidget();
    }

    /// Replaces the single child subtree.
    public ViewboxWidget child(@Nullable WidgetSource child) {
        checkMutation();
        host.setChild(child == null ? null : child.materialize());
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the scaling strategy.
    public ViewboxWidget stretch(ViewboxStretch stretch) {
        checkMutation();
        Objects.requireNonNull(stretch, "stretch");
        if (this.stretch != stretch) {
            this.stretch = stretch;
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
            host.markTransformDirty();
        }
        return this;
    }

    /// Returns the active scaling strategy.
    public ViewboxStretch stretch() {
        return stretch;
    }

    /// Sets the scaling direction constraint.
    public ViewboxWidget stretchDirection(ViewboxStretchDirection direction) {
        checkMutation();
        Objects.requireNonNull(direction, "direction");
        if (this.stretchDirection != direction) {
            this.stretchDirection = direction;
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
            host.markTransformDirty();
        }
        return this;
    }

    /// Returns the active scaling direction constraint.
    public ViewboxStretchDirection stretchDirection() {
        return stretchDirection;
    }

    /// Sets the alignment of the scaled child inside the outer box.
    public ViewboxWidget alignment(Alignment alignment) {
        checkMutation();
        Objects.requireNonNull(alignment, "alignment");
        if (this.alignment != alignment) {
            this.alignment = alignment;
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
            host.markTransformDirty();
        }
        return this;
    }

    /// Returns the alignment of the scaled child.
    public Alignment alignment() {
        return alignment;
    }

    /// Overrides whether overflow outside the outer box is clipped.
    public ViewboxWidget clipContent(boolean clip) {
        checkMutation();
        this.clipContent = clip;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Resolves whether overflow is currently clipped.
    public boolean clipsContent() {
        return clipContent != null ? clipContent : stretch == ViewboxStretch.UNIFORM_TO_FILL;
    }

    /// Applies the directional scale clamp and guards against non-finite or negative scales.
    private float applyDirection(float scale) {
        if (!Float.isFinite(scale)) return 1f;
        float clamped = Math.max(0f, scale);
        return switch (stretchDirection) {
            case UP_ONLY -> Math.max(1f, clamped);
            case DOWN_ONLY -> Math.min(1f, clamped);
            case BOTH -> clamped;
        };
    }

    @Override
    protected @Nullable CompositionBinding compositionBinding(Rect bounds, long nowNanos) {
        if (!clipsContent()) return null;
        if (clipSlot == 0L) clipSlot = CompositionSlot.allocate().id();
        return new CompositionBinding(null, null, new MotionClipTrack(
                clipSlot,
                new ScalarMotion.Constant(bounds.x()),
                new ScalarMotion.Constant(bounds.y()),
                new ScalarMotion.Constant(bounds.maxX()),
                new ScalarMotion.Constant(bounds.maxY()),
                new ScalarMotion.Constant(0f)));
    }

    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return cx.intrinsic(host);
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        host.setChildConstraints(BoxConstraints.unbounded());
        var natural = cx.layout(host, BoxConstraints.unbounded(), false);
        cx.place(host, 0f, 0f);

        float cw = natural.width();
        float ch = natural.height();
        boolean hasMaxW = Float.isFinite(constraints.maxWidth());
        boolean hasMaxH = Float.isFinite(constraints.maxHeight());

        float sx = 1f;
        float sy = 1f;
        switch (stretch) {
            case NONE -> {
                sx = 1f;
                sy = 1f;
            }
            case FILL -> {
                sx = applyDirection(hasMaxW && cw > 0f ? constraints.maxWidth() / cw : 1f);
                sy = applyDirection(hasMaxH && ch > 0f ? constraints.maxHeight() / ch : 1f);
            }
            case UNIFORM -> {
                float s;
                if (cw <= 0f && ch <= 0f) {
                    s = 1f;
                } else if (hasMaxW && hasMaxH) {
                    if (cw <= 0f) s = constraints.maxHeight() / ch;
                    else if (ch <= 0f) s = constraints.maxWidth() / cw;
                    else s = Math.min(constraints.maxWidth() / cw, constraints.maxHeight() / ch);
                } else if (hasMaxW && cw > 0f) {
                    s = constraints.maxWidth() / cw;
                } else if (hasMaxH && ch > 0f) {
                    s = constraints.maxHeight() / ch;
                } else {
                    s = 1f;
                }
                s = applyDirection(s);
                sx = s;
                sy = s;
            }
            case UNIFORM_TO_FILL -> {
                float s;
                if (cw <= 0f && ch <= 0f) {
                    s = 1f;
                } else if (hasMaxW && hasMaxH) {
                    if (cw <= 0f) s = constraints.maxHeight() / ch;
                    else if (ch <= 0f) s = constraints.maxWidth() / cw;
                    else s = Math.max(constraints.maxWidth() / cw, constraints.maxHeight() / ch);
                } else if (hasMaxW && cw > 0f) {
                    s = constraints.maxWidth() / cw;
                } else if (hasMaxH && ch > 0f) {
                    s = constraints.maxHeight() / ch;
                } else {
                    s = 1f;
                }
                s = applyDirection(s);
                sx = s;
                sy = s;
            }
        }

        float sw = cw * sx;
        float sh = ch * sy;
        var outer = constraints.constrain(new Size(sw, sh));
        float tx = (outer.width() - sw) * alignment.x;
        float ty = (outer.height() - sh) * alignment.y;
        host.setTransform(tx, ty, sx, sy, 0f);
        return LayoutMetrics.of(outer.width(), outer.height());
    }
}
