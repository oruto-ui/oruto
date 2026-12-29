package org.glavo.oruto.benchmarks;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.GlyphOutlineResolver;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNullByDefault;
import org.openjdk.jmh.annotations.*;

/// Measures raster work with deterministic resources and persistent destinations.
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 2, time = 2)
@Measurement(iterations = 3, time = 2)
@Fork(1)
@NotNullByDefault
public class CpuWorkloadBenchmark {
    /// Maximum rendering threads including the caller. Zero selects the default.
    @Param({"0"})
    public int parallelism;
    /// One renderer per JMH worker.
    private CpuRenderer renderer = new CpuRenderer();
    /// Full-page destination.
    private final CpuRenderTarget page = target(1280, 720, SceneAlphaMode.OPAQUE);
    /// Persistent 4K destination for the caret.
    private final CpuRenderTarget retained = target(3840, 2160, SceneAlphaMode.OPAQUE);
    /// Window with a translucent background.
    private final CpuRenderTarget translucent = target(1280, 720, SceneAlphaMode.PREMULTIPLIED);
    /// Square rotation destination.
    private final CpuRenderTarget square = target(512, 512, SceneAlphaMode.OPAQUE);
    /// Image handles map to stable views throughout the trial.
    private final SceneImageView picture = image(1920, 1080), icon = image(512, 512);
    /// Synthetic letterforms isolate outline rendering from platform font discovery.
    @NotNullByDefault
    private static final class Outlines implements GlyphOutlineResolver {
        /// All instances represent the same immutable font.
        private static final Object KEY = new Object();

        /// Permits mask reuse within and across frames.
        @Override public Object glyphCacheKey() {
            return KEY;
        }

        /// Emits the same small curve at several widths.
        @Override public boolean emitOutline(FontResourceId font, int id, float size, PathSink sink) {
            float width = 5 + id % 5;
            sink.moveTo(0, 0);
            sink.lineTo(0, -size);
            sink.cubicTo(width, -size, width, -size / 2, width / 2, -size / 2);
            sink.lineTo(width, 0);
            sink.closePath();
            return true;
        }
    }

    /// Renderer resources with a stable font catalog.
    private final SceneRenderResources resources = new SceneRenderResources(id -> id.value() == 1 ? picture : icon, new Outlines());
    /// Otherwise identical resources without a cache identity.
    private final SceneRenderResources uncached = new SceneRenderResources(resources.images(), resources.glyphs()::emitOutline);
    /// Repeated glyphs at four horizontal phases.
    private final DisplayList text = paragraphs();
    /// Two disjoint lenses over a patterned background.
    private final DisplayList glass = effects(false);
    /// Two bounded blurred layers over the same background.
    private final DisplayList blur = effects(true);
    /// Bilinear minification of premultiplied sRGB.
    private final DisplayList scaled = DisplayList.record(c ->
            c.drawImage(new ImageResourceId(1), new Rect(0, 0, 1280, 720)));
    /// One-to-one copy from an opaque, offset subrectangle.
    private final SceneImageView opaque = new SceneImageView(picture.segment(), picture.width(), picture.height(),
            picture.strideBytes(), picture.pixelFormat(), SceneAlphaMode.OPAQUE, picture.colorSpace());
    /// Opaque source with otherwise identical storage.
    private final SceneRenderResources photo = new SceneRenderResources(id -> opaque, GlyphOutlineResolver.EMPTY);
    /// A one-to-one source and destination mapping.
    private final DisplayList aligned = DisplayList.record(c ->
            c.drawImage(new ImageResourceId(1), new Rect(0, 0, 1280, 720), new Rect(57, 15, 1280, 720),
                    ImageSampling.LINEAR, 1));
    /// Four-tap reconstruction in each axis.
    private final DisplayList cubic = DisplayList.record(c ->
            c.drawImage(new ImageResourceId(2), new Rect(0, 0, 1280, 720), null, ImageSampling.BICUBIC, 1));
    /// A heavily minified high-frequency image.
    private final DisplayList thumbnail = DisplayList.record(c ->
            c.drawImage(new ImageResourceId(1), new Rect(0, 0, 128, 72), null, ImageSampling.BICUBIC, 1));
    /// Thumbnail-sized destination.
    private final CpuRenderTarget small = target(128, 72, SceneAlphaMode.PREMULTIPLIED);
    /// Bilinear rotation across source rows.
    private final DisplayList rotated = DisplayList.record(c ->
            c.withTransform(new Affine(0, -1, 512, 1, 0, 0), v ->
                    v.drawImage(new ImageResourceId(2), new Rect(0, 0, 512, 512))));
    /// The same ramp is reused by many commands, alternating between two palettes.
    private final DisplayList light = gradients(Color.WHITE), dark = gradients(Color.BLACK);
    /// Eight constant translucent paints over an otherwise uniform destination.
    private final DisplayList solidStack = overlays(false);
    /// The same paints cover a background that varies by column.
    private final DisplayList tinted = overlays(true);
    /// A final opaque panel hides a translucent, clipped stack of documents.
    private final DisplayList covered = DisplayList.record(c -> {
        for (int j = 0; j < 4; j++) {
            float inset = j * 12;
            c.withClip(new Rect(inset, inset, 1280 - 2 * inset, 720 - 2 * inset), v -> {
                v.drawDisplayList(light);
                v.drawDisplayList(text);
            });
        }
        c.fillRoundedRect(RoundedRect.of(14, 14, 1252, 692, 32), Brush.solid(Color.WHITE));
    });
    /// Repeated paths with distinct device-space translations.
    private final DisplayList icons = icons(24);
    /// More distinct placements than the bounded path cache can hold at once.
    private final DisplayList crowded = icons(16);
    /// A dense indexed grid with shared edges.
    private final DisplayList mesh = triangles();
    /// Unchanged content under the moving caret.
    private final SceneNode document = document();
    /// Both frames share the document by identity.
    private final Scene before = caret(0), after = caret(1);
    /// Logical union of the two caret positions.
    private final Rect damage = SceneDamage.computeDamage(before, after);
    /// Selects the next prebuilt frame.
    private boolean alternate;

    /// Allocates a heap-backed sRGB surface.
    private static CpuRenderTarget target(int width, int height, SceneAlphaMode alpha) {
        return CpuRenderTarget.of(MemorySegment.ofArray(new byte[width * height * 4]), width, height, width * 4,
                ScenePixelFormat.RGBA8_UNORM, alpha, ColorSpace.SRGB);
    }

    /// Generates valid premultiplied pixels with varied alpha and high-frequency detail.
    private static SceneImageView image(int width, int height) {
        byte[] pixels = new byte[width * height * 4];
        new Random(42).nextBytes(pixels);
        for (int p = 0; p < pixels.length; p += 4) {
            int alpha = pixels[p + 3] & 255;
            for (int c = 0; c < 3; c++) pixels[p + c] = (byte) (((pixels[p + c] & 255) * alpha + 127) / 255);
        }
        return new SceneImageView(MemorySegment.ofArray(pixels), width, height, width * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED, ColorSpace.SRGB);
    }

    /// Repeats one icon across the viewport at a fixed physical pitch.
    private static DisplayList icons(int pitch) {
        var path = Path.builder().addRoundedRect(RoundedRect.of(0.25f, 0.5f, pitch - 2, pitch - 2, 6)).build();
        var brush = Brush.solid(Color.srgb(0.3f, 0.4f, 0.6f));
        return DisplayList.record(c -> {
            for (int y = 0; y + pitch <= 720; y += pitch) {
                for (int x = 0; x + pitch <= 1280; x += pitch)
                    c.withTransform(Affine.translate(x, y), v -> v.fillPath(path, FillRule.NON_ZERO, brush));
            }
        });
    }

    /// Records a grid whose cells each use two indexed triangles.
    private static DisplayList triangles() {
        int w = 80, h = 45;
        int[] colors = new int[(w + 1) * (h + 1)], indices = new int[w * h * 6];
        float[] positions = new float[colors.length * 2];
        int k = 0;
        for (int y = 0; y <= h; y++) {
            for (int x = 0; x <= w; x++) {
                int v = y * (w + 1) + x;
                positions[2 * v] = 16 * x;
                positions[2 * v + 1] = 16 * y;
                colors[v] = 0xff000088 | (x * 3 << 8) | (y * 5 << 16);
                if (x == w || y == h) continue;
                indices[k++] = v;
                indices[k++] = v + 1;
                indices[k++] = v + w + 1;
                indices[k++] = v + w + 1;
                indices[k++] = v + 1;
                indices[k++] = v + w + 2;
            }
        }
        var grid = TriangleMesh.of(positions, null, colors, indices, null, ImageSampling.LINEAR, BlendMode.SRC_OVER, 1);
        return DisplayList.record(c -> c.drawTriangleMesh(grid));
    }

    /// Records 36 lines of 100 glyphs.
    private static DisplayList paragraphs() {
        int[] ids = new int[100];
        float[] x = new float[100];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = 1 + i % 26;
            x[i] = i * 12.25f;
        }
        var run = GlyphRun.of(new FontResourceId(1), 14, ids, x, new float[100], new Rect(0, -14, 1225, 14));
        var ink = Brush.solid(Color.BLACK);
        return DisplayList.record(c -> {
            for (int y = 16; y < 720; y += 20) c.drawGlyphRun(run, 12, y, ink);
        });
    }

    /// Separates the filter footprints by several hundred pixels.
    private static DisplayList effects(boolean backdrop) {
        return DisplayList.record(c -> {
            c.fillRect(new Rect(0, 0, 1280, 720), Gradient.linear(0, 0, 1280, 720, Color.WHITE, Color.BLACK));
            for (int x = 0; x < 1280; x += 40) c.fillRect(new Rect(x, 0, 7, 720), Brush.solid(Color.WHITE));
            for (int x : new int[]{80, 920}) {
                var lens = RoundedRect.of(x, 160, 236, 88, 44);
                if (backdrop) {
                    c.withLayer(new LayerSpec(1, BlendMode.SRC_OVER, lens.bounds(), 12), v -> {});
                } else {
                    c.drawOpticalGlass(lens, OpticalGlassSpec.liquid(1.2f, 28, 4, 0.94f, Color.argb8(0x06e6f0ff)));
                }
            }
        });
    }

    /// Covers full and partial tiles with differently colored overlays.
    private static DisplayList overlays(boolean patterned) {
        var bounds = new Rect(0, 0, 1280, 720);
        return DisplayList.record(c -> {
            if (patterned) c.fillRect(bounds, Gradient.linear(0, 0, 1280, 0, Color.WHITE, Color.BLACK));
            for (int i = 0; i < 8; i++)
                c.fillRect(bounds, Brush.solid(Color.srgb(0.16f, i * 0.12f, 0.5f, 0.25f)));
        });
    }

    /// Records 48 patches sharing a linear-light ramp.
    private static DisplayList gradients(Color color) {
        var paint = Gradient.linear(Point.ZERO, new Point(160, 120),
                List.of(new ColorStop(0, color), new ColorStop(1, Color.srgb(0.2f, 0.4f, 0.7f))),
                GradientSpread.REFLECT, GradientInterpolation.LINEAR_SRGB);
        return DisplayList.record(c -> {
            for (int y = 0; y < 720; y += 120) {
                for (int x = 0; x < 1280; x += 160) c.fillRect(new Rect(x, y, 152, 112), paint);
            }
        });
    }

    /// Tiles a 4K document with nine independently positioned pages.
    private SceneNode document() {
        var children = new java.util.ArrayList<SceneNode>();
        for (int y = 0; y < 2160; y += 720) {
            for (int x = 0; x < 3840; x += 1280) {
                children.add(new DisplayListNode(10 + children.size(), new Point(x, y), text));
            }
        }
        return new GroupNode(2, children);
    }

    /// Moves a thin caret across a tile boundary.
    private Scene caret(int index) {
        var bar = DisplayList.record(c -> c.fillRect(new Rect(0, 0, 2, 18), Brush.solid(Color.BLACK)));
        var overlay = new DisplayListNode(3, new Point(1918 + index * 3, 1080), bar);
        return Scene.of(index, new Size(3840, 2160), 1, Color.WHITE, new GroupNode(1, List.of(document, overlay)));
    }

    /// Initializes the retained frame outside measurement.
    @Setup
    public void setup() {
        if (parallelism != 0) renderer = new CpuRenderer(parallelism);
        renderer.render(before, retained, resources);
    }

    /// Composites a stack whose output is constant across each tile.
    @Benchmark
    public CpuRenderTarget uniformOverlays() {
        renderer.renderDisplayList(solidStack, Color.WHITE, 1, page, resources);
        return page;
    }

    /// Composites the same stack over a nonuniform destination.
    @Benchmark
    public CpuRenderTarget gradientOverlays() {
        renderer.renderDisplayList(tinted, Color.WHITE, 1, page, resources);
        return page;
    }

    /// Paints a mostly occluded stack.
    @Benchmark
    public CpuRenderTarget coveredPage() {
        renderer.renderDisplayList(covered, Color.WHITE, 1, page, resources);
        return page;
    }

    /// Repaints 1590 translated vector paths.
    @Benchmark
    public CpuRenderTarget translatedIcons() {
        renderer.renderDisplayList(icons, Color.WHITE, 1, page, resources);
        return page;
    }

    /// Repaints 3600 paths while exercising the cache limit.
    @Benchmark
    public CpuRenderTarget crowdedIcons() {
        renderer.renderDisplayList(crowded, Color.WHITE, 1, page, resources);
        return page;
    }

    /// Interpolates the grid's vertex colors over shared boundaries.
    @Benchmark
    public CpuRenderTarget triangleGrid() {
        renderer.renderDisplayList(mesh, Color.WHITE, 1, page, resources);
        return page;
    }

    /// Repaints repeated outlines on an opaque page.
    @Benchmark
    public CpuRenderTarget textPage() {
        renderer.renderDisplayList(text, Color.WHITE, 1, page, resources);
        return page;
    }

    /// Control for frame-local outline providers.
    @Benchmark
    public CpuRenderTarget textPageUncached() {
        renderer.renderDisplayList(text, Color.WHITE, 1, page, uncached);
        return page;
    }

    /// Repaints only the damaged tiles over the text document.
    @Benchmark
    public CpuRenderTarget caretDamage4k() {
        alternate = !alternate;
        renderer.render(alternate ? after : before, retained, resources, damage);
        return retained;
    }

    /// A fixed lens either samples the caret or occupies a remote corner of the document.
    @State(Scope.Thread)
    @NotNullByDefault
    public static class FilteredCaret {
        /// True places the lens on the moving caret.
        @Param({"false", "true"})
        public boolean nearby;
        /// Successive snapshots with the same lens.
        private Scene first, second;
        /// Logical damage supplied to the renderer.
        private Rect dirty;

        /// Adds a shared foreground effect to a retained scene.
        private static Scene filtered(Scene scene, SceneNode lens) {
            return Scene.of(scene.commitVersion(), scene.viewportSize(), scene.scaleFactor(), scene.backgroundColor(),
                    new GroupNode(20, List.of(scene.root(), lens)));
        }

        /// Initializes the selected backdrop before timing the first partial update.
        @Setup
        public void setup(CpuWorkloadBenchmark page) {
            var list = DisplayList.record(c -> c.drawOpticalGlass(RoundedRect.of(0, 0, 152, 64, 24),
                    OpticalGlassSpec.liquid(2, 12, 2, 0.6f, Color.TRANSPARENT)));
            var lens = new DisplayListNode(21, nearby ? new Point(1896, 1056) : new Point(60, 36), list);
            first = filtered(page.before, lens);
            second = filtered(page.after, lens);
            dirty = SceneDamage.computeDamage(first, second);
            page.renderer.render(first, page.retained, page.resources);
        }
    }

    /// Repaints damaged document tiles with a foreground backdrop filter.
    @Benchmark
    public CpuRenderTarget filteredCaretDamage4k(FilteredCaret state) {
        alternate = !alternate;
        renderer.render(alternate ? state.second : state.first, retained, resources, state.dirty);
        return retained;
    }

    /// Repaints localized optical glass.
    @Benchmark
    public CpuRenderTarget localGlass() {
        renderer.renderDisplayList(glass, Color.WHITE, 1, page, resources);
        return page;
    }

    /// Repaints localized background blur.
    @Benchmark
    public CpuRenderTarget localBlur() {
        renderer.renderDisplayList(blur, Color.WHITE, 1, page, resources);
        return page;
    }

    /// Paints a one-to-one opaque source region.
    @Benchmark
    public CpuRenderTarget alignedImage() {
        renderer.renderDisplayList(aligned, Color.WHITE, 1, page, photo);
        return page;
    }

    /// Magnifies a fractional-phase source with cubic filtering.
    @Benchmark
    public CpuRenderTarget cubicImage() {
        renderer.renderDisplayList(cubic, Color.WHITE, 1, page, resources);
        return page;
    }

    /// Minifies by a factor of fifteen on each axis.
    @Benchmark
    public CpuRenderTarget thumbnailImage() {
        renderer.renderDisplayList(thumbnail, Color.TRANSPARENT, 1, small, resources);
        return small;
    }

    /// Samples a rotated image.
    @Benchmark
    public CpuRenderTarget rotatedImage() {
        renderer.renderDisplayList(rotated, Color.WHITE, 1, square, resources);
        return square;
    }

    /// Resamples a translucent image and writes premultiplied sRGB.
    @Benchmark
    public CpuRenderTarget scaledImage() {
        renderer.renderDisplayList(scaled, Color.TRANSPARENT, 1, translucent, resources);
        return translucent;
    }

    /// Alternates immutable gradients without allocating new scenes.
    @Benchmark
    public CpuRenderTarget animatedGradients() {
        alternate = !alternate;
        renderer.renderDisplayList(alternate ? light : dark, Color.WHITE, 1, page, resources);
        return page;
    }
}
