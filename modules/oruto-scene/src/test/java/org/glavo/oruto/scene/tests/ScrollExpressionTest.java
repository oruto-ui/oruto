package org.glavo.oruto.scene.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.scene.composition.CompositionTrackTable;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.composition.ScrollExpression;
import org.glavo.oruto.scene.composition.ScrollOpacityTrack;
import org.glavo.oruto.scene.composition.ScrollSourceField;
import org.glavo.oruto.scene.composition.ScrollStateLookup;
import org.glavo.oruto.scene.composition.ScrollTransformTrack;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.ScrollNode;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/// Tests bounded zero-allocation {@link ScrollExpression} evaluation and {@link EvaluatedPose#sample(Scene, long)}.
@NotNullByDefault
final class ScrollExpressionTest {
    /// Evaluates arithmetic, clamp, abs, remap, smoothstep, lerp, and missing scroll nodes.
    @Test void operatorsAndMissingNodes() {
        ScrollStateLookup lookup = (id, field) -> id == 10L
                && (field == ScrollSourceField.OFFSET_Y || field == ScrollSourceField.PROGRESS_Y) ? 100f : 0f;
        assertEquals(100f, ScrollExpression.scrollOffsetY(10L).evaluate(lookup), 1e-4f);
        assertEquals(0f, ScrollExpression.scrollOffsetY(999L).evaluate(lookup), 1e-4f);
        assertEquals(0.5f, ScrollExpression.scrollProgressY(10L, 200f).evaluate(lookup), 1e-4f);
        assertEquals(0.5f, ScrollExpression.scrollOffsetY(10L).remap(0f, 200f, 1f, 0f).evaluate(lookup), 1e-4f);
        assertEquals(0.5f, ScrollExpression.scrollOffsetY(10L).smoothstep(0f, 200f).evaluate(lookup), 1e-4f);
        assertEquals(50f, ScrollExpression.scrollProgressY(10L, 200f).lerp(0f, 100f).evaluate(lookup), 1e-4f);
        assertEquals(50f, ScrollExpression.constant(-50f).abs().evaluate(lookup), 1e-4f);
        assertEquals(10f, ScrollExpression.constant(25f).clamp(0f, 10f).evaluate(lookup), 1e-4f);
        assertEquals(90f, ScrollExpression.scrollOffsetY(10L).subtract(ScrollExpression.constant(10f)).evaluate(lookup), 1e-4f);
        assertEquals(110f, ScrollExpression.scrollOffsetY(10L).add(10f).evaluate(lookup), 1e-4f);
    }

    /// Rejects non-finite constants and expression trees exceeding MAX_DEPTH.
    @Test void validatesBoundsAndDepth() {
        assertThrows(IllegalArgumentException.class, () -> ScrollExpression.constant(Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> ScrollExpression.constant(Float.POSITIVE_INFINITY));
        ScrollExpression expr = ScrollExpression.constant(1f);
        for (int i = 1; i < ScrollExpression.MAX_DEPTH; i++) {
            expr = expr.add(1f);
        }
        final ScrollExpression atLimit = expr;
        assertEquals(ScrollExpression.MAX_DEPTH, atLimit.depth());
        assertThrows(IllegalArgumentException.class, () -> atLimit.add(1f));
    }

    /// Scroll-driven transform and opacity tracks evaluate against ScrollNode offsets with zero active animations.
    @Test void evaluatedPoseSamplesScrollNodesWithoutIdleActivity() {
        var tx = ScrollTransformTrack.parallaxY(1L, 42L, -0.5f, -200f, 0f);
        var op = new ScrollOpacityTrack(2L, ScrollExpression.scrollOffsetY(42L).remap(0f, 200f, 1f, 0f));
        var tracks = new CompositionTrackTable.Builder().add(tx).add(op).build();
        assertTrue(tracks.hasScrollTracks());

        var scene1 = Scene.of(1L, new Size(200f, 200f), 1f, Color.WHITE,
                new ScrollNode(42L, new Rect(0f, 0f, 200f, 200f), 0d, 100d, new GroupNode(1L, List.of())),
                tracks);
        var p1 = EvaluatedPose.sample(scene1, 0L);
        assertFalse(p1.hasActiveAnimations(), "Scroll-driven tracks must not spin the frame pump");
        int iTx = p1.indexOf(1L);
        int iOp = p1.indexOf(2L);
        assertEquals(-50f, p1.m12(iTx), 1e-3f);
        assertEquals(0.5f, p1.opacity(iOp), 1e-3f);

        var scene2 = Scene.of(2L, new Size(200f, 200f), 1f, Color.WHITE,
                new ScrollNode(42L, new Rect(0f, 0f, 200f, 200f), 0d, 200d, new GroupNode(1L, List.of())),
                tracks);
        var p2 = EvaluatedPose.sample(scene2, 16_000_000L);
        assertEquals(-100f, p2.m12(iTx), 1e-3f);
        assertEquals(0f, p2.opacity(iOp), 1e-3f);
    }
}
