package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-child container rotating its subtree in exact 90-degree clockwise quarter-turn steps.
/// Odd turns transpose layout constraints and intrinsic axes in a single measurement pass while
/// keeping scene projection and pointer hit testing aligned via a constant affine transform.
@NotNullByDefault
public final class RotatedBoxWidget extends ContainerWidget {
    /// Internal host applying the constant quarter-turn rotation and translation.
    private final TransformHost host = new TransformHost();
    /// Normalized quarter-turn count in {@code [0, 3]}.
    private int quarterTurns;

    /// Creates an empty unrotated box.
    public RotatedBoxWidget() {
        this(0);
    }

    /// Creates an empty box rotated clockwise by {@code Math.floorMod(quarterTurns, 4)} quarter-turns.
    public RotatedBoxWidget(int quarterTurns) {
        this.quarterTurns = Math.floorMod(quarterTurns, 4);
        children(host);
    }

    /// Creates a box rotated clockwise by {@code quarterTurns} quarter-turns.
    public static RotatedBoxWidget create(int quarterTurns) {
        return new RotatedBoxWidget(quarterTurns);
    }

    /// Replaces the single child subtree.
    public RotatedBoxWidget child(@Nullable WidgetSource child) {
        checkMutation();
        host.setChild(child == null ? null : child.materialize());
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Updates the clockwise quarter-turn count (normalized to {@code 0..3}).
    public RotatedBoxWidget quarterTurns(int quarterTurns) {
        checkMutation();
        int normalized = Math.floorMod(quarterTurns, 4);
        if (this.quarterTurns != normalized) {
            this.quarterTurns = normalized;
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
            host.markTransformDirty();
        }
        return this;
    }

    /// Returns the normalized clockwise quarter-turn count in {@code 0..3}.
    public int quarterTurns() {
        return quarterTurns;
    }

    @Override
    public IntrinsicKind childIntrinsicKind(IntrinsicKind kind) {
        if ((quarterTurns & 1) == 0) return kind;
        return switch (kind) {
            case MIN_INLINE -> IntrinsicKind.MIN_BLOCK;
            case MAX_INLINE -> IntrinsicKind.MAX_BLOCK;
            case MIN_BLOCK -> IntrinsicKind.MIN_INLINE;
            case MAX_BLOCK -> IntrinsicKind.MAX_INLINE;
        };
    }

    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return cx.intrinsic(host);
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        boolean odd = (quarterTurns & 1) != 0;
        BoxConstraints childConstraints = odd
                ? new BoxConstraints(constraints.minHeight(), constraints.maxHeight(),
                        constraints.minWidth(), constraints.maxWidth())
                : constraints;
        host.setChildConstraints(childConstraints);
        var childMetrics = cx.layout(host, childConstraints, false);
        cx.place(host, 0f, 0f);

        float cw = childMetrics.width();
        float ch = childMetrics.height();
        return switch (quarterTurns) {
            case 0 -> {
                host.setTransform(0f, 0f, 1f, 1f, 0f);
                yield LayoutMetrics.of(cw, ch);
            }
            case 1 -> {
                host.setTransform(ch, 0f, 1f, 1f, (float) (Math.PI * 0.5));
                yield LayoutMetrics.of(ch, cw);
            }
            case 2 -> {
                host.setTransform(cw, ch, 1f, 1f, (float) Math.PI);
                yield LayoutMetrics.of(cw, ch);
            }
            default -> {
                host.setTransform(0f, cw, 1f, 1f, (float) (-Math.PI * 0.5));
                yield LayoutMetrics.of(ch, cw);
            }
        };
    }
}
