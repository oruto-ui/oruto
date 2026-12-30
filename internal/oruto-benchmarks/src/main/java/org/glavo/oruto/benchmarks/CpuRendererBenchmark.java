package org.glavo.oruto.benchmarks;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNullByDefault;
import org.openjdk.jmh.annotations.*;

/// Measures one synchronous frame per invocation with persistent target storage.
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 2, time = 2)
@Measurement(iterations = 2, time = 3)
@Fork(1)
@NotNullByDefault
public class CpuRendererBenchmark {
    /// Maximum rendering threads including the caller. Zero selects the default.
    @Param({"0"})
    public int parallelism;
    /// One renderer per JMH worker.
    private CPURenderer renderer = new CPURenderer();
    /// Lifetime of the native target.
    private final Arena arena = Arena.ofConfined();
    /// Shared dimensions and color encoding for the heap trials.
    private final CPURenderTarget heap = target(MemorySegment.ofArray(new byte[1920 * 1080 * 4]), 1920, 1080);
    /// Equivalent native storage.
    private final CPURenderTarget nativeTarget = target(arena.allocate(1920 * 1080 * 4), 1920, 1080);
    /// Persistent frame for incremental repaint.
    private final CPURenderTarget large = target(MemorySegment.ofArray(new byte[3840 * 2160 * 4]), 3840, 2160);
    /// Repeated rounded panels.
    private final Scene cards = wall(false);
    /// Repeated vector illustrations.
    private final Scene paths = wall(true);
    /// Reused moving fragment.
    private final DisplayList panel = card();
    /// Two retained positions straddling a tile boundary.
    private final Scene first = position(0), second = position(1);
    /// Symmetric damage for the two positions.
    private final Rect damage = SceneDamage.computeDamage(first, second);
    /// Selects the next retained frame.
    private boolean alternate;

    /// Uses the same opaque sRGB layout for all trials.
    private static CPURenderTarget target(MemorySegment data, int width, int height) {
        return CPURenderTarget.of(data, width, height, width * 4, ScenePixelFormat.RGBA8_UNORM,
                SceneAlphaMode.OPAQUE, ColorSpace.SRGB);
    }

    /// Records a card with a contrasting gradient and shadow.
    private static DisplayList card() {
        var box = RoundedRect.of(12, 10, 216, 150, 18);
        return DisplayList.record(c -> {
            c.drawShadow(box, Shadow.outer(0, 4, 8, Color.srgb(0, 0, 0, 0.4f)));
            c.fillRoundedRect(box, Gradient.linearOklab(12, 10, 228, 160,
                    Color.srgb(0.1f, 0.6f, 0.9f), Color.srgb(0.7f, 0.1f, 0.5f)));
            c.strokeRoundedRect(box, 2, Brush.solid(Color.WHITE));
        });
    }

    /// Alternating lobes with overlapping curves and dashed edges.
    private static DisplayList illustration() {
        var builder = Path.builder();
        builder.moveTo(12, 88);
        for (int i = 0; i < 6; i++) {
            int x = 12 + 36 * i;
            builder.cubicTo(x + 30, 0, x - 6, 174, x + 36, 88);
        }
        builder.cubicTo(228, 174, 12, 174, 12, 88);
        builder.closePath();
        var path = builder.build();
        return DisplayList.record(c -> {
            c.fillPath(path, FillRule.NON_ZERO, Brush.solid(Color.srgb(0.2f, 0.4f, 0.9f)));
            c.strokePath(path, Stroke.width(3).capRound().joinRound().dashed(8, 4), Brush.solid(Color.BLACK));
        });
    }

    /// Covers a 1080p surface with 48 independently translated fragments.
    private static Scene wall(boolean vector) {
        var fragment = vector ? illustration() : card();
        var list = DisplayList.record(c -> {
            for (int y = 0; y < 1080; y += 180) {
                for (int x = 0; x < 1920; x += 240) {
                    c.withTransform(Affine.translate(x, y), v -> v.drawDisplayList(fragment));
                }
            }
        });
        return Scene.of(0, new Size(1920, 1080), 1, Color.WHITE, new DisplayListNode(1, Point.ZERO, list));
    }

    /// Places the card near the center of a 4K surface.
    private Scene position(int index) {
        return Scene.of(index, new Size(3840, 2160), 1, Color.WHITE,
                new DisplayListNode(1, new Point(1800 + index * 8, 990), panel));
    }

    /// Initializes the retained destination outside the measured interval.
    @Setup
    public void setup() {
        if (parallelism != 0) renderer = new CPURenderer(parallelism);
        renderer.render(first, large);
    }

    /// Releases native storage after the trial.
    @TearDown
    public void close() {
        arena.close();
    }

    /// Full heap-backed UI wall.
    @Benchmark
    public CPURenderTarget renderUiCards1080p() {
        renderer.render(cards, heap);
        return heap;
    }

    /// Full heap-backed vector wall.
    @Benchmark
    public CPURenderTarget renderVectorPaths1080p() {
        renderer.render(paths, heap);
        return heap;
    }

    /// Alternates positions and repaints only the damage tiles.
    @Benchmark
    public CPURenderTarget renderPartialDamage4k() {
        alternate = !alternate;
        renderer.render(alternate ? second : first, large, SceneRenderResources.EMPTY, damage);
        return large;
    }

    /// Identical UI wall with a caller-confined native arena.
    @Benchmark
    public CPURenderTarget renderUiCards1080pOffHeap() {
        renderer.render(cards, nativeTarget);
        return nativeTarget;
    }
}
