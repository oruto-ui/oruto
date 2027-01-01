package org.glavo.oruto.core.internal;

import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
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

/// Frozen geometric decorators, from the outer layout transform to the innermost style transform.
@NotNullByDefault
public record ProjectedComposition(@Nullable ProjectedTransform layout, long layoutClipSlot, @Nullable Rect layoutClip,
                                   long clipSlot, @Nullable ClipShape clip,
                                   @Nullable ProjectedTransform transform, @Nullable ProjectedTransform style,
                                   @Nullable ProjectedComposition inner, boolean elevated) {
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
        return new ProjectedComposition(null, 0, null, slot, shape,
                transform == null ? null : ProjectedTransform.resolve(transform, reduced),
                style == null ? null : ProjectedTransform.resolve(style, reduced), null, false);
    }

    /// Captures the layout slots independently of the widget's explicit transform and clip.
    public static ProjectedComposition withLayout(@Nullable ProjectedComposition content, FlipLayoutTracker flip) {
        @Nullable var layout = flip.transform() == null ? null : ProjectedTransform.resolve(flip.transform(), false);
        long slot = flip.clip() == null ? 0 : flip.clipSlot();
        return new ProjectedComposition(layout, slot, slot == 0 ? null : flip.bounds(),
                content == null ? 0 : content.clipSlot(), content == null ? null : content.clip(),
                content == null ? null : content.transform(), content == null ? null : content.style(), null, false);
    }

    /// Keeps the arrival aperture inside its moving rectangle and outside the existing geometry.
    public static @Nullable ProjectedComposition withPresence(@Nullable ProjectedComposition content,
                                                              CompositionBinding binding, Rect bounds, boolean elevated) {
        @Nullable var motion = binding.transformTrack();
        @Nullable var clip = binding.clipTrack();
        if (motion == null && clip == null && !elevated) return content;
        @Nullable var outer = motion == null ? null : new ProjectedTransform(motion.slotId(), Affine.IDENTITY);
        return new ProjectedComposition(outer, clip == null ? 0 : clip.slotId(), clip == null ? null : bounds,
                0, null, null, null, content, elevated);
    }

    /// Combines independently timed style components around the resolved transform origin.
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
        Point origin = widget.presented(TRANSFORM_ORIGIN);
        float pivotX = bounds.x() + bounds.width() * origin.x();
        float pivotY = bounds.y() + bounds.height() * origin.y();
        return new MotionTransformTrack(widget.styleTransformSlot(), tx, ty, sx, sy, rotation, pivotX, pivotY);
    }

    /// UI-driven and static components coexist with independent motion on other axes.
    private static ScalarMotion channel(Widget widget, StyleKey<Float> key, long nowNanos) {
        @Nullable var motion = widget.offloadedMotion(key);
        if (motion == null) return new ScalarMotion.Constant(widget.presented(key));
        return motion.isActiveAt(nowNanos) ? motion : new ScalarMotion.Constant(motion.endpointValue());
    }
}
