package org.glavo.oruto.render.cpu.internal.tile;

import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.SubpixelLayout;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.render.cpu.internal.tile.CommandTable.*;

/// Reverse insertion yields paint-ordered index chains for each dirty tile.
@NotNullByDefault
final class TileBins {
    /// Per-tile chain head.
    int[] head = new int[64];
    /// True if the first command overwrites the entire tile with an opaque paint.
    boolean[] covered = new boolean[64];
    /// Live entries retained across all selected tiles.
    private int used;
    /// Commands use nonnegative indices. A complemented index denotes a compact mesh face.
    int[] index = new int[256], next = new int[256];
    /// Tile grid pitch and dirty rectangle in tile units.
    int pitch, left, top, right, bottom;
    /// Number of tile rows.
    int rows;
    /// Row-major membership for partial updates.
    long[] dirtyBits = new long[4];
    /// Selected tiles in row-major or transfer order after filter propagation.
    int[] dirtyTiles = new int[64];
    /// Region identities needed only for shared backdrop windows.
    private int[] tileRegion = new int[0];
    /// Whether grouping must stop at a transfer boundary.
    private boolean hasRegionPartition;
    /// Whether a dense frame is being visited in region order.
    boolean regionOrder;
    /// Total entries populated in {@link #dirtyTiles} when {@link #regionOrder} is active.
    private int regionTileCount;
    /// Number of selected outputs.
    int dirtyCount;
    /// All tiles can be visited without consulting membership.
    boolean fullFrame;
    /// Single-rectangle updates retain sub-tile filter precision.
    boolean single;
    /// Preserve sub-tile damage on reduced-precision displays.
    boolean packed;
    /// Exact clips for packed output.
    IntDamageRegion packedDamage = IntDamageRegion.EMPTY;
    /// Current physical extent for clipping.
    private int width, height;
    /// Sampling requirements in physical pixels.
    final BackdropPlan backdrop = new BackdropPlan();
    /// Per-command physical limits including all enclosing clips.
    private int[] cmdL = new int[64], cmdT = new int[64], cmdR = new int[64], cmdB = new int[64];
    /// Indices of enclosing clips, with the root viewport at depth zero.
    private int[] clips = new int[16];

    /// Tests membership in the current selection.
    boolean isDirty(int tile) {
        return fullFrame || (dirtyBits[tile >>> 6] & (1L << tile)) != 0;
    }

    /// Adds one tile without duplicating already selected work.
    void markDirtyTile(int tile) {
        if (isDirty(tile)) return;
        dirtyBits[tile >>> 6] |= 1L << tile;
        if (dirtyCount == dirtyTiles.length) dirtyTiles = Arrays.copyOf(dirtyTiles, dirtyCount * 2);
        dirtyTiles[dirtyCount++] = tile;
        fullFrame = dirtyCount == pitch * rows;
    }

    /// Adds a clamped half-open range in tile coordinates.
    void markTileRect(int l, int a, int r, int b) {
        if (fullFrame || l >= r || a >= b) return;
        left = Math.min(left, l);
        top = Math.min(top, a);
        right = Math.max(right, r);
        bottom = Math.max(bottom, b);
        for (int y = a; y < b; y++) {
            for (int x = l; x < r; x++) markDirtyTile(y * pitch + x);
        }
    }

    /// Restores row-major order without scanning clean tiles.
    void rebuildDirtyList() {
        if (dirtyCount == 0) left = top = right = bottom = 0;
        else if (!fullFrame) Arrays.sort(dirtyTiles, 0, dirtyCount);
    }

    /// Selects a single logical rectangle.
    void select(Commands t, float scale, @Nullable Rect damage) {
        select(t, scale, damage == null ? null : DamageRegion.of(damage));
    }

    /// Selects dirty outputs including horizontal LCD fringes.
    void select(Commands t, float scale, @Nullable DamageRegion damage) {
        hasRegionPartition = regionOrder = false;
        regionTileCount = 0;
        pitch = Math.ceilDiv(t.width, 32);
        rows = Math.ceilDiv(t.height, 32);
        int size = Math.multiplyExact(rows, pitch);
        if (size > head.length) {
            head = new int[size];
            covered = new boolean[size];
        }
        width = t.width;
        height = t.height;
        packedDamage = IntDamageRegion.EMPTY;
        backdrop.reset(t.width, t.height);
        single = damage != null && damage.size() == 1;
        fullFrame = damage == null;
        if (damage == null) {
            left = top = 0;
            right = pitch;
            bottom = rows;
            dirtyCount = size;
            return;
        }
        int words = Math.ceilDiv(size, 64);
        if (dirtyBits.length < words) dirtyBits = new long[words];
        else Arrays.fill(dirtyBits, 0, words, 0L);
        left = pitch;
        top = rows;
        right = bottom = dirtyCount = 0;
        int fringe = t.order != SubpixelLayout.NONE && scale < 1.5f ? 1 : 0;
        for (var rect : damage.rects()) {
            double l = rect.x() * (double) scale - fringe, a = rect.y() * (double) scale;
            double r = rect.maxX() * (double) scale + fringe, b = rect.maxY() * (double) scale;
            if (single) {
                backdrop.x0 = l;
                backdrop.y0 = a;
                backdrop.x1 = r;
                backdrop.y1 = b;
            }
            markPixels(l, a, r, b);
        }
        rebuildDirtyList();
    }

    /// Rounds physical changes outward to whole output tiles.
    void markPixels(double l, double a, double r, double b) {
        if (packed) {
            int x = Math.clamp((int) Math.floor(l), 0, width), y = Math.clamp((int) Math.floor(a), 0, height);
            int endX = Math.clamp((int) Math.ceil(r), 0, width), endY = Math.clamp((int) Math.ceil(b), 0, height);
            if (x >= endX || y >= endY) return;
            packedDamage = packedDamage.union(new IntRect(x, y, endX - x, endY - y));
        }
        markTileRect(Math.clamp((int) Math.floor(l / 32), 0, pitch), Math.clamp((int) Math.floor(a / 32), 0, rows),
                Math.clamp((int) Math.ceil(r / 32), 0, pitch), Math.clamp((int) Math.ceil(b / 32), 0, rows));
    }

    /// Matches each push and pop to identical limits, even for isolated child content.
    private void bounds(Commands t) {
        if (t.count > cmdL.length) {
            int cap = Math.max(t.count, cmdL.length * 2);
            cmdL = new int[cap];
            cmdT = new int[cap];
            cmdR = new int[cap];
            cmdB = new int[cap];
        }
        int depth = 0, layer = 0;
        for (int i = 0; i < t.count; i++) {
            int tag = t.kind(i), clip = clips[depth];
            int l = depth == 0 ? 0 : cmdL[clip], r = depth == 0 ? t.width : cmdR[clip];
            int a = depth == 0 ? 0 : cmdT[clip], b = depth == 0 ? t.height : cmdB[clip];
            if (tag <= CLIP || tag == HOLE_CLEAR) {
                l = Math.max(l, t.left[i]);
                r = Math.min(r, t.right[i]);
                a = Math.max(a, t.top[i]);
                b = Math.min(b, t.bottom[i]);
            }
            cmdL[i] = l;
            cmdR[i] = r;
            cmdT[i] = a;
            cmdB[i] = b;
            if (tag == CLIP) {
                if (++depth == clips.length) clips = Arrays.copyOf(clips, depth * 2);
                clips[depth] = i;
            } else if (tag == UNCLIP) {
                depth--;
            } else if (tag == END) {
                layer--;
            } else if (tag == GLASS || tag == LAYER) {
                if (t.radius[i] > 0) {
                    // Inside an isolated layer the parent clip applies only at composite time.
                    if (layer == 0) backdrop.add(t, i, l, a, r, b);
                    else if (tag == LAYER && !t.has(i, INSET)) backdrop.add(t, i, 0, 0, t.width, t.height);
                    else {
                        int box = tag == GLASS ? i : i - 1;
                        backdrop.add(t, i, t.left[box], t.top[box], t.right[box], t.bottom[box]);
                    }
                }
                if (tag == LAYER) layer++;
            }
        }
    }

    /// Whether the initial damage omits at least one output tile.
    boolean partial() {
        return !fullFrame;
    }

    /// Bounds all selected tiles and their inputs before preparing expensive geometry and resources.
    void plan(Commands t) {
        bounds(t);
        backdrop.propagate(this);
        backdrop.inputs(left, top, right, bottom);
    }

    /// Finalizes dirty tile membership before partitioning or building command chains.
    void propagate(Commands t, boolean partial) {
        bounds(t);
        if (partial) backdrop.propagate(this);
    }

    /// Whether a single compositor may write both tiles.
    boolean sameRegion(int a, int b) {
        return !hasRegionPartition || tileRegion[a] == tileRegion[b];
    }

    /// Disjoint tile-aligned transfers directly define consecutive slices of the work list.
    /// Full-width transfers must initialize even the unchanged pixels between dirty tiles.
    void assignRegions(@Unmodifiable List<IntRect> regions, int[] starts, int[] ends) {
        if (regions.isEmpty()) return;
        if (fullFrame && regions.size() == 1) {
            starts[0] = 0;
            ends[0] = dirtyCount;
            return;
        }
        regionOrder = true;
        hasRegionPartition = regions.size() > 1 && backdrop.hasEffects();
        if (hasRegionPartition) {
            if (tileRegion.length < pitch * rows) tileRegion = new int[pitch * rows];
            Arrays.fill(tileRegion, 0, pitch * rows, -1);
        }
        int count = 0;
        for (int k = 0; k < regions.size(); k++) {
            var rect = regions.get(k);
            int l = rect.x() / 32, r = Math.ceilDiv(rect.right(), 32);
            int a = rect.y() / 32, b = Math.ceilDiv(rect.bottom(), 32);
            if (!fullFrame) markTileRect(l, a, r, b);
            starts[k] = count;
            count += (r - l) * (b - a);
            ends[k] = count;
        }
        if (dirtyTiles.length < count) dirtyTiles = new int[count];
        regionTileCount = count;
        for (int k = 0; k < regions.size(); k++) {
            var rect = regions.get(k);
            int index = starts[k];
            for (int y = rect.y() / 32; y < Math.ceilDiv(rect.bottom(), 32); y++) {
                for (int x = rect.x() / 32; x < Math.ceilDiv(rect.right(), 32); x++) {
                    int tile = y * pitch + x;
                    dirtyTiles[index++] = tile;
                    if (hasRegionPartition) tileRegion[tile] = k;
                }
            }
        }
    }

    /// Adds each command only where it contributes to the output or to a needed backdrop.
    void build(Commands t) {
        int max = backdrop.prepare(this);
        if (fullFrame) {
            Arrays.fill(head, 0, dirtyCount, -1);
            Arrays.fill(covered, 0, dirtyCount, false);
        } else {
            int listCount = regionOrder ? regionTileCount : dirtyCount;
            for (int k = 0; k < listCount; k++) {
                int tile = dirtyTiles[k];
                head[tile] = -1;
                covered[tile] = false;
            }
        }
        used = 0;
        int scope = 0;
        for (int i = t.count - 1; i >= 0; i--) {
            int kind = t.kind(i);
            // Cut only between root-level draws so no clip or layer can be left unpaired.
            if (kind == END || kind == UNCLIP) scope++;
            if (kind == LAYER || kind == CLIP) scope--;
            boolean opaque = scope == 0 && ((kind == BOX && t.first[i] < 0 && t.border[i] == 0
                    && t.scale[i] > 0 && t.paint[i].opaque()) || kind == HOLE_CLEAR);
            if (kind == MESH) {
                for (int p = t.last[i] - 8; p >= t.first[i]; p -= 8) {
                    add(t, ~p, Math.max(t.faces[p + 4], cmdL[i]), Math.max(t.faces[p + 5], cmdT[i]),
                            Math.min(t.faces[p + 6], cmdR[i]), Math.min(t.faces[p + 7], cmdB[i]), max, false);
                }
            } else {
                add(t, i, cmdL[i], cmdT[i], cmdR[i], cmdB[i], max, opaque);
            }
        }
    }

    /// Prepends a command to one independent output region.
    void prepend(int tile, int i) {
        if (used == index.length) {
            index = Arrays.copyOf(index, used * 2);
            next = Arrays.copyOf(next, used * 2);
        }
        index[used] = i;
        next[used] = head[tile];
        head[tile] = used++;
    }

    /// Inserts one command or triangle into the intersecting tile chains.
    private void add(Commands t, int i, int x0, int y0, int x1, int y1, int max, boolean opaque) {
        if (backdrop.windowCount > 0) backdrop.insert(this, i, x0, y0, x1, y1);
        int l = Math.max(left, (int) (((long) x0 - max) >> 5));
        int r = Math.min(right, (int) (((long) x1 + max + 31) >> 5));
        int a = Math.max(top, (int) (((long) y0 - max) >> 5));
        int b = Math.min(bottom, (int) (((long) y1 + max + 31) >> 5));
        if (l >= r || a >= b) return;
        for (int y = a; y < b; y++) {
            for (int x = l; x < r; x++) {
                int tile = y * pitch + x;
                if (!isDirty(tile) || covered[tile]) continue;
                long h = backdrop.margin(tile);
                if (max == 0) {
                    if (h != 0) continue;
                } else {
                    if (x * 32 - h >= x1 || x * 32 + h + 32 <= x0
                            || y * 32 - h >= y1 || y * 32 + h + 32 <= y0) continue;
                    tile = backdrop.owner(tile);
                    if (head[tile] >= 0 && index[head[tile]] == i) continue;
                }
                prepend(tile, i);
                if (opaque && h == 0 && t.interior(i, x * 32, y * 32,
                        Math.min(t.width, x * 32 + 32), Math.min(t.height, y * 32 + 32))) {
                    covered[tile] = true;
                }
            }
        }
    }
}
