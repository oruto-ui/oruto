package org.glavo.oruto.font;

import org.glavo.oruto.font.internal.hint.*;

import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.font.internal.Bytes.*;

/// Growable scratch for one active outline. Use separate instances for concurrent or nested calls.
@NotNullByDefault
public final class GlyphOutlineScratch {
    /// TrueType light fitting workspace, initialized on demand.
    @Nullable LightHinter lightHinter;
    /// Glyph supplying the horizontal bearing for automatic fitting.
    int lightSource;
    /// Header minimum plus the left phantom point's variation delta.
    int lightLeft;
    /// Allocated on first use of TrueType device coordinates.
    @Nullable TrueTypeHintState hintState;
    /// Allocated on first use of compact outlines.
    @Nullable CFF cff;
    /// Private dictionary and charstring hints for compact outlines.
    @Nullable CFFHintMap cffHints;
    /// Unscaled X coordinates in component order.
    float[] xs = new float[64];
    /// Unscaled Y coordinates in component order.
    float[] ys = new float[64];
    /// Point flags, including the on-curve bit.
    byte[] flags = new byte[64];
    /// Inclusive contour ends.
    int[] endPts = new int[16];
    /// Maximum active component chain length including the root.
    static final int MAX_DEPTH = 17;
    /// Active component chain including the top-level glyph.
    final int[] stack = new int[MAX_DEPTH];
    /// The current TrueType glyph or one of its components declares overlapping contours.
    boolean overlap;
    /// Live points, contours and component visits.
    int points, contours, visits;
    /// Parent component offsets survive recursive child decoding.
    private Gvar.@Nullable Work @Nullable [] variation;
    /// Lazily allocates only the depths used by variable glyphs.
    Gvar.Work work(int depth) {
        if (variation == null) variation = new Gvar.Work[stack.length];
        @Nullable var level = variation[depth];
        if (level == null) variation[depth] = level = new Gvar.Work();
        return level;
    }

    /// Starts with space for a small outline.
    public GlyphOutlineScratch() {
    }

    /// Reserves validated point and contour counts before decoding a component.
    void reserve(int n, int paths) {
        require(points + n <= 65536 && contours + paths <= 65536);
        if (points + n > xs.length) {
            int capacity = Math.max(xs.length * 2, points + n);
            xs = Arrays.copyOf(xs, capacity);
            ys = Arrays.copyOf(ys, capacity);
            flags = Arrays.copyOf(flags, capacity);
        }
        if (contours + paths > endPts.length) {
            endPts = Arrays.copyOf(endPts, Math.max(endPts.length * 2, contours + paths));
        }
    }

    /// Applies scale only after all point matching and component transforms.
    void replay(float sx, float sy, GlyphOutlineSink sink) {
        int first = 0;
        for (int c = 0; c < contours; c++) {
            int last = endPts[c], start = first, end = last;
            float x, y;
            if ((flags[first] & 1) != 0) {
                x = xs[first];
                y = ys[first];
                start++;
            } else if ((flags[last] & 1) != 0) {
                x = xs[last];
                y = ys[last];
                end--;
            } else {
                x = (xs[first] + xs[last]) / 2;
                y = (ys[first] + ys[last]) / 2;
            }
            sink.moveTo(x * sx, y * sy);
            boolean pending = false;
            float cx = 0, cy = 0;
            for (int i = start; i <= end; i++) {
                float px = xs[i], py = ys[i];
                if ((flags[i] & 1) == 0) {
                    if (pending) sink.quadTo(cx * sx, cy * sy, (cx + px) / 2 * sx, (cy + py) / 2 * sy);
                    cx = px;
                    cy = py;
                    pending = true;
                } else if (pending) {
                    sink.quadTo(cx * sx, cy * sy, px * sx, py * sy);
                    pending = false;
                } else {
                    sink.lineTo(px * sx, py * sy);
                }
            }
            if (pending) sink.quadTo(cx * sx, cy * sy, x * sx, y * sy);
            sink.closePath();
            first = last + 1;
        }
    }
}
