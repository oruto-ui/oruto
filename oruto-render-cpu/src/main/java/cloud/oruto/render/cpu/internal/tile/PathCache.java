package cloud.oruto.render.cpu.internal.tile;

import cloud.oruto.scene.FillRule;
import cloud.oruto.scene.Path;
import cloud.oruto.scene.Stroke;
import cloud.oruto.scene.strips.StripRasterizer;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Bounded device-space coverage for repeated immutable path draws and clips.
@NotNullByDefault
final class PathCache {
    /// Maximum number of retained path and stroke identities.
    private static final int LIMIT = 2048;
    /// Bounds descriptor and alpha storage even when a frame contains large outlines.
    private static final int STRIPS = 1 << 17;
    /// Retained strip ranges independent of paint, clip masks and frame resources.
    private final StripRasterizer stored = new StripRasterizer();
    /// One-based chains indexed by immutable path identity and exact affine coefficients.
    private final int[] buckets = new int[LIMIT];
    /// Preceding entry in the same bucket, or zero.
    private int[] next = new int[64];
    /// Path, optional stroke and fill rule for each live range.
    private @Nullable Path[] paths = new Path[64];
    /// An absent stroke denotes a fill.
    private @Nullable Stroke[] strokes = new Stroke[64];
    /// Rule applied before coverage integration.
    private @Nullable FillRule[] rules = new FillRule[64];
    /// Exact forward matrices, including translation and subpixel phase.
    private double[] transforms = new double[64 * 6];
    /// Work windows used to clip edges before binning.
    private int[] windows = new int[64 * 4];
    /// Start offsets with one exclusive sentinel.
    private int[] offsets = new int[65];
    /// Ranges read or inserted by the preceding frame.
    private boolean[] live = new boolean[64];
    /// Whether any cacheable draw ran out of space in the preceding frame.
    private boolean full;
    /// Live entries.
    private int count;

    /// Evicts only cold paths when there is pressure, never while a frame is using them.
    void begin() {
        if (full) {
            int i = 0;
            while (i < count && live[i]) i++;
            if (i != count) compact();
            full = false;
        }
        Arrays.fill(live, 0, count, false);
    }

    /// Keeps entry metadata in the same order as the retained strip ranges.
    private void compact() {
        stored.retain(offsets, live, count);
        Arrays.fill(buckets, 0);
        int kept = 0;
        for (int i = 0; i < count; i++) {
            if (!live[i]) continue;
            int j = kept++;
            if (i != j) {
                paths[j] = paths[i];
                strokes[j] = strokes[i];
                rules[j] = rules[i];
                System.arraycopy(transforms, i * 6, transforms, j * 6, 6);
                System.arraycopy(windows, i * 4, windows, j * 4, 4);
                offsets[j + 1] = offsets[j] + (offsets[i + 1] - offsets[i]);
            }
            int slot = bucket(Objects.requireNonNull(paths[j]), transforms, j * 6);
            next[j] = buckets[slot];
            buckets[slot] = j + 1;
        }
        Arrays.fill(paths, kept, count, null);
        Arrays.fill(strokes, kept, count, null);
        count = kept;
    }

    /// Selects candidates. A hit still requires matching geometry, stroke, fill rule and window.
    private static int bucket(Path path, double[] matrix, int m) {
        int hash = System.identityHashCode(path);
        for (int j = m; j < m + 6; j++) hash = 31 * hash + Double.hashCode(matrix[j]);
        hash = (hash ^ (hash >>> 16)) * 0x9e3779b9;
        return (hash ^ (hash >>> 16)) & (LIMIT - 1);
    }

    /// Expands metadata only when new placements are encountered.
    private void grow() {
        int capacity = 2 * count;
        live = Arrays.copyOf(live, capacity);
        next = Arrays.copyOf(next, capacity);
        paths = Arrays.copyOf(paths, capacity);
        strokes = Arrays.copyOf(strokes, capacity);
        rules = Arrays.copyOf(rules, capacity);
        transforms = Arrays.copyOf(transforms, capacity * 6);
        windows = Arrays.copyOf(windows, capacity * 4);
        offsets = Arrays.copyOf(offsets, capacity + 1);
    }

    /// Appends coverage only on an exact geometry and work-window match.
    boolean restore(Path path, @Nullable Stroke stroke, FillRule rule, double[] matrix, int m,
                    int l, int t, int r, int b, StripRasterizer output) {
        for (int i = buckets[bucket(path, matrix, m)] - 1; i >= 0; i = next[i] - 1) {
            if (paths[i] != path || strokes[i] != stroke || rules[i] != rule) continue;
            int w = i * 4;
            if (windows[w] != l || windows[w + 1] != t || windows[w + 2] != r || windows[w + 3] != b) continue;
            if (!Arrays.equals(matrix, m, m + 6, transforms, i * 6, i * 6 + 6)) continue;
            live[i] = true;
            output.append(stored, offsets[i], offsets[i + 1]);
            return true;
        }
        return false;
    }

    /// Retains only small immutable inputs and their bounded coverage.
    void store(Path path, @Nullable Stroke stroke, FillRule rule, double[] matrix, int m,
               int l, int t, int r, int b, StripRasterizer source, int first) {
        int n = source.size() - first;
        if (n == 0 || n > STRIPS / 4 || path.verbCount() > 1024 || (stroke != null && stroke.dashCount() > 128)) return;
        if (count == LIMIT || stored.size() + n > STRIPS) {
            full = true;
            return;
        }
        if (count == paths.length) grow();
        int slot = bucket(path, matrix, m);
        int i = count++;
        next[i] = buckets[slot];
        buckets[slot] = i + 1;
        live[i] = true;
        paths[i] = path;
        strokes[i] = stroke;
        rules[i] = rule;
        System.arraycopy(matrix, m, transforms, i * 6, 6);
        int w = i * 4;
        windows[w] = l;
        windows[w + 1] = t;
        windows[w + 2] = r;
        windows[w + 3] = b;
        stored.append(source, first, source.size());
        offsets[count] = stored.size();
    }
}
