package org.glavo.oruto.example.benchmark.scenes;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.widgets.MeshGradientView;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.MeshGradient;
import org.glavo.oruto.scene.NinePatch;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.base.reactive.Signal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Combines procedural RGBA image sampling (bicubic downscaling/rotation), 9-Patch stretched frames,
/// and an animated 4x4 OKLab MeshGradientView.
@NotNullByDefault
public final class ImageNinePatchMeshScene implements BenchmarkScene {
    private static final int TEX_SIZE = 256;
    private static final int FRAME_SIZE = 64;

    private int currentFrame;
    private @Nullable ImageResourceId photoId;
    private @Nullable NinePatch ninePatch;
    private @Nullable Signal<MeshGradient> meshSignal;
    private @Nullable CompositeWidget widget;

    @Override public String id() { return "image_ninepatch_mesh"; }
    @Override public String title() { return "Images, 9-Patch & OKLab Mesh"; }
    @Override public String category() { return "Image"; }
    @Override public float weight() { return 1.0f; }
    @Override public String description() { return "Bicubic-sampled RGBA textures, 9-Patch frames, and animated 4x4 OKLab MeshGradient"; }

    @Override
    public WidgetSpec build(BenchmarkSceneContext cx) {
        photoId = registerCheckerTexture(cx);
        var frameId = registerNinePatchFrame(cx);
        ninePatch = NinePatch.of(frameId, new Size(FRAME_SIZE, FRAME_SIZE), 14f);
        var mesh = Signal.of(buildMesh(0));
        meshSignal = mesh;
        currentFrame = 0;

        var layer = new CompositeWidget();
        widget = layer;
        return Stack.of(
                MeshGradientView.of(mesh),
                new CompositeSpec(WidgetModifiers.EMPTY, layer)
        );
    }

    @Override
    public void step(int frameIndex, long simTimeNanos) {
        currentFrame = frameIndex;
        @Nullable var mesh = meshSignal;
        if (mesh != null) {
            mesh.set(buildMesh(frameIndex));
        }
        @Nullable var target = widget;
        if (target != null && target.isMounted()) {
            target.markDirty(DirtyDomain.PAINT);
        }
    }

    @Override
    public void reset() {
        widget = null;
        meshSignal = null;
        photoId = null;
        ninePatch = null;
    }

    /// Generates an animated 4x4 OKLab mesh gradient.
    private static MeshGradient buildMesh(int frame) {
        float phase = frame * 0.05f;
        var colors = new Color[16];
        int[] palette = {
                0xFF0F172A, 0xFF1D4ED8, 0xFF0D9488, 0xFF312E81,
                0xFF1E40AF, 0xFF0EA5E9, 0xFF10B981, 0xFF7C3AED,
                0xFF0369A1, 0xFFEC4899, 0xFFF59E0B, 0xFF6366F1,
                0xFF1E293B, 0xFFBE185D, 0xFFB45309, 0xFF3B82F6
        };
        for (int i = 0; i < 16; i++) {
            float shift = 0.5f + 0.5f * (float) Math.sin(phase + i * 0.45f);
            Color base = Color.argb8(palette[i]);
            colors[i] = Color.srgb(
                    Math.clamp(base.c0() * (0.75f + 0.35f * shift), 0f, 1f),
                    Math.clamp(base.c1() * (0.75f + 0.35f * (1f - shift)), 0f, 1f),
                    Math.clamp(base.c2() * (0.85f + 0.25f * shift), 0f, 1f),
                    1f);
        }
        return MeshGradient.uniform(4, 4, List.of(colors)).withSubdivisions(6);
    }

    /// Creates a deterministic 256x256 procedural RGBA texture.
    private static ImageResourceId registerCheckerTexture(BenchmarkSceneContext cx) {
        byte[] bytes = new byte[TEX_SIZE * TEX_SIZE * 4];
        var seg = MemorySegment.ofArray(bytes);
        var layout = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < TEX_SIZE; y++) {
            for (int x = 0; x < TEX_SIZE; x++) {
                boolean checker = ((x / 16) + (y / 16)) % 2 == 0;
                int r = (x * 255) / (TEX_SIZE - 1);
                int g = (y * 255) / (TEX_SIZE - 1);
                int b = checker ? 220 : 60;
                int argb = (0xFF << 24) | (b << 16) | (g << 8) | r;
                seg.set(layout, (long) (y * TEX_SIZE + x) * 4L, argb);
            }
        }
        return cx.assets().registerPixels(TEX_SIZE, TEX_SIZE, TEX_SIZE * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED, seg);
    }

    /// Creates a deterministic 64x64 rounded border 9-patch sprite.
    private static ImageResourceId registerNinePatchFrame(BenchmarkSceneContext cx) {
        byte[] bytes = new byte[FRAME_SIZE * FRAME_SIZE * 4];
        var seg = MemorySegment.ofArray(bytes);
        var layout = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < FRAME_SIZE; y++) {
            for (int x = 0; x < FRAME_SIZE; x++) {
                boolean border = x < 4 || y < 4 || x >= FRAME_SIZE - 4 || y >= FRAME_SIZE - 4;
                int a = border ? 0xEE : 0x55;
                int r = border ? 0xE2 : 0x1E;
                int g = border ? 0xE8 : 0x29;
                int b = border ? 0xF0 : 0x3B;
                int pa = a;
                int pr = (r * a) / 255;
                int pg = (g * a) / 255;
                int pb = (b * a) / 255;
                int packed = (pa << 24) | (pb << 16) | (pg << 8) | pr;
                seg.set(layout, (long) (y * FRAME_SIZE + x) * 4L, packed);
            }
        }
        return cx.assets().registerPixels(FRAME_SIZE, FRAME_SIZE, FRAME_SIZE * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED, seg);
    }

    @NotNullByDefault
    private static final class CompositeSpec extends AbstractWidgetSpec<CompositeSpec> {
        private final CompositeWidget node;
        CompositeSpec(WidgetModifiers modifiers, CompositeWidget node) {
            super(modifiers);
            this.node = node;
        }
        @Override protected CompositeSpec withModifiers(WidgetModifiers next) { return new CompositeSpec(next, node); }
        @Override protected Widget createWidget() { return node; }
    }

    @NotNullByDefault
    private final class CompositeWidget extends Widget implements OverlayPainter {
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 1280f;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 720f;
            return LayoutMetrics.of(w, h);
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect localBounds) {
            @Nullable var tex = photoId;
            @Nullable var patch = ninePatch;
            if (tex == null || patch == null) return;
            float t = currentFrame * 0.04f;
            for (int i = 0; i < 6; i++) {
                float px = 80f + (i % 3) * 320f;
                float py = 80f + (i / 3) * 260f;
                canvas.drawNinePatch(patch, new Rect(px, py, 260f, 190f), ImageSampling.LINEAR, 0.92f);
                var xf = Affine.translate(px + 130f, py + 95f)
                        .multiply(Affine.rotate(t * (i % 2 == 0 ? 1f : -1f) + i * 0.3f));
                canvas.withTransform(xf, c -> c.drawImage(tex,
                        new Rect(-60f, -60f, 120f, 120f), null, ImageSampling.BICUBIC, 1f));
            }
        }
    }
}
