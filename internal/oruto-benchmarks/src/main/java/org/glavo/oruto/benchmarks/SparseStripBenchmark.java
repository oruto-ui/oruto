package org.glavo.oruto.benchmarks;

import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.geometry.PathFlattener;
import org.glavo.oruto.scene.strips.LineBuffer;
import org.glavo.oruto.scene.strips.StripRasterizer;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNullByDefault;
import org.openjdk.jmh.annotations.*;

/// Measures strip binning, winding resolution and area integration without a path cache.
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 2, time = 2)
@Measurement(iterations = 3, time = 2)
@Fork(1)
@NotNullByDefault
public class SparseStripBenchmark {
    /// Reused rasterizer for one path at a time.
    private final StripRasterizer strips = new StripRasterizer();
    /// Two nested glyph-sized contours with a fractional phase.
    private final LineBuffer glyph = flatten(Path.builder()
            .addRoundedRect(RoundedRect.of(0.25f, 0.5f, 13, 18, 6))
            .addRoundedRect(RoundedRect.of(3.25f, 3.5f, 7, 12, 3)).build());
    /// Many short monotone curve segments.
    private final LineBuffer curve = wave();
    /// Long sloping edges with frequent self-intersections.
    private final LineBuffer crossing = star();

    /// Prepares device-space edges outside the measured loop.
    private static LineBuffer flatten(Path path) {
        var lines = new LineBuffer();
        lines.reset(0, 0, 512, 256);
        PathFlattener.flatten(path, Affine.scale(1, 1), 0.003f, true, lines);
        return lines;
    }

    /// Builds a smooth ribbon with alternating slopes.
    private static LineBuffer wave() {
        var builder = Path.builder();
        builder.moveTo(4, 110);
        for (int x = 4; x < 500; x += 32) builder.cubicTo(x + 12, 0, x + 20, 214, x + 32, 110);
        builder.lineTo(510, 230);
        builder.lineTo(4, 230);
        builder.closePath();
        return flatten(builder.build());
    }

    /// Connects nonadjacent vertices of a regular polygon.
    private static LineBuffer star() {
        var builder = Path.builder();
        builder.moveTo(480, 128);
        for (int i = 1; i < 19; i++) {
            double theta = 2 * Math.PI * (i * 7 % 19) / 19;
            builder.lineTo((float) (256 + 224 * Math.cos(theta)), (float) (128 + 110 * Math.sin(theta)));
        }
        builder.closePath();
        return flatten(builder.build());
    }

    /// Rasterizes a small outline with a counter.
    @Benchmark
    public int smallContours() {
        strips.reset();
        strips.append(glyph, FillRule.EVEN_ODD);
        return strips.alphaByteCount();
    }

    /// Rasterizes the dense cubic path.
    @Benchmark
    public int curvedPath() {
        strips.reset();
        strips.append(curve, FillRule.NON_ZERO);
        return strips.alphaByteCount();
    }

    /// Resolves crossings that can fall in the same scanline.
    @Benchmark
    public int intersectingEdges() {
        strips.reset();
        strips.append(crossing, FillRule.EVEN_ODD);
        return strips.alphaByteCount();
    }
}
