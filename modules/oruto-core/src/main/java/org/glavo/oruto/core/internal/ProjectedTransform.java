package org.glavo.oruto.core.internal;

import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.scene.composition.CompositionTrack;
import org.glavo.oruto.scene.composition.CompositionTrackTable;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.composition.MotionTransformTrack;
import org.jetbrains.annotations.NotNullByDefault;

/// Geometry shared by the scene and input projections, independent of the retained subtree.
@NotNullByDefault
public record ProjectedTransform(long slot, Affine matrix) {
    /// Static transforms retain their baked endpoint even when the scene has no active slots.
    public static ProjectedTransform resolve(CompositionTrack track, boolean reduced) {
        if (reduced || track instanceof MotionTransformTrack m && m.isConstant()) {
            var pose = EvaluatedPose.sampleEndpoints(new CompositionTrackTable.Builder().add(track).build());
            return new ProjectedTransform(0, new Affine(pose.m00(0), pose.m01(0), pose.m02(0),
                    pose.m10(0), pose.m11(0), pose.m12(0)));
        }
        return new ProjectedTransform(track.slotId(), Affine.IDENTITY);
    }
}
