package cloud.oruto.render.cpu.internal.tile;

import cloud.oruto.scene.BlendMode;
import org.jetbrains.annotations.NotNullByDefault;

/// Porter-Duff and separable blend functions on linear premultiplied channels.
@NotNullByDefault
final class Blender {
    /// No instances.
    private Blender() {
    }

    /// Fast source-over draw with scalar mask coverage.
    static void over(float[] dst, int p, float[] src, int q, float coverage) {
        float remaining = 1 - src[q+3]*coverage;
        dst[p] = src[q]*coverage + dst[p]*remaining;
        dst[p+1] = src[q+1]*coverage + dst[p+1]*remaining;
        dst[p+2] = src[q+2]*coverage + dst[p+2]*remaining;
        dst[p+3] = 1 - (1-dst[p+3])*remaining;
    }

    /// Applies the layer result through the outer clip exactly once.
    static void layer(float[] dst, float[] src, int p, float opacity, BlendMode mode, float mask) {
        if (mask == 0) return;
        if (mode == BlendMode.SRC_OVER) {
            over(dst, p, src, p, opacity*mask);
            return;
        }
        float a = src[p+3]*opacity, b = dst[p+3];
        for (int i = p; i <= p+3; i++) {
            float s = src[i]*opacity, d = dst[i];
            float value = switch (mode) {
                case CLEAR -> d*(1-opacity);
                case SRC -> s;
                case DST_OVER -> d + s*(1-b);
                case SRC_IN -> s*b;
                case DST_IN -> d*a;
                case SRC_OUT -> s*(1-b);
                case DST_OUT -> d*(1-a);
                case SRC_ATOP -> s*b + d*(1-a);
                case PLUS -> Math.min(1, s+d);
                default -> {
                    if (i == p+3) yield a+b-a*b;
                    float overlap = switch (mode) {
                        case MULTIPLY -> s*d;
                        case SCREEN -> s*b+d*a-s*d;
                        case OVERLAY -> 2*d <= b ? 2*s*d : a*b - 2*(a-s)*(b-d);
                        case DARKEN -> Math.min(s*b, d*a);
                        case LIGHTEN -> Math.max(s*b, d*a);
                        default -> throw new AssertionError(mode);
                    };
                    yield s*(1-b) + d*(1-a) + overlap;
                }
            };
            dst[i] = d + mask*(value-d);
        }
    }

    /// Separable three-box Gaussian approximation with clamped image edges.
    static void blur(float[] data, float[] scratch, int width, int height, int radius) {
        for (int pass = 0; pass < 3; pass++) {
            box(data, scratch, width, height, 4, width*4, radius);
            box(scratch, data, height, width, width*4, 4, radius);
        }
    }

    /// Sliding sums along one axis.
    private static void box(float[] input, float[] out, int n, int lines, int step, int pitch, int r) {
        for (int line = 0; line < lines; line++) {
            for (int channel = 0; channel < 4; channel++) {
                int start = line*pitch + channel;
                double sum = 0;
                for (int j = -r; j <= r; j++) sum += input[start+Math.clamp(j, 0, n-1)*step];
                for (int j = 0; j < n; j++) {
                    out[start+j*step] = (float)(sum/(2*r+1));
                    sum += (double) input[start+Math.min(n-1, j+r+1)*step]
                            - input[start+Math.max(0, j-r)*step];
                }
            }
        }
    }
}
