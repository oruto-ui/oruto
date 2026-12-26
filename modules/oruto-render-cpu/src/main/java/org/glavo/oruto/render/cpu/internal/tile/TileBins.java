package org.glavo.oruto.render.cpu.internal.tile;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.SubpixelLayout;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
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
    private int rows;
    /// Sampling requirements in physical pixels.
    final BackdropPlan backdrop = new BackdropPlan();
    /// Per-command physical limits including all enclosing clips.
    private int[] cmdL = new int[64], cmdT = new int[64], cmdR = new int[64], cmdB = new int[64];
    /// Indices of enclosing clips, with the root viewport at depth zero.
    private int[] clips = new int[16];

    /// Computes whole output tiles, including filter fringes on removed glyphs.
    void select(Commands t, float scale, @Nullable Rect damage) {
        pitch = Math.ceilDiv(t.width, 32);
        rows = Math.ceilDiv(t.height, 32);
        int size = Math.multiplyExact(rows, pitch);
        if (size > head.length) {
            head = new int[size];
            covered = new boolean[size];
        }
        backdrop.reset(t.width, t.height);
        left = top = 0;
        right = pitch;
        bottom = rows;
        backdrop.x0 = backdrop.y0 = 0;
        backdrop.x1 = t.width;
        backdrop.y1 = t.height;
        if (damage != null) {
            int fringe = t.order != SubpixelLayout.NONE && scale < 1.5f ? 1 : 0;
            backdrop.x0 = damage.x() * (double) scale - fringe;
            backdrop.y0 = damage.y() * (double) scale;
            backdrop.x1 = damage.maxX() * (double) scale + fringe;
            backdrop.y1 = damage.maxY() * (double) scale;
            roundDamage();
        }
    }

    /// Rounds outward only after collecting physical output dependencies.
    private void roundDamage() {
        left = Math.clamp((int) Math.floor(backdrop.x0 / 32), 0, pitch);
        top = Math.clamp((int) Math.floor(backdrop.y0 / 32), 0, rows);
        right = Math.clamp((int) Math.ceil(backdrop.x1 / 32), 0, pitch);
        bottom = Math.clamp((int) Math.ceil(backdrop.y1 / 32), 0, rows);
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
            if (tag <= CLIP) {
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
        return left > 0 || top > 0 || right < pitch || bottom < rows;
    }

    /// Bounds all selected tiles and their inputs before preparing expensive geometry and resources.
    void plan(Commands t) {
        bounds(t);
        backdrop.propagate();
        roundDamage();
        backdrop.inputs(left, top, right, bottom);
    }

    /// Adds each command only where it contributes to the output or to a needed backdrop.
    void build(Commands t, boolean partial) {
        bounds(t);
        if (partial) {
            backdrop.propagate();
            roundDamage();
        }
        int max = backdrop.prepare(this);
        for (int y = top; y < bottom; y++) {
            Arrays.fill(head, y * pitch + left, y * pitch + right, -1);
            Arrays.fill(covered, y * pitch + left, y * pitch + right, false);
        }
        used = 0;
        int scope = 0;
        for (int i = t.count - 1; i >= 0; i--) {
            int kind = t.kind(i);
            // Cut only between root-level draws so no clip or layer can be left unpaired.
            if (kind == END || kind == UNCLIP) scope++;
            if (kind == LAYER || kind == CLIP) scope--;
            boolean opaque = scope == 0 && kind == BOX && t.first[i] < 0 && t.border[i] == 0
                    && t.scale[i] > 0 && t.paint[i].opaque();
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
                if (covered[tile]) continue;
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
