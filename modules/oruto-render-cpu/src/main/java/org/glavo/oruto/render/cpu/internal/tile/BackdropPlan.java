package org.glavo.oruto.render.cpu.internal.tile;

import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;

/// Propagates changes forward in paint order and sample requirements in reverse.
@NotNullByDefault
final class BackdropPlan {
    /// Device bounds and sample radius of each effect in paint order.
    private int[] left = new int[8], top = new int[8], right = new int[8], bottom = new int[8], reach = new int[8];
    /// Index of the matching end for each backdrop layer.
    private int[] end = new int[8];
    /// Chain of enclosing backdrop layers, independent of ordinary layers and clips.
    private int[] parent = new int[8];
    /// Innermost backdrop layer of the preceding effect.
    private int enclosing;
    /// Active effect count.
    private int count;
    /// Expansion around each dirty tile.
    private int[] margin = new int[0];
    /// Top-left tile of each shared filtering rectangle, or -1 until assigned.
    private int[] owner = new int[0];
    /// Width and height in tiles, packed into two nibbles at the rectangle origin.
    private byte[] extent = new byte[0];
    /// A small set of filtered rectangles can be tested directly against each command.
    private static final int MAX_WINDOWS = 16;
    /// Left, top, right, bottom and output owner of each shared sampling window.
    private final int[] windows = new int[5 * MAX_WINDOWS];
    /// Number of directly indexed windows, zero for unfiltered or densely filtered frames.
    int windowCount;
    /// Physical dimensions and maximum useful radius.
    private int width, height, limit;
    /// Initial or propagated damage in physical pixels before rounding to whole tiles.
    double x0, y0, x1, y1;

    /// Whether command bounds identified any backdrop reads.
    boolean hasEffects() { return count != 0; }

    /// Drops the preceding frame's effect list.
    void reset(int width, int height) {
        count = windowCount = 0;
        enclosing = -1;
        this.width = width;
        this.height = height;
        limit = Math.max(width, height);
    }

    /// Registers a lens or the blurred backdrop at the beginning of an isolated layer.
    void add(Commands t, int i, int l, int a, int r, int b) {
        if (count == left.length) {
            int n = count * 2;
            left = Arrays.copyOf(left, n);
            top = Arrays.copyOf(top, n);
            right = Arrays.copyOf(right, n);
            bottom = Arrays.copyOf(bottom, n);
            reach = Arrays.copyOf(reach, n);
            end = Arrays.copyOf(end, n);
            parent = Arrays.copyOf(parent, n);
        }
        boolean layer = t.kind(i) == CommandTable.LAYER;
        int h = layer
                ? (int) Math.min(limit, Blender.requiredBlurHalo(t.radius[i], false))
                : t.radius[i];
        while (enclosing >= 0 && end[enclosing] <= i) enclosing = parent[enclosing];
        // A descendant filter may sample the isolated backdrop outside its enclosing mask.
        for (int j = enclosing; j >= 0; j = parent[j]) {
            left[j] = Math.max(0, left[j] - h);
            top[j] = Math.max(0, top[j] - h);
            right[j] = (int) Math.min(width, (long) right[j] + h);
            bottom[j] = (int) Math.min(height, (long) bottom[j] + h);
        }
        left[count] = Math.max(0, l);
        top[count] = Math.max(0, a);
        right[count] = Math.min(width, r);
        bottom[count] = Math.min(height, b);
        if (layer) {
            end[count] = t.last[i];
            parent[count] = enclosing;
            enclosing = count;
        }
        reach[count++] = h;
    }

    /// Adds only changed samples that can reach the output of each successive filter.
    void propagate(TileBins bins) {
        if (count == 0) return;
        if (bins.single) {
            propagateRect();
            bins.markPixels(x0, y0, x1, y1);
        } else {
            for (int i = 0; i < count && !bins.fullFrame; i++) {
                // Only earlier effects feed this pass. Its own newly marked tiles must not feed back.
                int inputs = bins.dirtyCount;
                long h = reach[i];
                for (int j = 0; j < inputs; j++) {
                    int tile = bins.dirtyTiles[j];
                    long x = (tile % bins.pitch) * 32L, y = (tile / bins.pitch) * 32L;
                    long l = Math.max(left[i], x - h), r = Math.min(right[i], x + 32 + h);
                    long a = Math.max(top[i], y - h), b = Math.min(bottom[i], y + 32 + h);
                    if (l < r && a < b) bins.markPixels(l, a, r, b);
                }
            }
        }
        bins.rebuildDirtyList();
    }

    /// Preserves the original sub-tile sample bounds for a single change.
    private void propagateRect() {
        for (int i = 0; i < count; i++) {
            int h = reach[i];
            double l = Math.max(left[i], x0 - h), r = Math.min(right[i], x1 + h);
            double a = Math.max(top[i], y0 - h), b = Math.min(bottom[i], y1 + h);
            if (l >= r || a >= b) continue;
            x0 = Math.min(x0, l);
            x1 = Math.max(x1, r);
            y0 = Math.min(y0, a);
            y1 = Math.max(y1, b);
        }
    }

    /// Bounds the union of input windows for a conservative, tile-aligned output rectangle.
    void inputs(int l, int a, int r, int b) {
        x0 = Math.min(width, l * 32.0);
        y0 = Math.min(height, a * 32.0);
        x1 = Math.min(width, r * 32.0);
        y1 = Math.min(height, b * 32.0);
        for (int i = count - 1; i >= 0; i--) {
            if (x0 >= right[i] || x1 <= left[i] || y0 >= bottom[i] || y1 <= top[i]) continue;
            x0 = Math.max(0, x0 - reach[i]);
            x1 = Math.min(width, x1 + reach[i]);
            y0 = Math.max(0, y0 - reach[i]);
            y1 = Math.min(height, y1 + reach[i]);
        }
    }

    /// Extends only tiles that sample filter output. Returns the radius for a dense tile search.
    int prepare(TileBins bins) {
        if (count == 0) return 0;
        if (margin.length < bins.head.length) margin = new int[bins.head.length];
        if (bins.fullFrame) Arrays.fill(margin, 0, bins.dirtyCount, 0);
        else for (int i = 0; i < bins.dirtyCount; i++) margin[bins.dirtyTiles[i]] = 0;
        int max = 0;
        for (int i = count - 1; i >= 0; i--) {
            int l = Math.max(bins.left, (int) (((long) left[i] - max) >> 5));
            int r = Math.min(bins.right, (int) (((long) right[i] + max + 31) >> 5));
            int a = Math.max(bins.top, (int) (((long) top[i] - max) >> 5));
            int b = Math.min(bins.bottom, (int) (((long) bottom[i] + max + 31) >> 5));
            for (int y = a; y < b; y++) {
                for (int x = l; x < r; x++) {
                    int tile = y * bins.pitch + x;
                    if (!bins.isDirty(tile)) continue;
                    long h = margin[tile];
                    if (x * 32 - h >= right[i] || x * 32 + h + 32 <= left[i]
                            || y * 32 - h >= bottom[i] || y * 32 + h + 32 <= top[i]) continue;
                    margin[tile] = (int) Math.min(limit, h + reach[i]);
                    max = Math.max(max, margin[tile]);
                }
            }
        }
        if (max == 0) return 0;
        group(bins);
        if (windowCount <= MAX_WINDOWS) return 0;
        // A dense set is cheaper to search by neighboring output tiles.
        windowCount = 0;
        return max;
    }

    /// Each owner composites the union of its members' input windows exactly once.
    void insert(TileBins bins, int command, int l, int a, int r, int b) {
        for (int k = 0; k < 5 * windowCount; k += 5) {
            if (windows[k] < r && windows[k + 1] < b && windows[k + 2] > l && windows[k + 3] > a) {
                bins.prepend(windows[k + 4], command);
            }
        }
    }

    /// Shares halo reads and filter passes only across contiguous outputs with equal reach.
    private void group(TileBins bins) {
        if (owner.length < margin.length) {
            owner = new int[margin.length];
            extent = new byte[margin.length];
        }
        int pitch = bins.pitch;
        if (bins.fullFrame) Arrays.fill(owner, 0, bins.dirtyCount, -1);
        else for (int i = 0; i < bins.dirtyCount; i++) owner[bins.dirtyTiles[i]] = -1;
        for (int y = bins.top; y < bins.bottom; y++) {
            for (int x = bins.left; x < bins.right; x++) {
                int tile = y * pitch + x, h = margin[tile];
                if (!bins.isDirty(tile) || h == 0 || owner[tile] >= 0) continue;
                int limit = h < 16 ? 2 : h < 64 ? 4 : 8;
                int cols = 1, rows = 1;
                while (cols < limit && x + cols < bins.right && bins.isDirty(tile + cols)
                        && bins.sameRegion(tile, tile + cols) && owner[tile + cols] < 0 && margin[tile + cols] == h)
                    cols++;
                outer: while (rows < limit && y + rows < bins.bottom) {
                    int row = tile + rows * pitch;
                    for (int i = row; i < row + cols; i++) {
                        if (!bins.isDirty(i) || !bins.sameRegion(tile, i) || owner[i] >= 0 || margin[i] != h) break outer;
                    }
                    rows++;
                }
                if (windowCount < MAX_WINDOWS) {
                    int k = windowCount * 5;
                    windows[k] = x * 32 - h;
                    windows[k + 1] = y * 32 - h;
                    windows[k + 2] = (int) Math.min(width, (x + cols) * 32L + h);
                    windows[k + 3] = (int) Math.min(height, (y + rows) * 32L + h);
                    windows[k + 4] = tile;
                }
                windowCount++;
                extent[tile] = (byte) (cols | (rows << 4));
                for (int j = 0; j < rows; j++) {
                    int row = tile + j * pitch;
                    Arrays.fill(owner, row, row + cols, tile);
                }
            }
        }
    }

    /// Returns the tile responsible for compositing this output.
    int owner(int tile) {
        return margin(tile) == 0 ? tile : owner[tile];
    }

    /// Nominal central output width at a work rectangle's top-left tile.
    int width(int tile) {
        return margin(tile) == 0 ? 32 : (extent[tile] & 15) * 32;
    }

    /// Nominal central output height at a work rectangle's top-left tile.
    int height(int tile) {
        return margin(tile) == 0 ? 32 : ((extent[tile] & 255) >>> 4) * 32;
    }

    /// Returns zero on frames without filters, even after reuse of the workspace.
    int margin(int tile) {
        return count == 0 ? 0 : margin[tile];
    }
}
