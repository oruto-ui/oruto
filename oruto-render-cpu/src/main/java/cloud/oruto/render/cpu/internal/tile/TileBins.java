package cloud.oruto.render.cpu.internal.tile;

import cloud.oruto.base.geometry.Rect;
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

    /// Includes neighboring source commands needed by backdrop dependencies.
    void build(Commands t, float scale, @Nullable Rect damage) {
        pitch = Math.ceilDiv(t.width, 32);
        int rows = Math.ceilDiv(t.height, 32);
        int size = Math.multiplyExact(rows, pitch);
        if (size > head.length) head = new int[size];
        int h = t.halo;
        left = top = 0;
        right = pitch;
        bottom = rows;
        if (damage != null) {
            left = Math.clamp((int)Math.floor((damage.x()*(double)scale-h)/32), 0, pitch);
            top = Math.clamp((int)Math.floor((damage.y()*(double)scale-h)/32), 0, rows);
            right = Math.clamp((int)Math.ceil((damage.maxX()*(double)scale+h)/32), 0, pitch);
            bottom = Math.clamp((int)Math.ceil((damage.maxY()*(double)scale+h)/32), 0, rows);
        }
        for (int y = top; y < bottom; y++) Arrays.fill(head, y*pitch+left, y*pitch+right, -1);
        int used = 0;
        for (int i = t.count-1; i >= 0; i--) {
            int l = left, r = right, a = top, b = bottom;
            if (t.kind[i] < CommandTable.CLIP) {
                l = Math.max(l, (int)(((long)t.left[i]-h)>>5));
                r = Math.min(r, (int)(((long)t.right[i]+h+31)>>5));
                a = Math.max(a, (int)(((long)t.top[i]-h)>>5));
                b = Math.min(b, (int)(((long)t.bottom[i]+h+31)>>5));
            }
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
