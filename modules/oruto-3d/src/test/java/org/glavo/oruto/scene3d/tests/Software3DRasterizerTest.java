package org.glavo.oruto.scene3d.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.*;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.Primitives3D;
import org.glavo.oruto.spi.gpu.GPUCullMode;
import org.glavo.oruto.spi.gpu.GPUDepthState;
import org.glavo.oruto.spi.gpu.GPUFilterMode;
import org.glavo.oruto.spi.gpu.GPUTopology;
import java.lang.foreign.Arena;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Pixel contracts for the software 3D backend.
@NotNullByDefault
class Software3DRasterizerTest {
    /// Maps a two-unit square to the entire target.
    private static final Camera3D CAMERA = new OrthographicCamera(new Vec3(0, 0, 3), Vec3.ZERO, Vec3.UNIT_Y, 1, 0.1f, 10);

    /// Creates two triangles with a shared diagonal crossing pixel centers.
    private static Mesh3D quad(boolean reverse) {
        var b = Mesh3D.builder(GPUTopology.TRIANGLES);
        b.vertex(new Vec3(-1, -1, 0), Vec3.UNIT_Z, 0, 0, Color.WHITE);
        b.vertex(new Vec3(1, -1, 0), Vec3.UNIT_Z, 1, 0, Color.WHITE);
        b.vertex(new Vec3(1, 1, 0), Vec3.UNIT_Z, 1, 1, Color.WHITE);
        b.vertex(new Vec3(-1, 1, 0), Vec3.UNIT_Z, 0, 1, Color.WHITE);
        if (reverse) b.quad(0, 3, 2, 1);
        else b.quad(0, 1, 2, 3);
        return b.build();
    }

    /// Uses two-sided unlit shading for exact color comparisons.
    private static Material3D material(Color color, boolean blend) {
        return Material3D.builder().lit(false).transparent(blend).baseColor(color).cullMode(GPUCullMode.NONE).build();
    }

    /// Software fallback preserves premultiplied RGBA byte order and leaves the GPU producer available.
    @Test void viewportFallbackUsesPortableRGBARows() {
        var clear = Color.srgb(1, 0.5f, 0, 0.75f);
        var viewport = Viewport3DWidget.of(new Scene3D(CAMERA, LightRig3D.STUDIO_DEFAULT, clear, List.of()));
        try (var channel = viewport.surfaceChannel()) {
            long revision = viewport.ensureSurfaceReady(3, 2);
            var pixels = Objects.requireNonNull(channel.pixelFrame());
            assertEquals(revision, pixels.revision());
            assertNotNull(channel.frame3D());
            assertSame(pixels, channel.pixelFrame());
            assertTrue(pixels.pixels().isReadOnly());
            assertFalse(pixels.pixels().isNative());
            assertEquals(12, pixels.strideBytes());
            var rgba = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
            int expected = frame(clear)[0];
            for (int i = 0; i < 6; i++) assertEquals(expected, pixels.pixels().getAtIndex(rgba, i));
        }
    }

    /// Renders a small orthographic frame.
    private static int[] frame(Color clear, Node3D... nodes) {
        var scene = new Scene3D(CAMERA, LightRig3D.STUDIO_DEFAULT, clear, List.of(nodes));
        return new Software3DRasterizer().render(scene, 8, 8);
    }

    /// Every pixel belongs to exactly one triangle in either orientation.
    @Test
    void sharedEdgeBlendsOnce() {
        var paint = material(Color.srgb(1, 0, 0, 0.5f), true);
        for (boolean reverse : new boolean[]{true, false}) {
            var node = Node3D.of("quad", quad(reverse), paint, Mat4.IDENTITY);
            for (int pixel : frame(Color.TRANSPARENT, node)) assertEquals(128, pixel & 255);
        }
    }

    /// Bilinear taps straddle the repeat seam at integral UVs, including a one-texel axis.
    @Test
    void textureRepeatSeam() {
        byte @Unmodifiable [] samples = {20, 0, 0, -1, 60, 0, 0, -1, 100, 0, 0, -1};
        for (boolean horizontal : new boolean[]{true, false}) {
            var texture = Texture3D.ofRGBA8(horizontal ? 3 : 1, horizontal ? 1 : 3, samples, GPUFilterMode.LINEAR);
            var paint = Material3D.DEFAULT_UNLIT.toBuilder().albedoTexture(texture).build();
            for (int k = -8; k <= 8; k++) {
                float uv = k * 0.25f;
                var b = Mesh3D.builder(GPUTopology.TRIANGLES);
                b.vertex(new Vec3(-1, -1, 0), Vec3.UNIT_Z, uv, uv, Color.WHITE);
                b.vertex(new Vec3(1, -1, 0), Vec3.UNIT_Z, uv, uv, Color.WHITE);
                b.vertex(new Vec3(1, 1, 0), Vec3.UNIT_Z, uv, uv, Color.WHITE);
                b.vertex(new Vec3(-1, 1, 0), Vec3.UNIT_Z, uv, uv, Color.WHITE);
                var node = Node3D.of("seam", b.quad(0, 1, 2, 3).build(), paint, Mat4.IDENTITY);
                int expected = switch (k & 3) {
                    case 1 -> 30;
                    case 3 -> 90;
                    default -> 60;
                };
                for (int pixel : frame(Color.BLACK, node)) assertEquals(expected, pixel >>> 24);
            }
        }
    }

    /// Opaque output matches the analytic transfer, including channel saturation.
    @Test
    void opaqueTransfer() {
        var color = Color.linearSRGB(0.18f, 0.5f, 1.2f, 1);
        for (boolean blend : new boolean[]{false, true}) {
            var node = Node3D.of("opaque", quad(false), material(color, blend), Mat4.IDENTITY);
            for (int pixel : frame(Color.WHITE, node)) assertEquals(color.toPremultipliedRGBA8(), pixel);
        }
    }

    /// Encoding premultiplied light directly would produce red greater than alpha.
    @Test
    void associatedOutput() {
        var red = Color.srgb(1, 0, 0, 0.5f);
        for (boolean blend : new boolean[]{false, true}) {
            var node = Node3D.of("red", quad(false), material(red, blend), Mat4.IDENTITY);
            for (int pixel : frame(Color.TRANSPARENT, node)) assertEquals(0x80000080, pixel);
        }
    }

    /// Destination bytes must be unassociated before the sRGB transfer.
    @Test
    void linearSourceOver() {
        var clear = Color.srgb8(0, 0, 255, 128);
        var node = Node3D.of("red", quad(false), material(Color.srgb(1, 0, 0, 0.5f), true), Mat4.IDENTITY);
        float remaining = 0.5f * (128 / 255f);
        float alpha = 0.5f + remaining;
        int expected = Color.linearSRGB(0.5f / alpha, 0, remaining / alpha, alpha).toPremultipliedRGBA8();
        for (int pixel : frame(clear, node)) assertEquals(expected, pixel);
        for (int pixel : frame(Color.BLACK, node)) assertEquals(0xbc0000ff, pixel);
    }

    /// A projected subpixel line covers a pixel once and honors the material's alpha test.
    @Test
    void shortLines() {
        var b = Mesh3D.builder(GPUTopology.LINES);
        var color = Color.srgb(1, 0, 0, 0.5f);
        b.vertex(new Vec3(0.01f, 0, 0), Vec3.UNIT_Z, 0, 0, color);
        b.vertex(new Vec3(0.02f, 0, 0), Vec3.UNIT_Z, 0, 0, color);
        b.line(0, 1);
        var node = Node3D.of("line", b.build(), material(Color.WHITE, true), Mat4.IDENTITY);
        assertEquals(0x80000080, frame(Color.TRANSPARENT, node)[36]);
        var cutout = Material3D.builder().lit(false).alphaCutoff(0.6f).build();
        assertEquals(0, frame(Color.TRANSPARENT, node.withMaterial(cutout))[36]);
    }

    /// Closer translucent nodes draw last. Identical depths keep submission order.
    @Test
    void transparentOrder() {
        var mesh = quad(false);
        var red = Node3D.of("red", mesh, material(Color.srgb(1, 0, 0, 0.5f), true), Mat4.IDENTITY);
        var blue = Node3D.of("blue", mesh, material(Color.srgb(0, 0, 1, 0.5f), true), Mat4.IDENTITY);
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
        var wide = Node3D.of("wide", mesh, solid, Mat4.scale(-3, 3, 1));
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
        var red = Node3D.of("red", mesh, material(Color.srgb(1, 0, 0), false), Mat4.IDENTITY);
        var blue = Node3D.of("blue", mesh, material(Color.srgb(0, 0, 1), false), Mat4.IDENTITY);
        assertEquals(0xff0000ff, frame(Color.BLACK, red, blue)[0]);
        assertEquals(0x0000ffff, frame(Color.BLACK, blue, red)[0]);
        var near = red.withTransform(Mat4.translation(0, 0, 0.5f));
        assertArrayEquals(frame(Color.BLACK, near), frame(Color.BLACK, blue, near));
        var overlay = Material3D.builder().lit(false).cullMode(GPUCullMode.NONE)
                .depthState(GPUDepthState.DISABLED).build();
        var white = blue.withMaterial(overlay);
        assertEquals(0xffffffff, frame(Color.BLACK, near, white)[0]);
        assertEquals(0xff0000ff, frame(Color.BLACK, blue, white, near)[0]);
    }

    /// Reusing a scene must still use the new aspect and the current frame's clear color.
    @Test
    void preparationLifetime() {
        var renderer = new Software3DRasterizer();
        var node = Node3D.of("quad", quad(false), material(Color.WHITE, false), Mat4.IDENTITY);
        var scene = new Scene3D(CAMERA, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of(node));
        int[] square = renderer.render(scene, 8, 8);
        int[] wide = renderer.render(scene, 16, 8);
        assertEquals(0x000000ff, wide[0]);
        assertEquals(0xffffffff, wide[5]);
        assertArrayEquals(wide, renderer.render(scene, 16, 8));
        var empty = new Scene3D(CAMERA, LightRig3D.STUDIO_DEFAULT, Color.TRANSPARENT, List.of());
        assertArrayEquals(new int[128], renderer.render(empty, 16, 8));
        assertArrayEquals(square, renderer.render(scene, 8, 8));
    }

    /// New snapshots can change the camera and the rig independently at a fixed aspect.
    @Test
    void cameraAndLights() {
        var side = new OrthographicCamera(new Vec3(2, 0, 3), Vec3.ZERO, Vec3.UNIT_Y, 1, 0.1f, 10);
        var rig = new LightRig3D(Vec3.UNIT_Z, Color.WHITE, 0.7f, Color.BLACK, Color.WHITE, 0.2f);
        var node = Node3D.of("lit", Primitives3D.uvSphere(0.75f, 12, 8), Material3D.DEFAULT_LIT, Mat4.IDENTITY);
        var moved = node.withTransform(Mat4.translation(0.25f, 0, 0));
        var renderer = new Software3DRasterizer(1);
        for (var camera : List.of(CAMERA, side, CAMERA)) {
            for (var light : List.of(rig, LightRig3D.STUDIO_DEFAULT, rig)) {
                for (var next : List.of(node, moved)) {
                    var scene = new Scene3D(camera, light, Color.BLACK, List.of(next));
                    int[] expected = new Software3DRasterizer(1).render(scene, 48, 48);
                    assertArrayEquals(expected, renderer.render(scene, 48, 48));
                }
            }
        }
    }

    /// The draw list can grow and reuse each transform slot at a new position.
    @Test
    void movingInstances() {
        var renderer = new Software3DRasterizer(1);
        var mesh = quad(false);
        var scale = Mat4.scale(0.08f);
        for (int shift : new int[]{0, 13, 47}) {
            var nodes = new ArrayList<Node3D>();
            for (int i = 0; i < 49; i++) {
                int slot = (i + shift) % 49;
                float x = (slot % 7 - 3) * (2 / 7f), y = (3 - slot / 7) * (2 / 7f);
                var ink = material(Color.srgb8(5 * i, 4 * slot, 128, 255), false);
                nodes.add(Node3D.of("tile" + i, mesh, ink, Mat4.translation(x, y, 0).multiply(scale)));
            }
            var scene = new Scene3D(CAMERA, LightRig3D.STUDIO_DEFAULT, Color.BLACK, nodes);
            int[] pixels = renderer.render(scene, 112, 112);
            for (int i = 0; i < nodes.size(); i++) {
                int slot = (i + shift) % 49;
                int center = (16 * (slot / 7) + 8) * 112 + 16 * (slot % 7) + 8;
                assertEquals(nodes.get(i).material().baseColor().toPremultipliedRGBA8(), pixels[center]);
            }
        }
    }

    /// Batched instances preserve per-node normals, clipping, materials and compositing order.
    @Test
    void sharedMeshInstances() {
        var serial = new Software3DRasterizer(1);
        var parallel = new Software3DRasterizer(4);
        var mesh = Primitives3D.cube(1);
        var camera = new PerspectiveCamera(new Vec3(0, 0, 3), Vec3.ZERO, Vec3.UNIT_Y, 0.8f, 0.1f, 100);
        var glass = Material3D.builder().transparent(true).baseColor(Color.srgb(0.6f, 0.3f, 1, 0.35f)).build();
        var marker = material(Color.srgb(1, 0, 0), false);
        for (var paint : List.of(Material3D.DEFAULT_LIT, glass)) {
            for (boolean clipped : new boolean[]{false, true}) {
                var nodes = new ArrayList<Node3D>();
                for (int i = 0; i < 128; i++) {
                    float x = (i % 16 - 7.5f) * 0.18f, y = (i / 16 - 3.5f) * 0.24f;
                    var model = Mat4.translation(x, y, i % 3 * 0.05f).multiply(Mat4.rotationY(i * 0.12f))
                            .multiply(Mat4.scale(0.23f));
                    if (clipped && i == 36) {
                        model = Mat4.translation(0, 0, 2.88f).multiply(Mat4.scale(0.08f));
                    }
                    nodes.add(Node3D.of("box" + i, mesh, clipped && i == 81 ? marker : paint, model));
                }
                var scene = new Scene3D(camera, LightRig3D.STUDIO_DEFAULT, Color.TRANSPARENT, nodes);
                for (int width : new int[]{389, 389, 411, 96, 389}) {
                    assertArrayEquals(serial.render(scene, width, 277), parallel.render(scene, width, 277));
                }
            }
        }
    }

    /// The final instances of a large run must survive splitting the index stream into bounded batches.
    @Test
    void largeInstanceRun() {
        var mesh = Primitives3D.cube(1);
        var model = Mat4.scale(0.02f);
        var nodes = new ArrayList<Node3D>();
        for (int i = 0; i < 2048; i++) {
            float x = (i % 64 - 31.5f) / 32, y = (i / 64 - 15.5f) / 16;
            nodes.add(Node3D.of("box" + i, mesh, Material3D.DEFAULT_UNLIT, Mat4.translation(x, y, 0).multiply(model)));
        }
        var scene = new Scene3D(CAMERA, LightRig3D.STUDIO_DEFAULT, Color.BLACK, nodes);
        var serial = new Software3DRasterizer(1);
        var parallel = new Software3DRasterizer(4);
        assertArrayEquals(serial.render(scene, 384, 384), parallel.render(scene, 384, 384));
    }

    /// The last projected range can outlive one frame but cannot cross resizes or a change of scene.
    @Test
    void projectedGeometryLifetime() {
        var mesh = Primitives3D.uvSphere(0.7f, 24, 16);
        var red = Node3D.of("object", mesh, material(Color.srgb(1, 0, 0), false), Mat4.IDENTITY);
        var blue = red.withMaterial(material(Color.srgb(0, 0, 1), false)).withTransform(Mat4.translation(0.2f, 0, 0));
        var first = new Scene3D(CAMERA, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of(red));
        var second = new Scene3D(CAMERA, LightRig3D.STUDIO_DEFAULT, Color.WHITE, List.of(blue));
        var pair = new Scene3D(CAMERA, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of(blue, red));
        for (int lanes : new int[]{1, 4}) {
            var renderer = new Software3DRasterizer(lanes);
            for (var scene : List.of(first, second, pair, first)) {
                for (int size : new int[]{256, 320, 256}) {
                    var expected = new Software3DRasterizer(1).render(scene, size, size);
                    assertArrayEquals(expected, renderer.render(scene, size, size));
                    assertArrayEquals(expected, renderer.render(scene, size, size));
                }
            }
        }
    }

    /// Every tile sees the same face order and depth history, including across resizes.
    @Test
    void parallelFramesMatchStreaming() {
        assertThrows(IllegalArgumentException.class, () -> new Software3DRasterizer(0));
        var serial = new Software3DRasterizer(1);
        var parallel = new Software3DRasterizer(4);
        var texture = Texture3D.ofRGBA8(2, 2, new byte[]{
                -1, 0, 0, -1, 0, -1, 0, 55, 0, 0, -1, 12, -1, -1, -1, -100
        }, GPUFilterMode.LINEAR);
        var paint = Material3D.builder().transparent(true).cullMode(GPUCullMode.NONE).albedoTexture(texture)
                .alphaCutoff(0.1f).build();
        var sphere = Primitives3D.uvSphere(0.92f, 36, 28);
        @Unmodifiable List<Node3D> nodes = List.of(
                Node3D.of("wall", quad(false), Material3D.DEFAULT_LIT, Mat4.translation(0, 0, -0.2f)),
                Node3D.of("front", sphere, paint, Mat4.translation(0.25f, 0, 0.4f)),
                Node3D.of("back", sphere, paint, Mat4.translation(-0.2f, -0.1f, 0)));
        var perspective = new PerspectiveCamera(new Vec3(0, 0, 3), Vec3.ZERO, Vec3.UNIT_Y, 0.8f, 0.1f, 10);
        try (var arena = Arena.ofConfined()) {
            var dst = arena.allocate(411 * 296 * 4);
            for (Camera3D camera : List.of(CAMERA, perspective)) {
                var scene = new Scene3D(camera, LightRig3D.STUDIO_DEFAULT, Color.TRANSPARENT, nodes);
                for (int width : new int[]{389, 411, 80, 389}) {
                    int height = width == 411 ? 296 : 271;
                    var expected = serial.render(scene, width, height);
                    assertArrayEquals(expected, parallel.render(scene, width, height));
                    parallel.render(scene, width, height, dst);
                    var layout = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
                    assertArrayEquals(expected, dst.asSlice(0, width * height * 4L).toArray(layout));
                }
            }
        }
    }

    /// Thin diagonal triangles cross many bins along their bounds, in both windings.
    @Test
    void diagonalTileBounds() {
        var serial = new Software3DRasterizer(1);
        var parallel = new Software3DRasterizer(4);
        var ink = material(Color.srgb(0.7f, 0.4f, 0.5f, 0.6f), true);
        for (int sign : new int[]{-1, 1}) {
            for (float shift : new float[]{0, 1f / 512, 0.0625f, 0.4f}) {
                var b = Mesh3D.builder(GPUTopology.TRIANGLES);
                b.vertex(new Vec3(-1, sign, 0), Vec3.UNIT_Z, 0, 0, Color.WHITE);
                b.vertex(new Vec3(1, -sign, 0), Vec3.UNIT_Z, 1, 0, Color.WHITE);
                b.vertex(new Vec3(1, -sign * (0.985f - shift), 0), Vec3.UNIT_Z, 1, 1, Color.WHITE);
                b.triangle(0, 1, 2);
                var node = Node3D.of("stripe", b.build(), ink, Mat4.IDENTITY);
                var scene = new Scene3D(CAMERA, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of(node));
                assertArrayEquals(serial.render(scene, 577, 577), parallel.render(scene, 577, 577));
            }
        }
    }

    /// A projected corner on a pixel center belongs to the face whose left edge it touches.
    @Test
    void perspectiveCornerOwner() {
        var camera = new PerspectiveCamera(new Vec3(0, 0, 3), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(45), 0.1f, 100);
        var model = Mat4.translation(0.315f, -0.315f, 0).multiply(Mat4.scale(0.045f));
        var cube = Node3D.of("cube", Primitives3D.cube(1), Material3D.DEFAULT_LIT, model);
        var scene = new Scene3D(camera, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of(cube));
        // The top and left faces meet along (470.09, 370.09) to (471.15, 371.15).
        int corner = 370 * 800 + 470;
        for (int lanes : new int[]{1, 4}) {
            int[] pixels = new Software3DRasterizer(lanes).render(scene, 800, 600);
            int top = pixels[corner + 1], left = pixels[corner + 800];
            assertNotEquals(0x000000ff, top);
            assertNotEquals(0x000000ff, left);
            assertNotEquals(left, top);
            assertEquals(top, pixels[corner]);
        }
    }

    /// Each projected slab contributes once, even along a diagonal with nonintegral endpoints.
    @Test
    void translucentSlabDiagonals() {
        var camera = new PerspectiveCamera(new Vec3(0, 0, 3), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(45), 0.1f, 100);
        var red = Material3D.builder().lit(false).transparent(true).baseColor(Color.srgb(1, 0, 0, 0.25f)).build();
        var model = Mat4.scale(1.5f, 1.5f, 0.05f);
        var far = Node3D.of("far", Primitives3D.cube(1), red, model);
        var near = far.withTransform(Mat4.translation(0, 0, 0.3f).multiply(model));
        var scene = new Scene3D(camera, LightRig3D.STUDIO_DEFAULT, Color.TRANSPARENT, List.of(far, near));
        double scale = 0.75 * 300 / Math.tan(Math.PI / 8);
        double inner = scale / (3 - 0.025), outer = scale / (3 - 0.325);
        for (int lanes : new int[]{1, 4}) {
            int[] pixels = new Software3DRasterizer(lanes).render(scene, 800, 600);
            for (int y = 0; y < 600; y++) {
                for (int x = 0; x < 800; x++) {
                    double radius = Math.max(Math.abs(x + 0.5 - 400), Math.abs(y + 0.5 - 300));
                    int expected = radius < inner ? 0x70000070 : radius < outer ? 0x40000040 : 0;
                    assertEquals(expected, pixels[y * 800 + x]);
                }
            }
        }
    }

    /// Perspective depth sorting preserves ties and respects intervening depth-disabled draws.
    @Test
    void perspectiveSlabs() {
        var camera = new PerspectiveCamera(new Vec3(0, 0, 3), Vec3.ZERO, Vec3.UNIT_Y, 0.8f, 0.1f, 100);
        var mesh = Primitives3D.cube(1);
        var model = Mat4.scale(1.5f, 1.5f, 0.05f);
        var red = Node3D.of("red", mesh, material(Color.srgb(1, 0, 0), false), model);
        var blue = red.withMaterial(material(Color.srgb(0, 0, 1), false));
        var near = red.withTransform(Mat4.translation(0, 0, 0.1f).multiply(model));
        var overlay = near.withMaterial(Material3D.DEFAULT_UNLIT.toBuilder().depthState(GPUDepthState.DISABLED).build());
        var renderer = new Software3DRasterizer();
        for (var nodes : List.of(List.of(blue, near), List.of(near, blue), List.of(red, blue))) {
            var scene = new Scene3D(camera, LightRig3D.STUDIO_DEFAULT, Color.BLACK, nodes);
            assertEquals(0xff0000ff, renderer.render(scene, 96, 96)[48 * 96 + 48]);
        }
        var scene = new Scene3D(camera, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of(blue, overlay, near));
        assertEquals(0xff0000ff, renderer.render(scene, 96, 96)[48 * 96 + 48]);
    }
}
