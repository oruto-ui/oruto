package org.glavo.oruto.conformance;

import java.util.ArrayList;
import java.util.Comparator;
import org.glavo.oruto.scene.geometry.LineSegmentSink;
import org.glavo.oruto.scene.geometry.PathFlattener;
import org.jetbrains.annotations.NotNullByDefault;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.freetype.FT_Outline;
import org.lwjgl.util.freetype.FT_Outline_Funcs;
import org.lwjgl.util.freetype.FT_Vector;
import static org.lwjgl.util.freetype.FreeType.FT_Outline_Decompose;

/// Checks the native outline for multiply covered ink independently of either raster image.
@NotNullByDefault
final class OutlineOverlap implements LineSegmentSink {
    /// One non-horizontal edge in device pixels.
    @NotNullByDefault
    private record Edge(float x, float y, float u, float v) {}

    /// Signed crossing of a scanline.
    @NotNullByDefault
    private record Crossing(float x, int step) {}

    /// Edges of the current reference glyph.
    private final ArrayList<Edge> edges = new ArrayList<>();

    /// Records edges produced by the reference outline.
    @Override public void accept(float x, float y, float u, float v) {
        if (y != v) edges.add(new Edge(x, y, u, v));
    }

    /// Looks for an interval with a winding magnitude above one, excluding coincident boundaries.
    boolean detected() {
        float min = Float.POSITIVE_INFINITY, max = Float.NEGATIVE_INFINITY;
        for (var edge : edges) {
            min = Math.min(min, Math.min(edge.y, edge.v));
            max = Math.max(max, Math.max(edge.y, edge.v));
        }
        if (!(min < max)) return false;
        int rows = Math.min(2048, (int) Math.ceil((max - min) * 8));
        var crossings = new ArrayList<Crossing>();
        for (int row = 0; row < rows; row++) {
            float y = min + (max - min) * (row + .5f) / rows;
            crossings.clear();
            for (var edge : edges) {
                if ((edge.y > y) == (edge.v > y)) continue;
                float t = (y - edge.y) / (edge.v - edge.y);
                crossings.add(new Crossing(edge.x + t * (edge.u - edge.x), edge.v > edge.y ? 1 : -1));
            }
            crossings.sort(Comparator.comparingDouble(Crossing::x));
            int winding = 0;
            float last = 0;
            for (var hit : crossings) {
                // Ignore slivers within the flattening and coordinate quantization error.
                if (Math.abs(winding) > 1 && hit.x - last > 1f / 32) return true;
                winding += hit.step;
                last = hit.x;
            }
        }
        return false;
    }

    /// Decomposes the original 26.6 outline before enabling diagnostic oversampling.
    static boolean detect(FT_Outline outline) {
        var probe = new OutlineOverlap();
        var path = new PathFlattener();
        path.begin(1.0 / 64, 0, 0, 0, 1.0 / 64, 0, .003f, true, probe);
        try (var stack = MemoryStack.stackPush()) {
            var callbacks = FT_Outline_Funcs.calloc(stack)
                    .move_to((p, user) -> {
                        var v = FT_Vector.create(p);
                        path.moveTo(v.x(), v.y());
                        return 0;
                    })
                    .line_to((p, user) -> {
                        var v = FT_Vector.create(p);
                        path.lineTo(v.x(), v.y());
                        return 0;
                    })
                    .conic_to((a, p, user) -> {
                        var c = FT_Vector.create(a);
                        var v = FT_Vector.create(p);
                        path.quadTo(c.x(), c.y(), v.x(), v.y());
                        return 0;
                    })
                    .cubic_to((a, b, p, user) -> {
                        var c = FT_Vector.create(a);
                        var d = FT_Vector.create(b);
                        var v = FT_Vector.create(p);
                        path.cubicTo(c.x(), c.y(), d.x(), d.y(), v.x(), v.y());
                        return 0;
                    });
            try {
                if (FT_Outline_Decompose(outline, callbacks, 0) != 0) return false;
                path.finish();
                return probe.detected();
            } finally {
                callbacks.move_to().free();
                callbacks.line_to().free();
                callbacks.conic_to().free();
                callbacks.cubic_to().free();
            }
        }
    }
}
