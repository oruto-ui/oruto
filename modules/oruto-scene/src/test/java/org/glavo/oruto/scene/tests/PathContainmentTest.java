package org.glavo.oruto.scene.tests;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.PathClip;
import org.glavo.oruto.scene.PathGeometry;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies pure-Java point-in-fill containment for {@link PathGeometry} and {@link PathClip}.
@NotNullByDefault
class PathContainmentTest {
    @Test
    void emptyAndRectContainment() {
        assertFalse(PathGeometry.contains(Path.EMPTY, 0f, 0f, FillRule.NON_ZERO));
        assertFalse(PathGeometry.contains(Path.EMPTY, Float.NaN, 0f, FillRule.EVEN_ODD));

        Path rect = Path.builder().addRect(new Rect(10f, 20f, 100f, 50f)).build();
        for (var rule : FillRule.values()) {
            var clip = new PathClip(rect, rule);
            assertTrue(clip.contains(60f, 45f));
            assertTrue(clip.contains(10f, 20f));
            assertFalse(clip.contains(9.5f, 45f));
            assertFalse(clip.contains(110.5f, 45f));
            assertFalse(clip.contains(60f, 19.5f));
            assertFalse(clip.contains(60f, 70.5f));
        }
    }

    @Test
    void circleCubicBeziersExcludeBoundingCorners() {
        Path circle = Path.builder().addCircle(50f, 50f, 50f).build();
        var clip = new PathClip(circle, FillRule.NON_ZERO);
        assertTrue(clip.contains(50f, 50f));
        assertTrue(clip.contains(50f, 3f));
        assertTrue(clip.contains(97f, 50f));
        // Point at 0.95r along 45-degree diagonal is inside; 1.05r and corners are outside.
        float diag = (float) (Math.sqrt(0.5) * 50.0);
        assertTrue(clip.contains(50f + diag * 0.95f, 50f + diag * 0.95f));
        assertFalse(clip.contains(50f + diag * 1.05f, 50f + diag * 1.05f));
        assertFalse(clip.contains(4f, 4f));
        assertFalse(clip.contains(96f, 4f));
        assertFalse(clip.contains(4f, 96f));
        assertFalse(clip.contains(96f, 96f));
    }

    @Test
    void concaveStarExcludesNotches() {
        var b = Path.builder();
        float cx = 50f, cy = 50f, outer = 50f, inner = 20f;
        for (int i = 0; i < 10; i++) {
            double angle = -Math.PI * 0.5 + i * Math.PI / 5.0;
            float r = (i & 1) == 0 ? outer : inner;
            float px = cx + (float) (Math.cos(angle) * r);
            float py = cy + (float) (Math.sin(angle) * r);
            if (i == 0) b.moveTo(px, py);
            else b.lineTo(px, py);
        }
        b.closePath();
        Path star = b.build();

        assertTrue(PathGeometry.contains(star, 50f, 50f, FillRule.NON_ZERO));
        assertTrue(PathGeometry.contains(star, 50f, 6f, FillRule.NON_ZERO));
        // Midpoint along the first inner notch ray (r = 32 > inner 20) sits outside the star.
        double notchAngle = -Math.PI * 0.5 + Math.PI / 5.0;
        float nx = cx + (float) (Math.cos(notchAngle) * 32.0);
        float ny = cy + (float) (Math.sin(notchAngle) * 32.0);
        assertFalse(PathGeometry.contains(star, nx, ny, FillRule.NON_ZERO));
        assertFalse(PathGeometry.contains(star, nx, ny, FillRule.EVEN_ODD));
    }

    @Test
    void selfIntersectingPentagramDiffersByFillRule() {
        var b = Path.builder();
        float cx = 50f, cy = 50f, r = 45f;
        for (int i = 0; i < 5; i++) {
            double angle = -Math.PI * 0.5 + (i * 2) * (Math.PI * 2.0 / 5.0);
            float px = cx + (float) (Math.cos(angle) * r);
            float py = cy + (float) (Math.sin(angle) * r);
            if (i == 0) b.moveTo(px, py);
            else b.lineTo(px, py);
        }
        b.closePath();
        Path pentagram = b.build();

        // Center pentagon has winding number 2: filled under NON_ZERO, hollow under EVEN_ODD.
        assertTrue(PathGeometry.contains(pentagram, 50f, 50f, FillRule.NON_ZERO));
        assertFalse(PathGeometry.contains(pentagram, 50f, 50f, FillRule.EVEN_ODD));
        // Outer tip has winding number 1: filled under both rules.
        assertTrue(PathGeometry.contains(pentagram, 50f, 12f, FillRule.NON_ZERO));
        assertTrue(PathGeometry.contains(pentagram, 50f, 12f, FillRule.EVEN_ODD));
    }

    @Test
    void nestedRectanglesRespectWindingAndEvenOddHoles() {
        var opposite = Path.builder();
        // Outer CW
        opposite.addRect(new Rect(0f, 0f, 100f, 100f));
        // Inner CCW
        opposite.moveTo(30f, 30f);
        opposite.lineTo(30f, 70f);
        opposite.lineTo(70f, 70f);
        opposite.lineTo(70f, 30f);
        opposite.closePath();
        Path holeOpposite = opposite.build();

        assertTrue(PathGeometry.contains(holeOpposite, 15f, 50f, FillRule.NON_ZERO));
        assertFalse(PathGeometry.contains(holeOpposite, 50f, 50f, FillRule.NON_ZERO));
        assertFalse(PathGeometry.contains(holeOpposite, 50f, 50f, FillRule.EVEN_ODD));

        var sameWinding = Path.builder();
        sameWinding.addRect(new Rect(0f, 0f, 100f, 100f));
        sameWinding.addRect(new Rect(30f, 30f, 40f, 40f));
        Path holeSame = sameWinding.build();

        assertTrue(PathGeometry.contains(holeSame, 50f, 50f, FillRule.NON_ZERO));
        assertFalse(PathGeometry.contains(holeSame, 50f, 50f, FillRule.EVEN_ODD));
    }
}
