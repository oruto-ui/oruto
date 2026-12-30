package org.glavo.oruto.spi.tests;

import java.util.List;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Geometry contract tests for {@link SurfaceRotation} across square and non-square panels.
@NotNullByDefault
final class SurfaceRotationGeometryTest {
    /// Verifies angle parsing and axis swapping.
    @Test void degreesAndAxes() {
        assertEquals(SurfaceRotation.DEGREES_0, SurfaceRotation.fromDegrees(0));
        assertEquals(SurfaceRotation.DEGREES_90, SurfaceRotation.fromDegrees(90));
        assertEquals(SurfaceRotation.DEGREES_180, SurfaceRotation.fromDegrees(180));
        assertEquals(SurfaceRotation.DEGREES_270, SurfaceRotation.fromDegrees(270));
        assertThrows(IllegalArgumentException.class, () -> SurfaceRotation.fromDegrees(45));
        assertFalse(SurfaceRotation.DEGREES_0.swapsAxes());
        assertTrue(SurfaceRotation.DEGREES_90.swapsAxes());
        assertFalse(SurfaceRotation.DEGREES_180.swapsAxes());
        assertTrue(SurfaceRotation.DEGREES_270.swapsAxes());
    }

    /// Verifies rectangle mapping and scanout dimensions on an asymmetric 800x1280 portrait panel.
    @Test void toScanoutRectAndDamage() {
        int w = 800;
        int h = 1280;
        var rect = new IntRect(10, 20, 100, 50);

        assertEquals(800, SurfaceRotation.DEGREES_0.scanoutWidth(w, h));
        assertEquals(1280, SurfaceRotation.DEGREES_0.scanoutHeight(w, h));
        assertEquals(rect, SurfaceRotation.DEGREES_0.toScanoutRect(rect, w, h));

        assertEquals(1280, SurfaceRotation.DEGREES_90.scanoutWidth(w, h));
        assertEquals(800, SurfaceRotation.DEGREES_90.scanoutHeight(w, h));
        assertEquals(new IntRect(1210, 10, 50, 100), SurfaceRotation.DEGREES_90.toScanoutRect(rect, w, h));

        assertEquals(800, SurfaceRotation.DEGREES_180.scanoutWidth(w, h));
        assertEquals(1280, SurfaceRotation.DEGREES_180.scanoutHeight(w, h));
        assertEquals(new IntRect(690, 1210, 100, 50), SurfaceRotation.DEGREES_180.toScanoutRect(rect, w, h));

        assertEquals(1280, SurfaceRotation.DEGREES_270.scanoutWidth(w, h));
        assertEquals(800, SurfaceRotation.DEGREES_270.scanoutHeight(w, h));
        assertEquals(new IntRect(20, 690, 50, 100), SurfaceRotation.DEGREES_270.toScanoutRect(rect, w, h));

        var damage = IntDamageRegion.of(List.of(rect, new IntRect(200, 300, 40, 80)));
        for (var rot : SurfaceRotation.values()) {
            assertNull(rot.toScanoutDamage(null, w, h));
            assertEquals(IntDamageRegion.EMPTY, rot.toScanoutDamage(IntDamageRegion.EMPTY, w, h));
            var mapped = rot.toScanoutDamage(damage, w, h);
            assertNotNull(mapped);
            assertEquals(damage.totalPixels(), mapped.totalPixels());
            var bounds = mapped.bounds();
            assertTrue(bounds.right() <= rot.scanoutWidth(w, h));
            assertTrue(bounds.bottom() <= rot.scanoutHeight(w, h));
        }

        assertEquals(IntRect.EMPTY, SurfaceRotation.DEGREES_90.toScanoutRect(IntRect.EMPTY, w, h));
        assertThrows(IllegalArgumentException.class,
                () -> SurfaceRotation.DEGREES_90.toScanoutRect(new IntRect(750, 0, 100, 10), w, h));
    }

    /// Verifies inverse input mapping matches pixel rotation for all four orientations.
    @Test void normalizedInputInverse() {
        float lw = 800f;
        float lh = 1280f;
        assertPoint(new Point(0f, 0f), SurfaceRotation.DEGREES_0.mapNormalizedInputToLogical(0f, 0f, lw, lh));
        assertPoint(new Point(800f, 1280f), SurfaceRotation.DEGREES_0.mapNormalizedInputToLogical(1f, 1f, lw, lh));

        // 90 deg clockwise places logical (0, 0) at physical top-right (nx=1, ny=0).
        assertPoint(new Point(0f, 0f), SurfaceRotation.DEGREES_90.mapNormalizedInputToLogical(1f, 0f, lw, lh));
        assertPoint(new Point(800f, 0f), SurfaceRotation.DEGREES_90.mapNormalizedInputToLogical(1f, 1f, lw, lh));
        assertPoint(new Point(0f, 1280f), SurfaceRotation.DEGREES_90.mapNormalizedInputToLogical(0f, 0f, lw, lh));

        // 180 deg places logical (0, 0) at physical bottom-right (nx=1, ny=1).
        assertPoint(new Point(0f, 0f), SurfaceRotation.DEGREES_180.mapNormalizedInputToLogical(1f, 1f, lw, lh));
        assertPoint(new Point(800f, 1280f), SurfaceRotation.DEGREES_180.mapNormalizedInputToLogical(0f, 0f, lw, lh));

        // 270 deg clockwise places logical (0, 0) at physical bottom-left (nx=0, ny=1).
        assertPoint(new Point(0f, 0f), SurfaceRotation.DEGREES_270.mapNormalizedInputToLogical(0f, 1f, lw, lh));
        assertPoint(new Point(800f, 0f), SurfaceRotation.DEGREES_270.mapNormalizedInputToLogical(0f, 0f, lw, lh));
        assertPoint(new Point(0f, 1280f), SurfaceRotation.DEGREES_270.mapNormalizedInputToLogical(1f, 1f, lw, lh));

        // Clamping outside [0, 1].
        assertPoint(new Point(0f, 0f), SurfaceRotation.DEGREES_0.mapNormalizedInputToLogical(-2f, -1f, lw, lh));
        assertPoint(new Point(800f, 1280f), SurfaceRotation.DEGREES_0.mapNormalizedInputToLogical(5f, 3f, lw, lh));
    }

    /// Verifies relative delta rotation and 4x90-degree identity round-trip.
    @Test void relativeDeltas() {
        assertPoint(new Point(3f, -7f), SurfaceRotation.DEGREES_0.rotateRelativeDelta(3f, -7f));
        assertPoint(new Point(-7f, -3f), SurfaceRotation.DEGREES_90.rotateRelativeDelta(3f, -7f));
        assertPoint(new Point(-3f, 7f), SurfaceRotation.DEGREES_180.rotateRelativeDelta(3f, -7f));
        assertPoint(new Point(7f, 3f), SurfaceRotation.DEGREES_270.rotateRelativeDelta(3f, -7f));

        var p = new Point(12.5f, -4.25f);
        for (int i = 0; i < 4; i++) {
            p = SurfaceRotation.DEGREES_90.rotateRelativeDelta(p.x(), p.y());
        }
        assertPoint(new Point(12.5f, -4.25f), p);
    }

    /// Compares two points within single-precision tolerance.
    private static void assertPoint(Point expected, Point actual) {
        assertEquals(expected.x(), actual.x(), 1e-4f);
        assertEquals(expected.y(), actual.y(), 1e-4f);
    }
}
