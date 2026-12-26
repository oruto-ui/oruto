package cloud.oruto.render.cpu.internal.tile;

import cloud.oruto.scene.FillRule;
import cloud.oruto.scene.Path;
import cloud.oruto.scene.Stroke;
import cloud.oruto.scene.strips.StripRasterizer;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Bounded device-space coverage for repeated immutable path draws and clips.
@NotNullByDefault
final class PathCache {
    /// Maximum number of retained path and stroke identities.
    private static final int LIMIT = 256;
    /// Bounds descriptor and alpha storage even when a frame contains large outlines.
    private static final int STRIPS = 1 << 17;
    /// Retained strip ranges independent of paint, clip masks and frame resources.
    private final StripRasterizer stored = new StripRasterizer();
    /// Path, optional stroke and fill rule for each live range.
    private final @Nullable Path[] paths = new Path[LIMIT];
    /// An absent stroke denotes a fill.
    private final @Nullable Stroke[] strokes = new Stroke[LIMIT];
    /// Rule applied before coverage integration.
    private final @Nullable FillRule[] rules = new FillRule[LIMIT];
    /// Exact forward matrices, including translation and subpixel phase.
    private final double[] transforms = new double[LIMIT * 6];
    /// Work windows used to clip edges before binning.
    private final int[] windows = new int[LIMIT * 4];
    /// Start offsets with one exclusive sentinel.
    private final int[] offsets = new int[LIMIT + 1];
    /// Live entries.
    private int count;

    /// Appends coverage only on an exact geometry and work-window match.
    boolean restore(Path path, @Nullable Stroke stroke, FillRule rule, double[] matrix, int m,
                    int l, int t, int r, int b, StripRasterizer output) {
        for (int i = count - 1; i >= 0; i--) {
            if (paths[i] != path || strokes[i] != stroke || rules[i] != rule) continue;
            int w = i * 4;
            if (windows[w] != l || windows[w + 1] != t || windows[w + 2] != r || windows[w + 3] != b) continue;
            if (!Arrays.equals(matrix, m, m + 6, transforms, i * 6, i * 6 + 6)) continue;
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
            Arrays.fill(paths, 0, count, null);
            Arrays.fill(strokes, 0, count, null);
            stored.reset();
            count = 0;
        }
        int i = count++;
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
