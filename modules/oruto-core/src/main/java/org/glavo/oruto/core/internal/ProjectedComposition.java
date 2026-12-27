package org.glavo.oruto.core.internal;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.ClipShape;
import org.glavo.oruto.scene.RectClip;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.scene.tree.ClipNode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.core.style.StyleKey.*;

/// Frozen geometric decorators, ordered from the outer aperture to the innermost style transform.
@NotNullByDefault
public record ProjectedComposition(long clipSlot, @Nullable ClipShape clip,
                                   @Nullable ProjectedTransform transform, @Nullable ProjectedTransform style) {
    /// Resolves the exact same static geometry and dynamic slots for scene and input.
    public static @Nullable ProjectedComposition resolve(Rect bounds, @Nullable CompositionBinding binding,
                                                        @Nullable MotionTransformTrack style, boolean reduced) {
        @Nullable var transform = binding == null ? null : binding.transformTrack();
        @Nullable var clip = binding == null ? null : (MotionClipTrack) binding.clipTrack();
        if (transform == null && clip == null && style == null) return null;
        long slot = 0;
        @Nullable ClipShape shape = null;
        if (clip != null) {
            if (reduced || clip.isConstant()) {
                var pose = EvaluatedPose.sampleEndpoints(new CompositionTrackTable.Builder().add(clip).build());
                shape = ClipNode.sampledClip(pose, 0);
            } else {
                shape = new RectClip(bounds);
                slot = clip.slotId();
            }
        }
        return new ProjectedComposition(slot, shape,
                transform == null ? null : ProjectedTransform.resolve(transform, reduced),
                style == null ? null : ProjectedTransform.resolve(style, reduced));
    }

    /// Combines independently timed style components around the snapped center.
    public static @Nullable MotionTransformTrack styleTrack(Widget widget, Rect bounds, long nowNanos) {
        if (!widget.hasTransformStyle()) return null;
        var tx = channel(widget, TRANSLATE_X, nowNanos);
        var ty = channel(widget, TRANSLATE_Y, nowNanos);
        var sx = channel(widget, SCALE_X, nowNanos);
        var sy = channel(widget, SCALE_Y, nowNanos);
        var rotation = channel(widget, ROTATION, nowNanos);
        if (tx.isConstant() && ty.isConstant() && sx.isConstant() && sy.isConstant() && rotation.isConstant()
                && tx.endpointValue() == 0 && ty.endpointValue() == 0 && sx.endpointValue() == 1
                && sy.endpointValue() == 1 && rotation.endpointValue() == 0) return null;
        return new MotionTransformTrack(widget.styleTransformSlot(), tx, ty, sx, sy, rotation,
                bounds.centerX(), bounds.centerY());
    }

    /// UI-driven and static components coexist with independent motion on other axes.
    private static ScalarMotion channel(Widget widget, StyleKey<Float> key, long nowNanos) {
        @Nullable var motion = widget.offloadedMotion(key);
        if (motion == null) return new ScalarMotion.Constant(widget.presented(key));
        return motion.isActiveAt(nowNanos) ? motion : new ScalarMotion.Constant(motion.endpointValue());
    }
}
