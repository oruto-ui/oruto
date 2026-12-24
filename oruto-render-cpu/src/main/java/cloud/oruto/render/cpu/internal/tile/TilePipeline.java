package cloud.oruto.render.cpu.internal.tile;

import cloud.oruto.scene.SubpixelLayout;
import cloud.oruto.scene.GlyphHintingMode;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.color.ColorSpace;
import cloud.oruto.base.geometry.IntRect;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.render.cpu.CpuAlphaMode;
import cloud.oruto.render.cpu.CpuPixelFormat;
import cloud.oruto.render.cpu.CpuRenderTarget;
import cloud.oruto.render.cpu.RenderResources;
import cloud.oruto.render.cpu.internal.sdf.BrushEvaluator;
import cloud.oruto.render.cpu.internal.sdf.Sdf;
import cloud.oruto.scene.DisplayList;
import cloud.oruto.scene.tree.Scene;
import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static cloud.oruto.render.cpu.internal.tile.CommandTable.*;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Single-threaded scalar tile compositor with persistent high-water storage.
@NotNullByDefault
public final class TilePipeline {
    /// Flattened frame.
    private final Commands t = new Commands();
    /// Tile index.
    private final TileBins bins = new TileBins();
    /// Background color conversion.
    private final BrushEvaluator background = new BrushEvaluator();
    /// Image row staging.
    private final ImageSampler sampler = new ImageSampler();
    /// Tile-local layers, one linear RGBA plane per active level.
    private float[] @Nullable [] layers = new float[8][];
    /// Clip coverage stack.
    private float[] @Nullable [] masks = new float[8][];
    /// Per-depth active rectangles.
    private int[] bounds = new int[32];
    /// Strip and blur workspaces.
    private float[] coverage = new float[1024], scratch = new float[0];
    /// One output row.
    private final byte[] row = new byte[128];
    /// Current work rectangle including the optional blur halo.
    private int x0, y0, width, height, pixels, channels;
    /// Stack depths.
    private int layer, clip;

    /// Exclusive physical bounds of the last partial tile submission.
    private int lastDamageLeft, lastDamageTop, lastDamageRight, lastDamageBottom;
    /// Full presentation is distinct from an empty dirty rectangle.
    private boolean lastDamageFull;

    /// Materializes a rectangle only for callers that request presentation metadata.
    public @Nullable IntRect lastRenderedPhysicalDamage() {
        if (lastDamageFull) return null;
        if (lastDamageLeft >= lastDamageRight || lastDamageTop >= lastDamageBottom) return IntRect.EMPTY;
        return new IntRect(lastDamageLeft, lastDamageTop, lastDamageRight - lastDamageLeft,
                lastDamageBottom - lastDamageTop);
    }

    /// Renders a retained tree or a single immutable fragment.
    public void render(@Nullable Scene scene, @Nullable DisplayList list, Color clear, float factor,
                       CpuRenderTarget target, RenderResources resources, @Nullable Rect damage) {
        lastDamageFull = damage == null;
        if (damage != null && damage.isEmpty()) {
            lastDamageLeft = lastDamageTop = lastDamageRight = lastDamageBottom = 0;
            return;
        }
        t.order = clear.alpha() == 1 || target.alphaMode() == CpuAlphaMode.OPAQUE ? order : SubpixelLayout.NONE;
        t.begin(target, factor, resources);
        try {
            if (scene != null) t.visit(scene.root());
            else Objects.requireNonNull(list).replayFlattened(t);
            background.prepare(clear);
            bins.build(t, factor, damage);
            if (!lastDamageFull) {
                lastDamageLeft = Math.min(target.width(), bins.left * 32);
                lastDamageTop = Math.min(target.height(), bins.top * 32);
                lastDamageRight = Math.min(target.width(), bins.right * 32);
                lastDamageBottom = Math.min(target.height(), bins.bottom * 32);
            }
            for (int y = bins.top; y < bins.bottom; y++) {
                for (int x = bins.left; x < bins.right; x++) {
                    renderTile(x*32, y*32, bins.head[y*bins.pitch+x]);
                    write(target, x*32, y*32);
                }
            }
        } finally {
            t.release();
            sampler.clear();
        }
    }

    /// Ensures storage at the current depth.
    private void ensure() {
        if (layer >= layers.length) layers = Arrays.copyOf(layers, layer*2);
        if (clip >= masks.length) {
            masks = Arrays.copyOf(masks, clip*2);
            bounds = Arrays.copyOf(bounds, clip*8);
        }
        if (layers[layer] == null || layers[layer].length < channels) layers[layer] = new float[channels];
        if (masks[clip] == null || masks[clip].length < pixels) masks[clip] = new float[pixels];
    }

    /// Starts an unclipped plane. A layer inherits the parent mask at composite time only.
    private void fullMask() {
        int p = clip*4;
        bounds[p] = x0;
        bounds[p+1] = y0;
        bounds[p+2] = x0+width;
        bounds[p+3] = y0+height;
        Arrays.fill(masks[clip], 0, pixels, 1);
    }

    /// Renders an independent tile, including all neighboring samples needed for the central output.
    private void renderTile(int x, int y, int first) {
        x0 = Math.max(0, x-t.halo);
        y0 = Math.max(0, y-t.halo);
        width = Math.min(t.width, x+32+t.halo)-x0;
        height = Math.min(t.height, y+32+t.halo)-y0;
        pixels = Math.multiplyExact(width, height);
        channels = Math.multiplyExact(pixels, 4);
        if (coverage.length < pixels) coverage = new float[pixels];
        layer = clip = 0;
        ensure();
        fullMask();
        float[] dst = layers[0], color = background.samples;
        for (int p = 0; p < channels; p += 4) {
            dst[p] = color[0];
            dst[p+1] = color[1];
            dst[p+2] = color[2];
            dst[p+3] = color[3];
        }
        for (int entry = first; entry >= 0; entry = bins.next[entry]) {
            int i = bins.index[entry];
            switch (t.kind[i]) {
                case UNCLIP -> clip--;
                case LAYER -> {
                    clip++;
                    layer++;
                    ensure();
                    fullMask();
                    if (t.radius[i] > 0) {
                        if (scratch.length < channels) scratch = new float[channels];
                        System.arraycopy(layers[layer-1], 0, layers[layer], 0, channels);
                        Blender.blur(layers[layer], scratch, width, height, t.radius[i]);
                    } else {
                        Arrays.fill(layers[layer], 0, channels, 0);
                    }
                }
                case END -> {
                    int j = t.first[i];
                    clip--;
                    if (t.radius[j] > 0 && t.mode[j] == cloud.oruto.scene.BlendMode.SRC_OVER) {
                        // A backdrop-blurred layer already holds the blurred backdrop; interpolate instead of double-blending.
                        float[] below = layers[layer - 1], src = layers[layer];
                        float op = t.opacity[j];
                        for (int p = 0; p < pixels; p++) {
                            float k = op * masks[clip][p];
                            if (k == 0) continue;
                            int o = p * 4;
                            below[o] += k * (src[o] - below[o]);
                            below[o + 1] += k * (src[o + 1] - below[o + 1]);
                            below[o + 2] += k * (src[o + 2] - below[o + 2]);
                            below[o + 3] += k * (src[o + 3] - below[o + 3]);
                        }
                    } else {
                        for (int p = 0; p < pixels; p++) {
                            Blender.layer(layers[layer-1], layers[layer], p*4, t.opacity[j], t.mode[j], masks[clip][p]);
                        }
                    }
                    layer--;
                }
                default -> draw(i);
            }
        }
    }

    /// Returns exact box intersection area or signed-distance coverage.
    private float box(int i, double u, double v) {
        double w = t.w[i], h = t.h[i];
        if (!t.rounded[i] && t.border[i] == 0) {
            double dx = Math.abs(t.a[i]), dy = Math.abs(t.e[i]);
            double fx = Math.min(w, u+dx*0.5) - Math.max(0, u-dx*0.5);
            double fy = Math.min(h, v+dy*0.5) - Math.max(0, v-dy*0.5);
            return fx <= 0 || fy <= 0 ? 0 : Sdf.cover(fx*fy/(dx*dy));
        }
        double distance = Sdf.distance(u, v, w, h, t.tl[i], t.tr[i], t.br[i], t.bl[i]);
        if (t.border[i] == 0) {
            return Sdf.coverage(u, v, w, h, t.tl[i], t.tr[i], t.br[i], t.bl[i],
                    Math.abs(t.a[i]), Math.abs(t.e[i]), distance);
        }
        distance = Math.abs(distance) - t.border[i]*0.5;
        return Sdf.cover(0.5 - distance*t.scale[i]);
    }

    /// Subtracts the original box for outer shadows and confines inner shadows to it.
    private float shadow(int i, double u, double v, float original) {
        boolean inner = t.inset[i];
        if (inner ? original == 0 : original == 1) return 0;
        double pad = inner ? -t.spread[i] : t.spread[i];
        double w = t.w[i] + 2 * pad, h = t.h[i] + 2 * pad;
        double tl = Math.max(0, t.tl[i] + pad), tr = Math.max(0, t.tr[i] + pad);
        double br = Math.max(0, t.br[i] + pad), bl = Math.max(0, t.bl[i] + pad);
        double scale = 1.0;
        if (tl + tr > w) scale = Math.min(scale, w / (tl + tr));
        if (bl + br > w) scale = Math.min(scale, w / (bl + br));
        if (tl + bl > h) scale = Math.min(scale, h / (tl + bl));
        if (tr + br > h) scale = Math.min(scale, h / (tr + br));
        scale = Math.max(0, scale);
        float blurred = Sdf.blur(u - t.ox[i] + pad, v - t.oy[i] + pad, w, h,
                tl * scale, tr * scale, br * scale, bl * scale, t.blur[i] * 0.5, t.scale[i]);
        return inner ? (1 - blurred) * original : blurred * (1 - original);
    }

    /// A convex box contains a tile intersection if it contains all four corners.
    private boolean interior(int i, int l, int a, int r, int b) {
        double u = t.a[i]*l+t.c[i]-t.x[i], v = t.e[i]*a+t.f[i]-t.y[i];
        double s = t.a[i]*r+t.c[i]-t.x[i], z = t.e[i]*b+t.f[i]-t.y[i];
        double pad = t.border[i] == 0 ? 0 : t.border[i]/2 + 0.5/t.scale[i];
        return inside(i, u, v, pad) && inside(i, s, v, pad) && inside(i, u, z, pad) && inside(i, s, z, pad);
    }

    /// Tests the interior excluding any stroked boundary.
    private boolean inside(int i, double u, double v, double pad) {
        return Sdf.distance(u, v, t.w[i], t.h[i], t.tl[i], t.tr[i], t.br[i], t.bl[i]) <= -pad;
    }

    /// Paints fully covered spans without evaluating the distance field per pixel.
    private void fill(int i, int l, int a, int r, int b, float[] mask) {
        var brush = t.paint[i];
        float[] dst = layers[layer];
        for (int y = a; y < b; y++) {
            int p = (y-y0)*width+l-x0;
            double ly = t.e[i]*(y+0.5)+t.f[i];
            for (int x = l; x < r; x++, p++) {
                double lx = t.a[i]*(x+0.5)+t.c[i];
                Blender.over(dst, p*4, brush.samples, brush.index(lx, ly), mask[p]);
            }
        }
    }

    /// Reusable per-pixel source for layer operators.
    private float[] source = new float[0];

    /// Oriented edge function in device coordinates.
    private static double edge(float[] v, int a, int b, double x, double y) {
        return ((double)v[b]-v[a])*(y-v[a+1]) - ((double)v[b+1]-v[a+1])*(x-v[a]);
    }

    /// Shared edges belong to the top or left triangle only.
    private static boolean inside(float[] v, int a, int b, double e) {
        return e > 0 || e == 0 && (v[b+1] < v[a+1] || v[b+1] == v[a+1] && v[b] > v[a]);
    }

    /// Interpolates straight UVs and linear premultiplied colors.
    private void triangle(int i, int l, int top, int r, int bottom, float[] mask) {
        float[] v = t.vertices;
        int a = i*24, b = a+8, c = a+16;
        double area = edge(v, a, b, v[c], v[c+1]);
        if (area == 0) return;
        if (area < 0) {
            int tmp = c;
            c = b;
            b = tmp;
            area = -area;
        }
        if (source.length < channels) source = new float[channels];
        boolean textured = t.image[i] != null;
        if (textured) sampler.bind(t, i);
        for (int y = top; y < bottom; y++) for (int x = l; x < r; x++) {
            int p = (y-y0)*width+x-x0;
            if (mask[p] == 0) continue;
            double u = edge(v,b,c,x+0.5,y+0.5), w = edge(v,c,a,x+0.5,y+0.5);
            if (!inside(v,b,c,u) || !inside(v,c,a,w) || !inside(v,a,b,edge(v,a,b,x+0.5,y+0.5))) continue;
            float f = (float)(u/area), g = (float)(w/area), h = 1-f-g;
            if (textured) sampler.sample((f*v[a+2]+g*v[b+2]+h*v[c+2])*t.sw[i],
                    (f*v[a+3]+g*v[b+3]+h*v[c+3])*t.sh[i]);
            for (int j = 0; j < 4; j++)
                source[4*p+j] = (f*v[a+4+j]+g*v[b+4+j]+h*v[c+4+j])*(textured ? sampler.result[j] : 1);
            Blender.layer(layers[layer], source, 4*p, t.opacity[i], t.mode[i], mask[p]);
        }
    }

    /// Bilinear channel sample with edge extension.
    private float tap(float[] data, float x, float y, int channel) {
        x = Math.clamp(x, 0f, width-1f);
        y = Math.clamp(y, 0f, height-1f);
        int p = ((int)y*width+(int)x)*4+channel;
        int dx = (int)x == width-1 ? 0 : 4, dy = (int)y == height-1 ? 0 : width*4;
        float fx = x-(int)x, fy = y-(int)y;
        return (data[p]*(1-fx)+data[p+dx]*fx)*(1-fy)+(data[p+dy]*(1-fx)+data[p+dy+dx]*fx)*fy;
    }

    /// Five-tap Kawase snapshot before any lens pixels are written.
    private void snapshot(float radius) {
        if (scratch.length < channels) scratch = new float[channels];
        float[] data = layers[layer];
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) for (int k = 0; k < 4; k++) {
            int p = (y*width+x)*4+k;
            scratch[p] = (4*data[p]+tap(data,x-radius,y-radius,k)+tap(data,x+radius,y-radius,k)
                    +tap(data,x-radius,y+radius,k)+tap(data,x+radius,y+radius,k))*0.125f;
        }
    }

    /// Signed distance in physical pixels.
    private float distance(int i, double x, double y) {
        return (float)Sdf.distance(x, y, t.w[i], t.h[i], t.tl[i], t.tr[i], t.br[i], t.bl[i])*t.scale[i];
    }

    /// Refracts channels independently across the curved rim.
    private void lens(int i, int p, double u, double v, float coverage) {
        double h = 0.5/t.scale[i];
        float d = distance(i,u,v);
        float gx = distance(i,u+h,v)-distance(i,u-h,v), gy = distance(i,u,v+h)-distance(i,u,v-h);
        // Transform local SDF gradient to device space via the Jacobian transpose of the inverse affine.
        float nx = (float) (gx * t.a[i] + gy * t.d[i]);
        float ny = (float) (gx * t.b[i] + gy * t.e[i]);
        float length = Math.max(1e-5f, (float)Math.sqrt(nx*nx+ny*ny));
        nx /= length;
        ny /= length;
        float rim = Sdf.cover(1+d/Math.max(1,t.spread[i]));
        float sheen = Sdf.cover(1-Math.abs(d+1)*0.5f)*t.opacity[i]*(0.55f+0.45f*Sdf.cover(-nx*0.6f-ny*0.8f));
        float[] tint = t.paint[i].samples, result = sampler.result;
        for (int k = 0; k < 4; k++) {
            float bend = rim*rim*(t.ox[i]+(k == 0 ? t.oy[i] : k == 2 ? -t.oy[i] : 0));
            result[k] = tint[k]+(1-tint[3])*tap(scratch,p%width-nx*bend,p/width-ny*bend,k)+(k == 3 ? 0 : sheen);
        }
        // Replace background proportionally to coverage because result already includes the refracted backdrop.
        float[] dst = layers[layer];
        int o = p * 4;
        float inv = 1f - coverage;
        dst[o] = dst[o] * inv + result[0] * coverage;
        dst[o + 1] = dst[o + 1] * inv + result[1] * coverage;
        dst[o + 2] = dst[o + 2] * inv + result[2] * coverage;
        dst[o + 3] = dst[o + 3] * inv + result[3] * coverage;
    }

    /// Evaluates one command only over its intersection with the active clip.
    private void draw(int i) {
        int tag = t.kind[i], k = clip*4;
        int l = Math.max(bounds[k], t.left[i]), r = Math.min(bounds[k+2], t.right[i]);
        int a = Math.max(bounds[k+1], t.top[i]), b = Math.min(bounds[k+3], t.bottom[i]);
        float[] mask = masks[clip];
        boolean clipping = tag == CLIP;
        if (clipping) {
            clip++;
            ensure();
            bounds[k+4] = l;
            bounds[k+5] = a;
            bounds[k+6] = r;
            bounds[k+7] = b;
            Arrays.fill(masks[clip], 0, pixels, 0);
        }
        if (l >= r || a >= b || t.scale[i] == 0) return;
        if (tag == MESH) {
            triangle(i, l, a, r, b, mask);
            return;
        }
        if (tag == GLASS) snapshot(t.blur[i]);
        boolean vector = t.first[i] >= 0;
        if (!vector && (tag == BOX || tag == SHADOW && !t.inset[i]) && interior(i, l, a, r, b)) {
            if (tag == BOX && t.border[i] == 0) fill(i, l, a, r, b, mask);
            return;
        }
        if (t.lcd[i]) {
            int stride = width * 3 + 2;
            if (subpixels.length < stride * height) subpixels = new float[stride * height];
            t.strips.copy(t.first[i], t.last[i], x0 * 3 - 1, y0, stride, height, subpixels);
        } else if (vector) t.strips.copy(t.first[i], t.last[i], x0, y0, width, height, coverage);
        if (tag == IMAGE) sampler.bind(t, i);
        float[] dst = layers[layer];
        for (int y = a; y < b; y++) {
            int p = (y-y0)*width+l-x0;
            double px = t.b[i]*(y+0.5)+t.c[i], py = t.e[i]*(y+0.5)+t.f[i];
            for (int x = l; x < r; x++, p++) {
                if (mask[p] == 0) continue;
                double lx = t.a[i]*(x+0.5)+px, ly = t.d[i]*(x+0.5)+py;
                double u = lx-t.x[i], v = ly-t.y[i];
                if (t.lcd[i]) {
                    int center = (y - y0) * (width * 3 + 2) + (x - x0) * 3 + 1;
                    var ink = t.paint[i].samples;
                    for (int channel = 0; channel < 3; channel++) {
                        int tap = center + (t.order == SubpixelLayout.RGB_HORIZONTAL ? channel : 2 - channel);
                        float amount = SubpixelLayout.filter(subpixels, tap) * (mask[p] / 255);
                        int offset = p * 4 + channel;
                        dst[offset] += (ink[channel] - dst[offset] * ink[3]) * amount;
                    }
                    continue;
                }
                float cov = vector ? coverage[p] : box(i, u, v);
                if (tag == SHADOW) cov = shadow(i, u, v, cov);
                if (t.glyphSize[i] > 0 && cov > 0 && cov < 1) {
                    var paint = t.paint[i];
                    int q = paint.index(lx, ly);
                    float[] rgba = paint.samples;
                    float luminance = (rgba[q]*0.2126f + rgba[q+1]*0.7152f + rgba[q+2]*0.0722f)
                            / Math.max(1e-8f, rgba[q+3]);
                    float strength = 0.32f * Sdf.cover((luminance - 0.35f)/0.65f) * Sdf.cover((48-t.glyphSize[i])/32);
                    cov += strength * cov * (1-cov);
                }
                cov *= mask[p];
                if (cov <= 0) continue;
                if (clipping) {
                    masks[clip][p] = cov;
                } else if (tag == GLASS) {
                    lens(i, p, u, v, cov);
                } else if (tag == IMAGE) {
                    sampler.sample(t.sx[i]+u*t.sw[i]/t.w[i], t.sy[i]+v*t.sh[i]/t.h[i]);
                    Blender.over(dst, p*4, sampler.result, 0, cov*t.opacity[i]);
                } else {
                    var brush = t.paint[i];
                    Blender.over(dst, p*4, brush.samples, brush.index(lx, ly), cov);
                }
            }
        }
    }

    /// Rounded sRGB bytes with a direct lookup for each 16-bit linear input.
    private static final byte @Unmodifiable [] ENCODE = new byte[65536];

    static {
        for (int i = 0; i < ENCODE.length; i++) ENCODE[i] = (byte) Color.linearToSrgb8(i / 65535f);
    }

    /// Converts a straight channel and applies output alpha in the encoded space.
    private static byte encode(float value, float alpha, boolean srgb) {
        float v = Math.clamp(value, 0f, 1f);
        if (!srgb) return (byte) Math.round(v*alpha*255);
        if (alpha != 1) return (byte) Math.round(Color.linearToSrgb(v)*alpha*255);
        return ENCODE[Math.round(v*65535)];
    }

    /// Encodes a linear premultiplied channel while continuously preserving additive emissive excess above alpha.
    private static byte encodePremul(float premul, float alpha, boolean srgb) {
        if (!srgb) return encode(premul, 1, false);
        if (alpha > 0 && premul <= alpha) return encode(premul / alpha, alpha, true);
        float encoded = Math.clamp(alpha + Color.linearToSrgb(Math.max(0f, premul - alpha)), 0f, 1f);
        return (byte) Math.round(encoded * 255);
    }

    /// Copies only the central 32x32 result to the borrowed strided target.
    private void write(CpuRenderTarget target, int x, int y) {
        int red = target.pixelFormat() == CpuPixelFormat.RGBA8_UNORM ? 0 : 2;
        boolean srgb = target.colorSpace() == ColorSpace.SRGB;
        boolean premultiply = target.alphaMode() == CpuAlphaMode.PREMULTIPLIED;
        boolean opaque = target.alphaMode() == CpuAlphaMode.OPAQUE;
        int n = Math.min(32, target.width()-x);
        var data = layers[0];
        for (int j = y; j < Math.min(y+32, target.height()); j++) {
            int p = 4*((j-y0)*width+x-x0);
            for (int i = 0; i < n*4; i += 4, p += 4) {
                float alpha = Math.clamp(data[p+3], 0f, 1f);
                if (opaque) {
                    row[i+red] = encode(data[p], 1, srgb);
                    row[i+1] = encode(data[p+1], 1, srgb);
                    row[i+2-red] = encode(data[p+2], 1, srgb);
                    row[i+3] = (byte) 255;
                } else if (premultiply) {
                    row[i+red] = encodePremul(data[p], alpha, srgb);
                    row[i+1] = encodePremul(data[p+1], alpha, srgb);
                    row[i+2-red] = encodePremul(data[p+2], alpha, srgb);
                    row[i+3] = (byte) Math.round(alpha*255);
                } else {
                    float factor = alpha == 0 ? 0 : 1/alpha;
                    row[i+red] = encode(data[p]*factor, 1, srgb);
                    row[i+1] = encode(data[p+1]*factor, 1, srgb);
                    row[i+2-red] = encode(data[p+2]*factor, 1, srgb);
                    row[i+3] = (byte) Math.round(alpha*255);
                }
            }
            MemorySegment.copy(row, 0, target.segment(), JAVA_BYTE,(long) j*target.strideBytes()+x*4L, n*4);
        }
    }

    private float[] subpixels = new float[0];
    private SubpixelLayout order = SubpixelLayout.NONE;

    public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
        order = layout;
        t.hinting = hinting;
    }
}
