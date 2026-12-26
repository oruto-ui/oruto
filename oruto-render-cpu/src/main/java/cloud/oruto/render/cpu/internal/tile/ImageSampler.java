package cloud.oruto.render.cpu.internal.tile;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.color.ColorSpace;
import cloud.oruto.render.cpu.CpuAlphaMode;
import cloud.oruto.render.cpu.CpuPixelFormat;
import cloud.oruto.render.cpu.ImageView;
import cloud.oruto.scene.ImageSampling;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reads individual texels and interpolates linear premultiplied colors.
@NotNullByDefault
final class ImageSampler {
    /// Source pixels may start at any byte offset, including on padded rows.
    private static final ValueLayout.OfInt PIXEL = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    /// Current image.
    private @Nullable ImageView view;
    /// Source limits.
    private int left, top, right, bottom;
    /// Layout and transfer flags.
    private boolean linear, premultiplied, opaque, nearest;
    /// Red channel bit offset.
    private int redShift;
    /// Result in premultiplied linear light.
    final float[] result = new float[4];

    /// Restricts filtering to the selected source rectangle.
    void bind(Commands t, int i) {
        var source = Objects.requireNonNull(t.image[i]);
        if (view != source) {
            view = source;
            linear = source.colorSpace() == ColorSpace.LINEAR_SRGB;
            opaque = source.alphaMode() == CpuAlphaMode.OPAQUE;
            premultiplied = source.alphaMode() == CpuAlphaMode.PREMULTIPLIED;
            redShift = source.pixelFormat() == CpuPixelFormat.RGBA8_UNORM ? 0 : 16;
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

    /// Converts an encoded channel to unassociated linear light.
    private float channel(int value, int alpha) {
        if (!premultiplied || alpha == 255) return linear ? value / 255f : Color.srgb8ToLinear(value);
        return linear ? (float) Math.min(value, alpha) / alpha : Color.premultipliedSrgb8ToLinear(value, alpha);
    }

    /// Copies an aligned, fully opaque region directly to a premultiplied linear plane.
    boolean blit(Commands t, int i, int x, int y, int w, int h, float[] dst, int offset, int stride) {
        if (!opaque || t.opacity[i] != 1 || t.a[i] != 1 || t.e[i] != 1 || t.b[i] != 0 || t.d[i] != 0
                || t.sw[i] != t.w[i] || t.sh[i] != t.h[i]) return false;
        double dx = t.x[i] - t.c[i], dy = t.y[i] - t.f[i];
        if (dx != (int) dx || dy != (int) dy || t.sx[i] != left || t.sy[i] != top
                || t.sw[i] != right - left + 1 || t.sh[i] != bottom - top + 1) return false;
        int u = x - (int) dx + left, v = y - (int) dy + top;
        if (u < left || v < top || u > right - w + 1 || v > bottom - h + 1) return false;
        var source = Objects.requireNonNull(view);
        var segment = source.segment();
        int blue = 16 - redShift;
        for (int row = 0; row < h; row++) {
            long src = (long) (v + row) * source.strideBytes() + 4L * u;
            int q = offset + row * stride;
            for (int j = 0; j < w; j++, q += 4, src += 4) {
                int pixel = segment.get(PIXEL, src);
                int r = pixel >>> redShift & 255, g = pixel >>> 8 & 255, b = pixel >>> blue & 255;
                dst[q] = linear ? r / 255f : Color.srgb8ToLinear(r);
                dst[q + 1] = linear ? g / 255f : Color.srgb8ToLinear(g);
                dst[q + 2] = linear ? b / 255f : Color.srgb8ToLinear(b);
                dst[q + 3] = 1;
            }
        }
        return true;
    }

    /// Adds one weighted texel.
    private void tap(int x, int y, float weight) {
        if (weight == 0) return;
        int pixel = view.segment().get(PIXEL, (long) y * view.strideBytes() + 4L * x);
        int a = opaque ? 255 : pixel >>> 24;
        if (a == 0) return;
        float k = weight * (a / 255f);
        result[0] += channel((pixel >>> redShift) & 255, a)*k;
        result[1] += channel((pixel >>> 8) & 255, a)*k;
        result[2] += channel((pixel >>> (16 - redShift)) & 255, a)*k;
        result[3] += k;
    }

    /// Clamps the filter footprint to the selected source rectangle.
    void sample(double x, double y) {
        Arrays.fill(result, 0);
        if (nearest) {
            tap(Math.clamp((int)x, left, right), Math.clamp((int)y, top, bottom), 1);
            return;
        }
        x = Math.clamp(x-0.5, left, right);
        y = Math.clamp(y-0.5, top, bottom);
        int l = (int)x, r = Math.min(right, l+1);
        float fx = (float)(x-l), fy = (float)(y-(int)y);
        int a = (int)y, b = Math.min(bottom, a+1);
        tap(l, a, (1-fx)*(1-fy));
        tap(r, a, fx*(1-fy));
        tap(l, b, (1-fx)*fy);
        tap(r, b, fx*fy);
    }
}
