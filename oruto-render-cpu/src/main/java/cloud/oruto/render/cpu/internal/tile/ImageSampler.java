package cloud.oruto.render.cpu.internal.tile;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.color.ColorSpace;
import cloud.oruto.render.cpu.CpuAlphaMode;
import cloud.oruto.render.cpu.CpuPixelFormat;
import cloud.oruto.render.cpu.ImageView;
import cloud.oruto.scene.ImageSampling;
import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Two-row image cache. Interpolation operates on linear premultiplied samples.
@NotNullByDefault
final class ImageSampler {
    /// Source row storage.
    private byte[] row0 = new byte[0], row1 = new byte[0];
    /// Resident row indices.
    private int y0, y1;
    /// Current image.
    private @Nullable ImageView view;
    /// Source limits.
    private int left, top, right, bottom;
    /// Layout and transfer flags.
    private boolean linear, premultiplied, opaque, nearest;
    /// Red byte index.
    private int red;
    /// Result in premultiplied linear light.
    final float[] result = new float[4];

    /// Resets row identities when the bound image changes.
    void bind(Commands t, int i) {
        var source = Objects.requireNonNull(t.image[i]);
        if (view != source) {
            view = source;
            int stride = source.width() * 4;
            if (row0.length < stride) {
                row0 = new byte[stride];
                row1 = new byte[stride];
            }
            y0 = y1 = -1;
            linear = source.colorSpace() == ColorSpace.LINEAR_SRGB;
            opaque = source.alphaMode() == CpuAlphaMode.OPAQUE;
            premultiplied = source.alphaMode() == CpuAlphaMode.PREMULTIPLIED;
            red = source.pixelFormat() == CpuPixelFormat.RGBA8_UNORM ? 0 : 2;
        }
        nearest = t.sampling[i] == ImageSampling.NEAREST;
        left = Math.clamp((int)Math.floor(t.sx[i]), 0, source.width()-1);
        top = Math.clamp((int)Math.floor(t.sy[i]), 0, source.height()-1);
        right = Math.clamp((int)Math.ceil(t.sx[i]+t.sw[i])-1, left, source.width()-1);
        bottom = Math.clamp((int)Math.ceil(t.sy[i]+t.sh[i])-1, top, source.height()-1);
    }

    /// Releases borrowed memory between frames.
    void clear() {
        view = null;
    }

    /// Reads a source scanline through a monomorphic byte array.
    private byte[] row(int y) {
        if (y == y0) return row0;
        if (y == y1) return row1;
        byte[] swap = row0;
        row0 = row1;
        row1 = swap;
        y0 = y1;
        y1 = y;
        MemorySegment.copy(view.segment(), JAVA_BYTE, (long) y * view.strideBytes(), row1, 0, view.width() * 4);
        return row1;
    }

    /// Converts an encoded channel to unassociated linear light.
    private float channel(int value, float alpha) {
        if (!premultiplied) return linear ? value / 255f : Color.srgb8ToLinear(value);
        float c = Math.min(1, value / (255*alpha));
        return linear ? c : Color.srgbToLinear(c);
    }

    /// Adds one weighted texel.
    private void tap(byte[] row, int x, float weight) {
        int pos = 4*x;
        float a = opaque ? 1 : (row[pos+3]&255)/255f;
        if (a == 0 || weight == 0) return;
        float k = weight*a;
        result[0] += channel(row[pos+red]&255, a)*k;
        result[1] += channel(row[pos+1]&255, a)*k;
        result[2] += channel(row[pos+2-red]&255, a)*k;
        result[3] += k;
    }

    /// Clamps the filter footprint to the selected source rectangle.
    void sample(double x, double y) {
        Arrays.fill(result, 0);
        if (nearest) {
            tap(row(Math.clamp((int)y, top, bottom)), Math.clamp((int)x, left, right), 1);
            return;
        }
        x = Math.clamp(x-0.5, left, right);
        y = Math.clamp(y-0.5, top, bottom);
        int l = (int)x, r = Math.min(right, l+1);
        float fx = (float)(x-l), fy = (float)(y-(int)y);
        byte[] a = row((int)y);
        tap(a, l, (1-fx)*(1-fy));
        tap(a, r, fx*(1-fy));
        byte[] b = row(Math.min(bottom, (int)y+1));
        tap(b, l, (1-fx)*fy);
        tap(b, r, fx*fy);
    }
}
