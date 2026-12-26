package cloud.oruto.scene3d.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.scene3d.*;
import cloud.oruto.scene3d.math.Mat4;
import cloud.oruto.scene3d.math.Vec3;
import cloud.oruto.scene3d.mesh.Mesh3d;
import cloud.oruto.spi.gpu.GpuCullMode;
import cloud.oruto.spi.gpu.GpuDepthState;
import cloud.oruto.spi.gpu.GpuTopology;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Pixel contracts for the software 3D backend.
@NotNullByDefault
class Software3dRasterizerTest {
    /// Maps a two-unit square to the entire target.
    private static final Camera3d CAMERA = new OrthographicCamera(new Vec3(0, 0, 3), Vec3.ZERO, Vec3.UNIT_Y, 1, 0.1f, 10);

    /// Creates two triangles with a shared diagonal crossing pixel centers.
    private static Mesh3d quad(boolean reverse) {
        var b = Mesh3d.builder(GpuTopology.TRIANGLES);
        b.vertex(new Vec3(-1, -1, 0), Vec3.UNIT_Z, 0, 0, Color.WHITE);
        b.vertex(new Vec3(1, -1, 0), Vec3.UNIT_Z, 1, 0, Color.WHITE);
        b.vertex(new Vec3(1, 1, 0), Vec3.UNIT_Z, 1, 1, Color.WHITE);
        b.vertex(new Vec3(-1, 1, 0), Vec3.UNIT_Z, 0, 1, Color.WHITE);
        if (reverse) b.quad(0, 3, 2, 1);
        else b.quad(0, 1, 2, 3);
        return b.build();
    }

    /// Uses two-sided unlit shading for exact color comparisons.
    private static Material3d material(Color color, boolean blend) {
        return Material3d.builder().lit(false).transparent(blend).baseColor(color).cullMode(GpuCullMode.NONE).build();
    }

    /// Renders a small orthographic frame.
    private static int[] frame(Color clear, Node3d... nodes) {
        var scene = new Scene3d(CAMERA, LightRig3d.STUDIO_DEFAULT, clear, List.of(nodes));
        return new Software3dRasterizer().render(scene, 8, 8);
    }

    /// Every pixel belongs to exactly one triangle in either orientation.
    @Test
    void sharedEdgeBlendsOnce() {
        var paint = material(Color.srgb(1, 0, 0, 0.5f), true);
        for (boolean reverse : new boolean[]{true, false}) {
            var node = Node3d.of("quad", quad(reverse), paint, Mat4.IDENTITY);
            for (int pixel : frame(Color.TRANSPARENT, node)) assertEquals(128, pixel & 255);
        }
    }

    /// Opaque output matches the analytic transfer, including channel saturation.
    @Test
    void opaqueTransfer() {
        var color = Color.linearSrgb(0.18f, 0.5f, 1.2f, 1);
        for (boolean blend : new boolean[]{false, true}) {
            var node = Node3d.of("opaque", quad(false), material(color, blend), Mat4.IDENTITY);
            for (int pixel : frame(Color.WHITE, node)) assertEquals(color.toPremultipliedRgba8(), pixel);
        }
    }

    /// Encoding premultiplied light directly would produce red greater than alpha.
    @Test
    void associatedOutput() {
        var red = Color.srgb(1, 0, 0, 0.5f);
        for (boolean blend : new boolean[]{false, true}) {
            var node = Node3d.of("red", quad(false), material(red, blend), Mat4.IDENTITY);
            for (int pixel : frame(Color.TRANSPARENT, node)) assertEquals(0x80000080, pixel);
        }
    }

    /// Destination bytes must be unassociated before the sRGB transfer.
    @Test
    void linearSourceOver() {
        var clear = Color.srgb8(0, 0, 255, 128);
        var node = Node3d.of("red", quad(false), material(Color.srgb(1, 0, 0, 0.5f), true), Mat4.IDENTITY);
        float remaining = 0.5f * (128 / 255f);
        float alpha = 0.5f + remaining;
        int expected = Color.linearSrgb(0.5f / alpha, 0, remaining / alpha, alpha).toPremultipliedRgba8();
        for (int pixel : frame(clear, node)) assertEquals(expected, pixel);
        for (int pixel : frame(Color.BLACK, node)) assertEquals(0xbc0000ff, pixel);
    }

    /// A projected subpixel line covers a pixel once and honors the material's alpha test.
    @Test
    void shortLines() {
        var b = Mesh3d.builder(GpuTopology.LINES);
        var color = Color.srgb(1, 0, 0, 0.5f);
        b.vertex(new Vec3(0.01f, 0, 0), Vec3.UNIT_Z, 0, 0, color);
        b.vertex(new Vec3(0.02f, 0, 0), Vec3.UNIT_Z, 0, 0, color);
        b.line(0, 1);
        var node = Node3d.of("line", b.build(), material(Color.WHITE, true), Mat4.IDENTITY);
        assertEquals(0x80000080, frame(Color.TRANSPARENT, node)[36]);
        var cutout = Material3d.builder().lit(false).alphaCutoff(0.6f).build();
        assertEquals(0, frame(Color.TRANSPARENT, node.withMaterial(cutout))[36]);
    }

    /// Closer translucent nodes draw last. Identical depths keep submission order.
    @Test
    void transparentOrder() {
        var mesh = quad(false);
        var red = Node3d.of("red", mesh, material(Color.srgb(1, 0, 0, 0.5f), true), Mat4.IDENTITY);
        var blue = Node3d.of("blue", mesh, material(Color.srgb(0, 0, 1, 0.5f), true), Mat4.IDENTITY);
        var expected = frame(Color.TRANSPARENT, red, blue);
        var near = blue.withTransform(Mat4.translation(0, 0, 0.25f));
        assertArrayEquals(expected, frame(Color.TRANSPARENT, near, red));
        assertArrayEquals(expected, frame(Color.TRANSPARENT, red, near));
        assertNotEquals(expected[0], frame(Color.TRANSPARENT, blue, red)[0]);
    }

    /// A box with no corners inside can cover the entire viewport.
    @Test
    void conservativeClipping() {
        var solid = material(Color.WHITE, false);
        var mesh = quad(false);
        var wide = Node3d.of("wide", mesh, solid, Mat4.scale(-3, 3, 1));
        var part = wide.withTransform(Mat4.translation(1.5f, 0, 0));
        var hidden = wide.withTransform(Mat4.translation(4, 0, 0));
        var behind = wide.withTransform(Mat4.translation(0, 0, 4));
        var distant = wide.withTransform(Mat4.translation(0, 0, -12));
        assertArrayEquals(new int[64], frame(Color.TRANSPARENT, hidden, behind, distant));
        for (int pixel : frame(Color.TRANSPARENT, wide)) assertEquals(0xffffffff, pixel);
        var pixels = frame(Color.TRANSPARENT, part);
        for (int i = 0; i < pixels.length; i++) assertEquals(i % 8 < 6 ? 0 : 0xffffffff, pixels[i]);
    }

    /// Equal depths and custom depth operations preserve submission order.
    @Test
    void opaqueOrder() {
        var mesh = quad(false);
        var red = Node3d.of("red", mesh, material(Color.srgb(1, 0, 0), false), Mat4.IDENTITY);
        var blue = Node3d.of("blue", mesh, material(Color.srgb(0, 0, 1), false), Mat4.IDENTITY);
        assertEquals(0xff0000ff, frame(Color.BLACK, red, blue)[0]);
        assertEquals(0x0000ffff, frame(Color.BLACK, blue, red)[0]);
        var near = red.withTransform(Mat4.translation(0, 0, 0.5f));
        assertArrayEquals(frame(Color.BLACK, near), frame(Color.BLACK, blue, near));
        var overlay = Material3d.builder().lit(false).cullMode(GpuCullMode.NONE)
                .depthState(GpuDepthState.DISABLED).build();
        var white = blue.withMaterial(overlay);
        assertEquals(0xffffffff, frame(Color.BLACK, near, white)[0]);
        assertEquals(0xff0000ff, frame(Color.BLACK, blue, white, near)[0]);
    }

    /// Reusing a scene must still use the new aspect and the current frame's clear color.
    @Test
    void preparationLifetime() {
        var renderer = new Software3dRasterizer();
        var node = Node3d.of("quad", quad(false), material(Color.WHITE, false), Mat4.IDENTITY);
        var scene = new Scene3d(CAMERA, LightRig3d.STUDIO_DEFAULT, Color.BLACK, List.of(node));
        int[] square = renderer.render(scene, 8, 8);
        int[] wide = renderer.render(scene, 16, 8);
        assertEquals(0x000000ff, wide[0]);
        assertEquals(0xffffffff, wide[5]);
        assertArrayEquals(wide, renderer.render(scene, 16, 8));
        var empty = new Scene3d(CAMERA, LightRig3d.STUDIO_DEFAULT, Color.TRANSPARENT, List.of());
        assertArrayEquals(new int[128], renderer.render(empty, 16, 8));
        assertArrayEquals(square, renderer.render(scene, 8, 8));
    }
}
