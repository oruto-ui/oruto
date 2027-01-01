package org.glavo.oruto.tui.tests;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.composition.CompositionTrackTable;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.composition.MotionOpacityTrack;
import org.glavo.oruto.scene.composition.MotionTransformTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.TransformNode;
import org.glavo.oruto.tui.CellBuffer;
import org.glavo.oruto.tui.TUISceneRenderer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link TUISceneRenderer} honors {@link EvaluatedPose} transform and opacity overrides.
final class TUIPoseTest {
    @Test void evaluatedPoseTransformsAndOpacityAffectRenderedCells() {
        var dl = DisplayList.record(c ->
                c.fillRect(new Rect(0f, 0f, 16f, 16f), Brush.solid(Color.srgb8(255, 0, 0, 255))));
        var leaf = new DisplayListNode(1L, Point.ZERO, dl);
        var layer = new LayerNode(2L, LayerSpec.opacity(1f), leaf, 100L);
        var transform = new TransformNode(3L, Affine.IDENTITY, layer, 200L);
        var scene = Scene.of(4L, new Size(160f, 80f), 1f, Color.srgb8(0, 0, 0, 255),
                transform, CompositionTrackTable.EMPTY);

        var renderer = new TUISceneRenderer();
        var buffer = new CellBuffer(20, 6);

        // Baseline: red block at origin.
        renderer.render(scene, null, buffer);
        assertEquals(0xFF0000, buffer.bgRGB(0, 0));

        // Zero-opacity pose hides the block.
        var hiddenBuilder = new CompositionTrackTable.Builder();
        hiddenBuilder.add(new MotionOpacityTrack(100L, new ScalarMotion.Constant(0f)));
        var hiddenPose = EvaluatedPose.sample(hiddenBuilder.build(), 0L);
        renderer.render(scene, hiddenPose, buffer);
        assertEquals(0x000000, buffer.bgRGB(0, 0));

        // Translated pose shifts the red block horizontally.
        var movedBuilder = new CompositionTrackTable.Builder();
        movedBuilder.add(MotionTransformTrack.identity(200L, 0f, 0f)
                .withTranslateX(new ScalarMotion.Constant(32f)));
        var movedPose = EvaluatedPose.sample(movedBuilder.build(), 0L);
        renderer.render(scene, movedPose, buffer);
        assertEquals(0x000000, buffer.bgRGB(0, 0));
        assertEquals(0xFF0000, buffer.bgRGB(4, 0));
    }
}
