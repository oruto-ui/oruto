package org.glavo.oruto.parity;

import org.glavo.oruto.base.color.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.resource.*;
import org.glavo.oruto.image.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/// Measures full-frame CPU and GPU parity in 8-bit channel units.
@NotNullByDefault
public abstract class CPUParitySuite {
    /// Comparison dimensions in physical pixels.
    private static final int W = 256, H = 160;
    /// Shared opaque background and colored paints.
    private static final Color BACKGROUND = Color.argb8(0xffdde4ee);
    /// Warm endpoint.
    private static final Color RED = Color.argb8(0xffdf334d);
    /// Cool endpoint.
    private static final Color BLUE = Color.argb8(0xff2562c6);

    /// Number of available adapters in this test run.
    protected abstract int adapterCount();

    /// Creates an isolated backend instance for each comparison.
    protected abstract GPUDevice open(int index);

    /// Runs identical scenes and limits on every adapter.
    private void compare(String label, SceneNode root, int limit, double mseLimit) {
        compare(label, root, limit, mseLimit, GlyphHintingMode.NONE);
    }

    /// Uses one raster policy on both backends.
    private void compare(String label, SceneNode root, int limit, double mseLimit, GlyphHintingMode mode) {
        int count = adapterCount();
        Assumptions.assumeTrue(count > 0, "No compatible graphics adapter");
        for (int index = 0; index < count; index++) {
            try (var device = open(index)) {
                compare(device, label, root, limit, mseLimit, mode);
            }
        }
    }

    /// Compares encoded RGBA channels, including the clear region and all antialiased edges.
    private static void compare(GPUDevice device, String label, SceneNode root, int limit, double mseLimit,
                                GlyphHintingMode mode) {
        var scene = Scene.of(1, new Size(W, H), 1, BACKGROUND, root);
        var data = new ParityResources();
        var expected = new byte[W * H * 4];
        var actual = new byte[expected.length];
        var target = CPURenderTarget.of(MemorySegment.ofArray(expected), W, H, W * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB);
        var cpu = new CPURenderer();
        cpu.configureText(SubpixelLayout.NONE, mode);
        cpu.render(scene, target, new SceneRenderResources(id -> new SceneImageView(data.pixels,
                4, 2, 16, ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB), data));
        var resources = new GPURenderResources(id -> new SceneImageView(data.pixels,
                4, 2, 16, ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB), data);
        int usage = GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_SRC.mask();
        try (var texture = device.createTexture(new GPUTextureDescriptor(W, H, GPUTextureFormat.RGBA8_UNORM, usage, label));
             var renderer = new GPURenderer(device)) {
            renderer.configureText(SubpixelLayout.NONE, mode);
            long fence = renderer.renderToTexture(scene, texture, resources, null);
            Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class))
                    .readback(texture, MemorySegment.ofArray(actual), W * 4);
            assertEquals(fence, device.completedFence());
        }
        int max = 0, worst = 0, high = 0, ink = 0;
        long squared = 0;
        for (int i = 0; i < actual.length; i += 4) {
            int error = 0;
            for (int k = i; k < i + 4; k++) {
                int d = (expected[k] & 255) - (actual[k] & 255);
                squared += d * d;
                error = Math.max(error, Math.abs(d));
                if (Math.abs(d) > max) {
                    max = Math.abs(d);
                    worst = k;
                }
            }
            if (error > 3) high++;
            if (actual[i] != actual[0] || actual[i + 1] != actual[1]) ink++;
        }
        double mse = (double) squared / actual.length;
        System.out.printf(Locale.ROOT, "%s %s max=%d MSE=%.6f high=%.4f%% worst=(%d,%d) c%d cpu=%d gpu=%d%n",
                device.capabilities().adapterName(), label, max, mse, high * 100.0 / (W * H), worst / 4 % W, worst / (4 * W), worst % 4,
                expected[worst] & 255, actual[worst] & 255);
        assertTrue(ink > 500);
        assertTrue(max <= limit && mse <= mseLimit && high < W * H / 100, label);
        if (label.equals("Card")) {
            var codecs = ImageCodecRegistry.createDefault();
            try (var source = PixelBuffer.wrapBorrowed(MemorySegment.ofArray(actual), W, H, W * 4,
                    PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB);
                 var decoded = codecs.decode(MemorySegment.ofArray(
                         codecs.encodeToBytes(ImageFormat.PNG, source, EncodeOptions.defaults())))) {
                assertEquals(-1, source.segment().mismatch(decoded.segment()));
            }
        }
    }

    /// Compares native glyphs on fractional baselines and quarter-pixel horizontal phases.
    @Test protected void nativeGlyphs() {
        var run = GlyphRun.of(new FontResourceId(1), 19, new int[]{1, 1, 1, 1},
                new float[]{0, 16.25f, 32.5f, 48.75f}, new float[4], new Rect(0, -16, 65, 20));
        compare("Native glyphs", draw(1, c -> {
            for (int row = 0; row < 5; row++) c.drawGlyphRun(run, 28, 26.625f + row * 24, Brush.solid(BLUE));
        }), 3, 0.3, GlyphHintingMode.NATIVE);
    }

    /// Compares light-fitted glyphs on fractional baselines and quarter-pixel horizontal phases.
    @Test protected void lightGlyphs() {
        var run = GlyphRun.of(new FontResourceId(1), 19, new int[]{1, 1, 1, 1},
                new float[]{0, 16.25f, 32.5f, 48.75f}, new float[4], new Rect(0, -16, 65, 20));
        compare("Light glyphs", draw(1, c -> {
            for (int row = 0; row < 5; row++) c.drawGlyphRun(run, 28, 26.625f + row * 24, Brush.solid(BLUE));
        }), 3, 0.3, GlyphHintingMode.AUTO_VERTICAL);
    }

    /// Records one display list in the root coordinate system.
    private static DisplayListNode draw(long id, Consumer<Canvas> body) {
        return new DisplayListNode(id, Point.ZERO, DisplayList.record(body));
    }

    /// Shared diagonal, straight-alpha image and interpolated premultiplied colors.
    @Test protected void triangleMesh() {
        compare("Mesh", draw(1, c -> {
            int[] indices = {0,1,2,0,2,3};
            c.drawTriangleMesh(TriangleMesh.of(new float[]{8,8,120,8,120,120,8,120}, null,
                    new int[]{0xff2244ff,0xff55ff33,0xffff5544,0x8066ffcc}, indices,
                    null, ImageSampling.LINEAR, BlendMode.SRC_OVER, 0.85f));
            c.drawTriangleMesh(TriangleMesh.of(new float[]{130,12,242,12,242,124,130,124},
                    new float[]{0,0,1,0,1,1,0,1}, null, indices, new ImageResourceId(1),
                    ImageSampling.LINEAR, BlendMode.SRC_OVER, 1));
        }), 3, 0.3);
    }

    /// A contrasting background crosses the refractive rim.
    @Test protected void opticalGlass() {
        compare("Glass", draw(1, c -> {
            c.fillRect(new Rect(10,8,116,144), Brush.solid(RED));
            c.fillRect(new Rect(126,8,120,144), Brush.solid(BLUE));
            c.drawOpticalGlass(RoundedRect.of(36,24,184,106,34),
                    OpticalGlassSpec.liquid(8,9,1.5f,0.32f,Color.argb8(0x28ffffff)));
        }), 3, 0.3);
    }

    /// Independent radii, fractional edges and a centered border.
    @Test protected void boxes() {
        compare("Boxes", draw(1, c -> {
            c.fillRect(new Rect(7.25f, 12.5f, 80.5f, 100), Brush.solid(BLUE));
            var box = RoundedRect.of(new Rect(100, 16, 134, 119), new CornerRadii(0, 12, 32, 22));
            c.fillRoundedRect(box, Brush.solid(RED));
            c.strokeRoundedRect(box, 3.5f, Brush.solid(Color.BLACK));
        }), 2, 0.3);
    }

    /// The sign bit of negative zero must survive the vertex buffer and shader linkage.
    @Test protected void shadows() {
        compare("Shadows", draw(1, c -> {
            var a = RoundedRect.of(18, 26, 98, 100, 19);
            var b = RoundedRect.of(138, 26, 90, 100, 20);
            c.drawShadow(a, Shadow.outer(3, 6, 14, 2, Color.BLACK));
            c.fillRoundedRect(a, Brush.solid(Color.srgb(1, 1, 1, 0.45f)));
            c.drawShadow(b, Shadow.inset(7, 6, 0, 2, BLUE));
            c.drawShadow(b, Shadow.inset(-3, -4, 9, 1, RED));
        }), 3, 0.3);
    }

    /// Both geometries exercise all nine interpolation and spread combinations.
    @Test protected void gradients() {
        var stops = List.of(new ColorStop(0, RED), new ColorStop(0.42f, Color.WHITE), new ColorStop(1, BLUE));
        compare("Gradients", draw(1, c -> {
            for (var mode : GradientInterpolation.values()) {
                for (var spread : GradientSpread.values()) {
                    int x = 5 + 83 * mode.ordinal(), y = 5 + 50 * spread.ordinal();
                    var center = new Point(x + 39, y + 34);
                    c.fillRect(new Rect(x, y, 77, 21), Gradient.linear(new Point(x + 17, y),
                            new Point(x + 53, y + 5), stops, spread, mode));
                    c.fillRect(new Rect(x, y + 23, 77, 22), Gradient.radial(center, 16, stops, spread, mode));
                }
            }
        }), 3, 0.3);
    }

    /// Curved outline, hole, dashed stroke and rotated geometry share the strip atlas.
    @Test protected void paths() {
        var p = Path.builder();
        p.moveTo(53, 8);
        p.cubicTo(69, 55, 65, 38, 106, 50);
        p.lineTo(73, 68);
        p.lineTo(87, 105);
        p.lineTo(53, 82);
        p.lineTo(20, 105);
        p.lineTo(30, 68);
        p.lineTo(4, 50);
        p.lineTo(40, 43);
        p.closePath();
        compare("Strips", draw(1, c -> {
            c.fillPath(p.build(), FillRule.NON_ZERO, Brush.solid(RED));
            c.fillPath(Path.builder().addCircle(177, 54, 45).addCircle(177, 54, 23).build(),
                    FillRule.EVEN_ODD, Brush.solid(BLUE));
            c.strokePath(Path.builder().addRoundedRect(RoundedRect.of(12, 112, 128, 38, 10)).build(),
                    Stroke.width(3).capRound().dashed(7, 5), Brush.solid(Color.BLACK));
            c.withTransform(Affine.translate(180, 107).multiply(Affine.rotate(0.4f)),
                    r -> r.fillRect(new Rect(0, 0, 46, 32), Brush.solid(RED)));
        }), 2, 0.3);
    }

    /// Nested nonrectangular masks and layers with destination-dependent blending.
    @Test protected void layers() {
        var backdrop = draw(1, c -> c.fillRect(new Rect(0, 0, W, H), Gradient.linear(0, 0, W, H, BLUE, Color.WHITE)));
        var content = draw(2, c -> c.withClip(new Rect(15, 15, 220, 116), clipped ->
                clipped.withClip(RoundedRect.of(22, 18, 218, 116, 21), r ->
                        r.withClip(Path.builder().addCircle(130, 82, 101).build(), FillRule.NON_ZERO, p -> {
                            p.fillRect(new Rect(0, 0, W, H), Brush.solid(Color.srgb(0.9f, 0.4f, 0.1f, 0.6f)));
                            p.withLayer(LayerSpec.of(0.72f, BlendMode.MULTIPLY),
                                    l -> l.fillCircle(94, 75, 47, Brush.solid(BLUE)));
                            p.withLayer(LayerSpec.of(0.85f, BlendMode.SCREEN),
                                    l -> l.fillCircle(160, 79, 44, Brush.solid(RED)));
                        }))));
        var layer = new LayerNode(3, new LayerSpec(0.81f, BlendMode.SRC_OVER, new Rect(8, 8, 240, 144), 6), content);
        compare("Layers", new GroupNode(4, List.of(backdrop, layer)), 3, 0.3);
    }

    /// Compares wide-gamut Display P3 and extended-linear HDR managed resolve on both 8-bit sRGB and FP16 targets.
    @Test protected void wideGamutAndHDRManaged() {
        int count = adapterCount();
        Assumptions.assumeTrue(count > 0, "No compatible graphics adapter");
        var root = draw(1, c -> {
            c.fillRect(new Rect(0, 0, 80, H), Brush.solid(Color.of(ColorSpace.DISPLAY_P3, 1f, 0f, 0f, 1f)));
            c.fillRect(new Rect(80, 0, 88, H), Gradient.linearOklab(80, 0, 168, 0,
                    Color.of(ColorSpace.DISPLAY_P3, 0f, 1f, 0.3f, 1f),
                    Color.of(ColorSpace.EXTENDED_LINEAR_SRGB, 2.5f, 2.5f, 2.5f, 1f)));
            c.fillRect(new Rect(168, 0, 88, H / 2f),
                    Brush.solid(Color.of(ColorSpace.EXTENDED_LINEAR_SRGB, 2.5f, 1.5f, 0.5f, 1f)));
            c.fillRect(new Rect(168, H / 2f, 88, H / 2f),
                    Brush.solid(Color.of(ColorSpace.EXTENDED_LINEAR_SRGB, 0.5f, 0.5f, 0.5f, 1f)));
        });
        for (int index = 0; index < count; index++) {
            try (var device = open(index)) {
                compareManaged8(device, "WideHdrSrgb", root,
                        new GPUColorConfig(DisplayColorSpace.SRGB, 1f, 1f,
                                ToneMappingMode.BT2408, ColorManagementPolicy.MANAGED), 3);
                compareManaged16(device, "WideHdrFp16", root,
                        new GPUColorConfig(DisplayColorSpace.EXTENDED_LINEAR_SRGB, 3f, 1f,
                                ToneMappingMode.BT2408, ColorManagementPolicy.MANAGED), 0.02f);
            }
        }
    }

    /// Verifies CPU and GPU agree under EXACT_BYPASS on both 8-bit sRGB and RGBA16_FLOAT targets.
    @Test protected void exactBypassPolicy() {
        int count = adapterCount();
        Assumptions.assumeTrue(count > 0, "No compatible graphics adapter");
        var root = draw(1, c -> {
            c.fillRect(new Rect(0, 0, 128, H),
                    Brush.solid(Color.of(ColorSpace.EXTENDED_LINEAR_SRGB, 0.25f, 0.5f, 0.75f, 1f)));
            c.fillRect(new Rect(128, 0, 128, H),
                    Brush.solid(Color.of(ColorSpace.EXTENDED_LINEAR_SRGB, 2.5f, 1.25f, 0.1f, 1f)));
        });
        for (int index = 0; index < count; index++) {
            try (var device = open(index)) {
                compareManaged8(device, "BypassSrgb", root,
                        new GPUColorConfig(DisplayColorSpace.SRGB, 1f, 1f,
                                ToneMappingMode.BT2408, ColorManagementPolicy.EXACT_BYPASS), 2);
                compareManaged16(device, "BypassFp16", root,
                        new GPUColorConfig(DisplayColorSpace.EXTENDED_LINEAR_SRGB, 1f, 1f,
                                ToneMappingMode.BT2408, ColorManagementPolicy.EXACT_BYPASS), 0.02f);
            }
        }
    }

    /// Compares color-managed 8-bit sRGB output between CPU and GPU.
    private static void compareManaged8(GPUDevice device, String label, SceneNode root,
                                        GPUColorConfig config, int limit) {
        var scene = Scene.of(1, new Size(W, H), 1, BACKGROUND, root);
        var expected = new byte[W * H * 4];
        var actual = new byte[expected.length];
        var cpuTarget = CPURenderTarget.of(MemorySegment.ofArray(expected), W, H, W * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB);
        var cpu = new CPURenderer();
        cpu.configureColor(config.targetHeadroom(), config.toneMapping(), config.policy());
        cpu.render(scene, cpuTarget);
        int usage = GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_SRC.mask();
        try (var texture = device.createTexture(new GPUTextureDescriptor(W, H, GPUTextureFormat.RGBA8_UNORM, usage, label));
             var renderer = new GPURenderer(device)) {
            renderer.configureColor(config);
            renderer.renderToTexture(scene, texture, GPURenderResources.EMPTY, null);
            Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class))
                    .readback(texture, MemorySegment.ofArray(actual), W * 4);
        }
        int max = 0, worst = 0;
        for (int i = 0; i < actual.length; i++) {
            int d = Math.abs((expected[i] & 255) - (actual[i] & 255));
            if (d > max) {
                max = d;
                worst = i;
            }
        }
        System.out.printf(Locale.ROOT, "%s %s max=%d worst=(%d,%d) c%d cpu=%d gpu=%d%n",
                device.capabilities().adapterName(), label, max, worst / 4 % W, worst / (4 * W), worst % 4,
                expected[worst] & 255, actual[worst] & 255);
        assertTrue(max <= limit, label + " max=" + max);
    }

    /// Compares color-managed RGBA16_FLOAT extended-linear output between CPU and GPU.
    private static void compareManaged16(GPUDevice device, String label, SceneNode root,
                                         GPUColorConfig config, float limit) {
        var halfLe = ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
        var scene = Scene.of(1, new Size(W, H), 1, BACKGROUND, root);
        var expected = new byte[W * H * 8];
        var actual = new byte[expected.length];
        var expSeg = MemorySegment.ofArray(expected);
        var actSeg = MemorySegment.ofArray(actual);
        var cpuTarget = CPURenderTarget.of(expSeg, W, H, W * 8,
                ScenePixelFormat.RGBA16_FLOAT, SceneAlphaMode.OPAQUE, ColorSpace.EXTENDED_LINEAR_SRGB);
        var cpu = new CPURenderer();
        cpu.configureColor(config.targetHeadroom(), config.toneMapping(), config.policy());
        cpu.render(scene, cpuTarget);
        int usage = GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_SRC.mask();
        try (var texture = device.createTexture(new GPUTextureDescriptor(W, H, GPUTextureFormat.RGBA16_FLOAT, usage, label));
             var renderer = new GPURenderer(device)) {
            renderer.configureColor(config);
            renderer.renderToTexture(scene, texture, GPURenderResources.EMPTY, null);
            Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class))
                    .readback(texture, actSeg, W * 8);
        }
        float max = 0f;
        int worst = 0;
        for (int off = 0; off < actual.length; off += 2) {
            float e = Float.float16ToFloat(expSeg.get(halfLe, off));
            float a = Float.float16ToFloat(actSeg.get(halfLe, off));
            float d = Math.abs(e - a);
            if (d > max) {
                max = d;
                worst = off;
            }
        }
        System.out.printf(Locale.ROOT, "%s %s max=%.5f worst=(%d,%d) c%d cpu=%.4f gpu=%.4f%n",
                device.capabilities().adapterName(), label, max, (worst / 8) % W, worst / (8 * W), (worst / 2) % 4,
                Float.float16ToFloat(expSeg.get(halfLe, worst)), Float.float16ToFloat(actSeg.get(halfLe, worst)));
        assertTrue(max <= limit, label + " max=" + max);
    }

    /// A short positioned run from the fixture face.
    private static GlyphRun run(GlyphOrientation orientation) {
        return GlyphRun.of(new FontResourceId(1), 36, orientation, new int[] {1, 1, 1},
                orientation == GlyphOrientation.HORIZONTAL_0 ? new float[] {0, 22, 44} : new float[3],
                orientation == GlyphOrientation.HORIZONTAL_0 ? new float[3] : new float[] {0, 22, 44},
                new Rect(0, -28, 64, 96));
    }

    /// Cropping excludes the red border even at the edges of a magnified texture.
    @Test protected void imagesAndGlyphs() {
        compare("Images", draw(1, c -> {
            c.drawImage(new ImageResourceId(1), new Rect(8, 8, 100, 56), null, ImageSampling.NEAREST, 1);
            c.drawImage(new ImageResourceId(2), new Rect(8, 69, 100, 82), new Rect(1, 0, 2, 2), ImageSampling.LINEAR, 0.9f);
            c.drawGlyphRun(run(GlyphOrientation.HORIZONTAL_0), 134, 55, Brush.solid(BLUE));
            c.drawGlyphRun(run(GlyphOrientation.ROTATED_90_CW), 166, 76, Brush.solid(RED));
        }), 3, 0.3);
    }

    /// Integrated card, waveform, caption and lossless PNG round trip.
    @Test protected void card() {
        compare("Card", draw(1, c -> {
            var box = RoundedRect.of(12, 12, 232, 132, 21);
            c.drawShadow(box, Shadow.outer(1, 4, 10, Color.argb8(0x90202d40)));
            c.fillRoundedRect(box, Gradient.linearOklab(12, 12, 244, 144, BLUE, RED));
            c.withClip(box, r -> {
                var wave = Path.builder();
                wave.moveTo(0, 96);
                wave.cubicTo(90, 182, 143, 18, W, 109);
                r.strokePath(wave.build(), Stroke.width(3).capRound(), Brush.solid(Color.WHITE));
                r.drawGlyphRun(run(GlyphOrientation.HORIZONTAL_0), 36, 62, Brush.solid(Color.WHITE));
            });
        }), 3, 0.3);
    }
}
