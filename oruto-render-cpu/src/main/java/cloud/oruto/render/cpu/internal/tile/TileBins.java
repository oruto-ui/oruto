package cloud.oruto.render.cpu.internal.tile;

import cloud.oruto.base.geometry.Rect;
import cloud.oruto.scene.SubpixelLayout;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reverse insertion yields paint-ordered index chains for each dirty tile.
@NotNullByDefault
final class TileBins {
    /// Per-tile chain head.
    int[] head = new int[64];
    /// Parallel command and link columns.
    int[] index = new int[256], next = new int[256];
    /// Tile grid pitch and dirty rectangle in tile units.
    int pitch, left, top, right, bottom;
    /// Per-command effective tile ranges intersected with enclosing clips.
    private int[] cmdL = new int[64], cmdT = new int[64], cmdR = new int[64], cmdB = new int[64];
    /// Enclosing clip bounds stack in tile units.
    private int[] clipL = new int[16], clipT = new int[16], clipR = new int[16], clipB = new int[16];

    /// Computes whole output tiles, including filter fringes on removed glyphs.
    void select(Commands t, float scale, @Nullable Rect damage) {
        pitch = Math.ceilDiv(t.width, 32);
        int rows = Math.ceilDiv(t.height, 32);
        int size = Math.multiplyExact(rows, pitch);
        if (size > head.length) head = new int[size];
        int h = t.halo;
        left = top = 0;
        right = pitch;
        bottom = rows;
        if (damage != null) {
            // A removed glyph can leave a filtered subpixel on the adjacent tile.
            int fringe = t.order != SubpixelLayout.NONE && scale < 1.5f ? 1 : 0;
            left = Math.clamp((int)Math.floor((damage.x()*(double)scale-h-fringe)/32), 0, pitch);
            top = Math.clamp((int)Math.floor((damage.y()*(double)scale-h)/32), 0, rows);
            right = Math.clamp((int)Math.ceil((damage.maxX()*(double)scale+h+fringe)/32), 0, pitch);
            bottom = Math.clamp((int)Math.ceil((damage.maxY()*(double)scale+h)/32), 0, rows);
        }
    }

    /// Includes neighboring source commands needed by backdrop dependencies.
    void build(Commands t, float scale, @Nullable Rect damage) {
        if (t.halo > 0 && damage != null) select(t, scale, damage);
        int h = t.halo;
        for (int y = top; y < bottom; y++) Arrays.fill(head, y*pitch+left, y*pitch+right, -1);
        if (t.count > cmdL.length) {
            int cap = Math.max(t.count, cmdL.length * 2);
            cmdL = new int[cap];
            cmdT = new int[cap];
            cmdR = new int[cap];
            cmdB = new int[cap];
        }
        int depth = 0;
        clipL[0] = left;
        clipT[0] = top;
        clipR[0] = right;
        clipB[0] = bottom;
        for (int i = 0; i < t.count; i++) {
            int tag = t.kind[i];
            if (tag == CommandTable.CLIP) {
                if (depth + 1 == clipL.length) {
                    int cap = clipL.length * 2;
                    clipL = Arrays.copyOf(clipL, cap);
                    clipT = Arrays.copyOf(clipT, cap);
                    clipR = Arrays.copyOf(clipR, cap);
                    clipB = Arrays.copyOf(clipB, cap);
                }
                int l = Math.max(clipL[depth], (int) (((long) t.left[i] - h) >> 5));
                int r = Math.min(clipR[depth], (int) (((long) t.right[i] + h + 31) >> 5));
                int a = Math.max(clipT[depth], (int) (((long) t.top[i] - h) >> 5));
                int b = Math.min(clipB[depth], (int) (((long) t.bottom[i] + h + 31) >> 5));
                depth++;
                clipL[depth] = l;
                clipT[depth] = a;
                clipR[depth] = r;
                clipB[depth] = b;
                cmdL[i] = l;
                cmdT[i] = a;
                cmdR[i] = r;
                cmdB[i] = b;
            } else if (tag == CommandTable.UNCLIP) {
                cmdL[i] = clipL[depth];
                cmdT[i] = clipT[depth];
                cmdR[i] = clipR[depth];
                cmdB[i] = clipB[depth];
                if (depth > 0) depth--;
            } else if (tag < CommandTable.CLIP) {
                cmdL[i] = Math.max(clipL[depth], (int) (((long) t.left[i] - h) >> 5));
                cmdR[i] = Math.min(clipR[depth], (int) (((long) t.right[i] + h + 31) >> 5));
                cmdT[i] = Math.max(clipT[depth], (int) (((long) t.top[i] - h) >> 5));
                cmdB[i] = Math.min(clipB[depth], (int) (((long) t.bottom[i] + h + 31) >> 5));
            } else {
                cmdL[i] = clipL[depth];
                cmdT[i] = clipT[depth];
                cmdR[i] = clipR[depth];
                cmdB[i] = clipB[depth];
            }
        }
        int used = 0;
        for (int i = t.count - 1; i >= 0; i--) {
            int l = cmdL[i], r = cmdR[i], a = cmdT[i], b = cmdB[i];
            if (l >= r || a >= b) continue;
            for (int y = a; y < b; y++) {
                for (int x = l; x < r; x++) {
                    if (used == index.length) {
                        index = Arrays.copyOf(index, used*2);
                        next = Arrays.copyOf(next, used*2);
                    }
                    int tile = y*pitch+x;
                    index[used] = i;
                    next[used] = head[tile];
                    head[tile] = used++;
                }
            }
        }
    }
}
