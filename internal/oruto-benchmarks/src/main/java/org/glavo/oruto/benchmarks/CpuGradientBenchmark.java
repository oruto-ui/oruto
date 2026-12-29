package org.glavo.oruto.benchmarks;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.openjdk.jmh.annotations.*;

/// Measures changing gradient stops independently of display list construction and thread scheduling.
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 2, time = 2)
@Measurement(iterations = 3, time = 2)
@Fork(1)
@NotNullByDefault
public class CpuGradientBenchmark {
    /// Interpolation space for all swatches.
    @Param({"SRGB", "LINEAR_SRGB", "OKLAB"})
    public GradientInterpolation interpolation = GradientInterpolation.SRGB;
    /// Enough distinct palettes to exceed the two-frame ramp reuse window.
    private @Unmodifiable List<DisplayList> frames = List.of();
    /// Index of the next palette.
    private int cursor;
    /// One caller composites the small target.
    private final CpuRenderer renderer = new CpuRenderer(1);
    /// A 16 by 16 pixel swatch for each of 64 ramps.
    private final CpuRenderTarget target = CpuRenderTarget.of(MemorySegment.ofArray(new byte[128 * 128 * 4]),
            128, 128, 128 * 4, ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB);

    /// Records deterministic independently colored gradients before measurement.
    @Setup
    public void setup() {
        var random = new Random(583);
        var palettes = new ArrayList<DisplayList>();
        for (int i = 0; i < 16; i++) {
            palettes.add(DisplayList.record(c -> {
                for (int y = 0; y < 128; y += 16) {
                    for (int x = 0; x < 128; x += 16) {
                        var left = Color.srgb(random.nextFloat(), random.nextFloat(), 0.8f, 0.4f);
                        var right = Color.srgb(0.9f, random.nextFloat(), random.nextFloat(), 1);
                        var paint = Gradient.linear(new Point(x, y), new Point(x + 16, y + 16),
                                List.of(new ColorStop(0, left), new ColorStop(1, right)),
                                GradientSpread.CLAMP, interpolation);
                        c.fillRect(new Rect(x, y, 16, 16), paint);
                    }
                }
            }));
        }
        frames = List.copyOf(palettes);
        cursor = 0;
    }

    /// Composites one frame of 64 new ramps over a solid background.
    @Benchmark
    public CpuRenderTarget changingStops() {
        renderer.renderDisplayList(frames.get(cursor), Color.BLACK, 1, target, SceneRenderResources.EMPTY);
        if (++cursor == frames.size()) cursor = 0;
        return target;
    }
}
