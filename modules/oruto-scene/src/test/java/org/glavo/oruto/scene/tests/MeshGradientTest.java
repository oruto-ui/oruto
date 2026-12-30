package org.glavo.oruto.scene.tests;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.MeshGradient;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link MeshGradient} validation, corner positions, and OKLab interpolation.
@NotNullByDefault
final class MeshGradientTest {
    /// Rejects invalid grid sizes, mismatched lists, and out-of-range parameters.
    @Test void validatesParameters() {
        var red = Color.srgb(1f, 0f, 0f);
        var green = Color.srgb(0f, 1f, 0f);
        var blue = Color.srgb(0f, 0f, 1f);
        assertThrows(IllegalArgumentException.class, () -> MeshGradient.uniform(1, 2, List.of(red, blue)));
        assertThrows(IllegalArgumentException.class, () -> MeshGradient.uniform(2, 2, List.of(red)));
        var valid = MeshGradient.uniform(2, 2, List.of(red, green, blue, Color.WHITE));
        assertThrows(IllegalArgumentException.class, () -> valid.withSubdivisions(0));
        assertThrows(IllegalArgumentException.class, () -> valid.withOpacity(1.5f));
        assertThrows(IllegalArgumentException.class, () -> MeshGradient.of(2, 2,
                List.of(new Point(Float.NaN, 0), new Point(1, 0), new Point(0, 1), new Point(1, 1)),
                List.of(red, green, blue, Color.WHITE)));
    }

    /// Corner vertices match destination corners and interior OKLab midpoint avoids muddy gray.
    @Test void tessellatesCornersAndOklabMidpoint() {
        var blue = Color.srgb(0f, 0f, 1f);
        var yellow = Color.srgb(1f, 1f, 0f);
        var grad = MeshGradient.uniform(2, 2, List.of(blue, yellow, blue, yellow))
                .withSubdivisions(2)
                .withInterpolation(GradientInterpolation.OKLAB);
        var mesh = grad.tessellate(new Rect(10, 20, 100, 50));

        assertEquals(9, mesh.vertexCount());
        assertEquals(8, mesh.triangleCount());
        assertEquals(10f, mesh.x(0), 1e-4f);
        assertEquals(20f, mesh.y(0), 1e-4f);
        assertEquals(110f, mesh.x(2), 1e-4f);
        assertEquals(20f, mesh.y(2), 1e-4f);
        assertEquals(10f, mesh.x(6), 1e-4f);
        assertEquals(70f, mesh.y(6), 1e-4f);
        assertEquals(110f, mesh.x(8), 1e-4f);
        assertEquals(70f, mesh.y(8), 1e-4f);

        // Top-left corner is blue (R=0, G=0, B=255 in low-byte-R packing).
        int tl = mesh.rgba8(0);
        assertEquals(0, tl & 0xFF, 1);
        assertEquals(0, (tl >>> 8) & 0xFF, 1);
        assertEquals(255, (tl >>> 16) & 0xFF, 1);

        // Center vertex (index 4) should match OKLab midpoint between blue and yellow.
        Color expectedMid = blue.lerpOklab(yellow, 0.5f).toSRGB();
        int mid = mesh.rgba8(4);
        assertEquals(Math.round(expectedMid.c0() * 255f), mid & 0xFF, 2);
        assertEquals(Math.round(expectedMid.c1() * 255f), (mid >>> 8) & 0xFF, 2);
        assertEquals(Math.round(expectedMid.c2() * 255f), (mid >>> 16) & 0xFF, 2);
    }
}
