package org.glavo.oruto.font.internal.hint;

import org.jetbrains.annotations.NotNullByDefault;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.font.internal.hint.FixedMath.*;

/// Caller-owned glyph workspace. Coordinates cross the VM boundary in 26.6 units.
@NotNullByDefault
public final class TrueTypeHintState {
    /// Reusable program state and point zones.
    private final TrueTypeEngine engine = new TrueTypeEngine();
    /// Prepared values retained only while decoding this glyph.
    private @Nullable HintingSizeSnapshot snapshot;
    /// Four horizontal and vertical metric coordinates per recursion level.
    private final int[] metrics;
    /// Corresponding design coordinates for simple glyph distance measurements.
    private final int[] design;
    /// Whether the last explicit request committed device coordinates.
    public boolean fitted;
    /// Whether any child outline had to be restored from unhinted points.
    public boolean componentFallback;
    /// Whether the last local program failed before its effects could be committed.
    public boolean discarded;
    /// Whether any component has a program.
    public boolean instructed;
    /// Whether the emitted outline has already been shifted by the left phantom origin.
    public boolean originApplied;
    /// Horizontal advance of the top-level glyph in 26.6 pixels.
    private int advance26Dot6;

    /// Reserves metric storage for the decoder's bounded component stack.
    public TrueTypeHintState(int depth) {
        metrics = new int[depth * 4];
        design = new int[depth * 4];
    }

    /// Starts a fresh glyph with a shared step budget for its components.
    void begin(TrueTypeLimits limits, HintingSizeSnapshot size) {
        snapshot = size;
        componentFallback = instructed = originApplied = false;
        advance26Dot6 = 0;
        var e = engine;
        e.configure(limits, size.cvt.length);
        e.inGlyph = true;
        e.axes = size.axes;
        e.coords = size.coords;
        e.scale = size.scale;
        e.ppem = (size.size + 32) >> 6;
        e.functions = size.functions;
        e.instructions = size.instructions;
        e.remaining = TrueTypeLimits.MAX_GLYPH_STEPS;
    }

    /// Scales raster points without executing instructions or rounding component offsets to pixels.
    public void beginUnhinted(int scale) {
        snapshot = null;
        componentFallback = instructed = fitted = originApplied = false;
        advance26Dot6 = 0;
        engine.scale = scale;
    }

    /// Converts integral font units to 26.6 pixels.
    public int scale(int value) { return scaleFUnit(value, engine.scale); }

    /// Sets the original phantom coordinates before component substitution.
    public void metrics(int depth, int left, int right, int top, int bottom) {
        int p = depth * 4;
        design[p] = left;
        metrics[p] = scale(left);
        design[p + 1] = right;
        metrics[p + 1] = scale(right);
        design[p + 2] = top;
        metrics[p + 2] = scale(top);
        design[p + 3] = bottom;
        metrics[p + 3] = scale(bottom);
        if (depth == 0) {
            advance26Dot6 = snapshot == null ? metrics[p + 1] - metrics[p]
                    : snapshot.defaults.compat()
                    ? (((metrics[p + 1] - metrics[p]) + 32) & ~63)
                    : ((metrics[p + 1] + 32) & ~63) - ((metrics[p] + 32) & ~63);
        }
    }

    /// Takes the child's phantom points for USE_MY_METRICS.
    public void inherit(int depth) {
        System.arraycopy(metrics, depth * 4 + 4, metrics, depth * 4, 4);
        System.arraycopy(design, depth * 4 + 4, design, depth * 4, 4);
    }

    /// Rounds a component translation on the axes eligible for grid fitting.
    public int offset(int value, boolean round, boolean horizontal) {
        int scaled = scale(value);
        return round && snapshot != null && (!horizontal || !snapshot.defaults.compat())
                ? (scaled + 32) & ~63 : scaled;
    }

    /// Opens a component-local point range with room for the phantom points.
    public void prepare(int base, int count, int[] ends, int contour, int paths) {
        var z = engine.glyph;
        z.resize(count + 4, paths);
        for (int c = 0; c < paths; c++) z.ends[c] = ends[contour + c] - base;
    }

    /// Loads integral design units or pre-scaled composite positions.
    public void point(int i, int x, int y, int flag, boolean composite) {
        engine.glyph.set(i, x, y, composite ? x : scale(x), composite ? y : scale(y), flag);
    }

    /// Rounds design coordinates independently of the 26.6 variation coordinates used for scaling.
    public void variedPoint(int i, double x, double y, int flag) {
        int sx = scale((int) Math.floor(x * 64 + .5)), sy = scale((int) Math.floor(y * 64 + .5));
        engine.glyph.set(i, (int) Math.floor(x + .5), (int) Math.floor(y + .5),
                (sx + 32) >> 6, (sy + 32) >> 6, flag);
    }

    /// Applies the local program and returns the horizontal origin for final placement.
    public int fit(MemorySegment data, long pos, int length, int depth, boolean composite) {
        var e = engine;
        discarded = false;
        @Nullable var size = snapshot;
        // Unhinted masks must share the pen origin used by design-space ink bounds.
        if (size == null) {
            if (depth == 0) advance26Dot6 = metrics[1] - metrics[0];
            return 0;
        }
        var z = e.glyph;
        int m = depth * 4, n = z.count - 4;
        for (int i = 0; i < 4; i++) {
            int v = metrics[m + i], x = i < 2 ? v : 0, y = i >= 2 ? v : 0;
            int unit = composite ? v : design[m + i];
            z.set(n + i, i < 2 ? unit : 0, i >= 2 ? unit : 0, x, y, 0);
            z.x[n + i] = (x + 32) & ~63;
            z.y[n + i] = (y + 32) & ~63;
        }
        if (length > 0) {
            instructed = true;
            e.charge((size.storage.length + size.cvt.length + e.limits.twilight()) / 32);
            System.arraycopy(size.storage, 0, e.storage, 0, size.storage.length);
            System.arraycopy(size.cvt, 0, e.cvt, 0, size.cvt.length);
            e.twilight.clear(e.limits.twilight());
            e.g.copyFrom(size.defaults, composite);
            try {
                e.run(data, pos, length);
            } catch (HintFailure failure) {
                if (failure != HintFailure.MISSING_CALL || depth == 0 || composite) throw failure;
                // The next program restores its own graphics state, storage, CVT and twilight points.
                e.discardProgram();
                componentFallback = discarded = true;
                return 0;
            }
        }
        if (!size.defaults.compat()) {
            metrics[m] = z.x[n];
            metrics[m + 1] = z.x[n + 1];
            metrics[m + 2] = z.y[n + 2];
            metrics[m + 3] = z.y[n + 3];
        }
        if (depth == 0) {
            advance26Dot6 = size.defaults.compat()
                    ? (((metrics[m + 1] - metrics[m]) + 32) & ~63)
                    : (z.x[n + 1] - z.x[n]);
        }
        return depth == 0 ? metrics[m] : 0;
    }

    /// Returns the top-level horizontal advance in 26.6 pixels.
    public int horizontalAdvance() { return advance26Dot6; }

    /// Fitted horizontal coordinate in 26.6 pixels.
    public int x(int i) { return engine.glyph.x[i]; }

    /// Fitted vertical coordinate in 26.6 pixels.
    public int y(int i) { return engine.glyph.y[i]; }

    /// Curve membership after any FLIP instructions.
    public byte flag(int i) { return (byte) (engine.glyph.flags[i] & Zone.ON); }

    /// Detaches the scratch from borrowed table views.
    public void release() {
        snapshot = null;
        engine.release();
    }
}
