package org.glavo.oruto.scene3d;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.spi.gpu.GPUSamplerDescriptor;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Prefiltered image-based lighting environment packed into a compact {@code 256 x 128} linear RGBA8 octahedral atlas
/// ({@code 131,072} bytes total).
///
/// Atlas sub-rectangle layout:
/// <ul>
///   <li>Level {@code 0}: {@code [0, 0, 128, 128]} — specular radiance, roughness {@code 0.0}</li>
///   <li>Level {@code 1}: {@code [128, 0, 64, 64]} — GGX prefiltered specular, roughness {@code 0.33}</li>
///   <li>Level {@code 2}: {@code [192, 0, 64, 64]} — GGX prefiltered specular, roughness {@code 0.66}</li>
///   <li>Level {@code 3}: {@code [128, 64, 64, 64]} — GGX prefiltered specular, roughness {@code 1.0}</li>
///   <li>Level {@code 4} ({@link #DIFFUSE_IRRADIANCE_LEVEL}): {@code [192, 64, 64, 64]} — cosine-weighted diffuse
///       irradiance divided by {@code PI} (ready to multiply by Lambertian diffuse reflectance)</li>
/// </ul>
/// RGB channels store linear radiance divided by {@link #MAX_RADIANCE} ({@code 4.0f}).
@NotNullByDefault
public final class Environment3D {
    /// Atlas texture width in texels.
    public static final int ATLAS_WIDTH = 256;
    /// Atlas texture height in texels.
    public static final int ATLAS_HEIGHT = 128;
    /// Total atlas byte size ({@code 256 * 128 * 4 = 131,072} bytes).
    public static final int ATLAS_BYTE_SIZE = ATLAS_WIDTH * ATLAS_HEIGHT * 4;
    /// Peak linear radiance representable in each normalized RGBA8 atlas channel.
    public static final float MAX_RADIANCE = 4.0f;
    /// Atlas mip level index storing cosine-weighted diffuse irradiance divided by {@code PI}.
    public static final int DIFFUSE_IRRADIANCE_LEVEL = 4;

    /// Roughness values corresponding to specular atlas levels {@code 0..3}.
    private static final float[] SPECULAR_ROUGHNESS = {0.0f, 1f / 3f, 2f / 3f, 1.0f};
    /// Two times PI.
    private static final double TWO_PI = Math.PI * 2.0;
    /// Cached procedural studio environment singleton.
    private static volatile @Nullable Environment3D STUDIO_SINGLETON;
    /// Cached procedural neutral dome environment singleton.
    private static volatile @Nullable Environment3D NEUTRAL_SINGLETON;

    /// Origin category of an {@link Environment3D}.
    @NotNullByDefault
    public enum Kind {
        /// Procedural softbox studio inspired by three.js {@code RoomEnvironment}.
        STUDIO,
        /// Clean sky-to-ground neutral inspection dome.
        NEUTRAL,
        /// Custom environment prefiltered from user panorama imagery.
        CUSTOM
    }

    /// Pixel sub-rectangle inside the {@code 256 x 128} octahedral atlas.
    @NotNullByDefault
    public record AtlasRect(int x, int y, int width, int height) {}

    /// Immutable prefiltered atlas rectangles indexed by mip level {@code 0..4}.
    private static final AtlasRect[] MIP_RECTS = {
            new AtlasRect(0, 0, 128, 128),
            new AtlasRect(128, 0, 64, 64),
            new AtlasRect(192, 0, 64, 64),
            new AtlasRect(128, 64, 64, 64),
            new AtlasRect(192, 64, 64, 64)
    };

    /// Functional interface sampling unbounded linear RGB radiance for a unit world direction.
    @FunctionalInterface
    private interface RadianceSampler {
        /// Writes linear RGB radiance into {@code out[0..2]} for unit direction {@code (dx, dy, dz)}.
        void sample(float dx, float dy, float dz, float[] out);
    }

    /// Origin kind.
    private final Kind kind;
    /// Linear RGBA8 octahedral mip atlas texture ({@code 256 x 128}).
    private final Texture3D octahedralAtlas;
    /// Active backdrop rendering mode.
    private final EnvironmentBackdrop backdrop;
    /// Non-negative linear intensity scale applied on sampling.
    private final float intensity;

    /// Creates an immutable environment descriptor.
    private Environment3D(Kind kind, Texture3D octahedralAtlas, EnvironmentBackdrop backdrop, float intensity) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.octahedralAtlas = Objects.requireNonNull(octahedralAtlas, "octahedralAtlas");
        this.backdrop = Objects.requireNonNull(backdrop, "backdrop");
        this.intensity = Light3D.requireNonNegativeFinite(intensity, "intensity");
    }

    /// Returns the lazily cached procedural softbox studio environment.
    public static Environment3D studio() {
        @Nullable Environment3D cached = STUDIO_SINGLETON;
        if (cached == null) {
            Texture3D atlas = buildAtlas(Environment3D::sampleStudioRoom);
            cached = new Environment3D(Kind.STUDIO, atlas, EnvironmentBackdrop.SOLID_COLOR, 1.0f);
            STUDIO_SINGLETON = cached;
        }
        return cached;
    }

    /// Returns the lazily cached procedural neutral dome environment for CAD and product inspection.
    public static Environment3D neutral() {
        @Nullable Environment3D cached = NEUTRAL_SINGLETON;
        if (cached == null) {
            Texture3D atlas = buildAtlas(Environment3D::sampleNeutralDome);
            cached = new Environment3D(Kind.NEUTRAL, atlas, EnvironmentBackdrop.SOLID_COLOR, 1.0f);
            NEUTRAL_SINGLETON = cached;
        }
        return cached;
    }

    /// Prefilters an equirectangular latitude-longitude panorama into the compact {@code 256 x 128} octahedral atlas.
    ///
    /// Supports {@link PixelFormat#RGBA8_UNORM}, {@link PixelFormat#BGRA8_UNORM}, {@link PixelFormat#RGBA16_UNORM},
    /// {@link PixelFormat#RGBA16_FLOAT}, and {@link PixelFormat#R8_UNORM}.
    public static Environment3D fromEquirectangular(PixelBuffer image) {
        Objects.requireNonNull(image, "image");
        if (image.isClosed()) {
            throw new IllegalStateException("PixelBuffer is closed");
        }
        int w = image.width();
        int h = image.height();
        int stride = image.strideBytes();
        PixelFormat format = image.pixelFormat();
        boolean isSrgb = image.colorSpace() == ColorSpace.SRGB;
        MemorySegment seg = image.segment();

        // Snapshot into linear float RGB so atlas generation is safe and fast across all pixel formats.
        float[] linearRgb = new float[w * h * 3];
        for (int y = 0; y < h; y++) {
            long rowOff = (long) y * stride;
            for (int x = 0; x < w; x++) {
                int dst = (y * w + x) * 3;
                float r = 0f, g = 0f, b = 0f;
                switch (format) {
                    case RGBA8_UNORM -> {
                        long o = rowOff + x * 4L;
                        int rb = seg.get(ValueLayout.JAVA_BYTE, o) & 0xff;
                        int gb = seg.get(ValueLayout.JAVA_BYTE, o + 1) & 0xff;
                        int bb = seg.get(ValueLayout.JAVA_BYTE, o + 2) & 0xff;
                        r = isSrgb ? Color.srgb8ToLinear(rb) : rb / 255f;
                        g = isSrgb ? Color.srgb8ToLinear(gb) : gb / 255f;
                        b = isSrgb ? Color.srgb8ToLinear(bb) : bb / 255f;
                    }
                    case BGRA8_UNORM -> {
                        long o = rowOff + x * 4L;
                        int bb = seg.get(ValueLayout.JAVA_BYTE, o) & 0xff;
                        int gb = seg.get(ValueLayout.JAVA_BYTE, o + 1) & 0xff;
                        int rb = seg.get(ValueLayout.JAVA_BYTE, o + 2) & 0xff;
                        r = isSrgb ? Color.srgb8ToLinear(rb) : rb / 255f;
                        g = isSrgb ? Color.srgb8ToLinear(gb) : gb / 255f;
                        b = isSrgb ? Color.srgb8ToLinear(bb) : bb / 255f;
                    }
                    case RGBA16_UNORM -> {
                        long o = rowOff + x * 8L;
                        r = (seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, o) & 0xffff) / 65535f;
                        g = (seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, o + 2) & 0xffff) / 65535f;
                        b = (seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, o + 4) & 0xffff) / 65535f;
                        if (isSrgb) {
                            r = Color.srgbToLinear(r);
                            g = Color.srgbToLinear(g);
                            b = Color.srgbToLinear(b);
                        }
                    }
                    case RGBA16_FLOAT -> {
                        long o = rowOff + x * 8L;
                        r = sanitizeRadiance(Float.float16ToFloat(seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, o)));
                        g = sanitizeRadiance(Float.float16ToFloat(seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, o + 2)));
                        b = sanitizeRadiance(Float.float16ToFloat(seg.get(ValueLayout.JAVA_SHORT_UNALIGNED, o + 4)));
                    }
                    case R8_UNORM -> {
                        int rb = seg.get(ValueLayout.JAVA_BYTE, rowOff + x) & 0xff;
                        float l = isSrgb ? Color.srgb8ToLinear(rb) : rb / 255f;
                        r = l;
                        g = l;
                        b = l;
                    }
                }
                linearRgb[dst] = r;
                linearRgb[dst + 1] = g;
                linearRgb[dst + 2] = b;
            }
        }

        RadianceSampler sampler = (dx, dy, dz, out) -> {
            float u = (float) (0.5 + Math.atan2(dz, dx) / TWO_PI);
            float v = (float) (0.5 - Math.asin(Math.clamp(dy, -1f, 1f)) / Math.PI);
            u -= (float) Math.floor(u);
            v = Math.clamp(v, 0f, 1f);
            float fx = u * w - 0.5f;
            float fy = v * h - 0.5f;
            int ix = (int) Math.floor(fx);
            int iy = (int) Math.floor(fy);
            float tx = fx - ix;
            float ty = fy - iy;
            int x0 = Math.floorMod(ix, w);
            int x1 = Math.floorMod(ix + 1, w);
            int y0 = Math.clamp(iy, 0, h - 1);
            int y1 = Math.clamp(iy + 1, 0, h - 1);
            int o00 = (y0 * w + x0) * 3;
            int o10 = (y0 * w + x1) * 3;
            int o01 = (y1 * w + x0) * 3;
            int o11 = (y1 * w + x1) * 3;
            for (int c = 0; c < 3; c++) {
                float top = linearRgb[o00 + c] + (linearRgb[o10 + c] - linearRgb[o00 + c]) * tx;
                float bot = linearRgb[o01 + c] + (linearRgb[o11 + c] - linearRgb[o01 + c]) * tx;
                out[c] = top + (bot - top) * ty;
            }
        };
        Texture3D atlas = buildAtlas(sampler);
        return new Environment3D(Kind.CUSTOM, atlas, EnvironmentBackdrop.SOLID_COLOR, 1.0f);
    }

    /// Returns the pixel sub-rectangle for atlas mip level {@code 0..4}.
    public static AtlasRect atlasMipRect(int mipLevel) {
        if (mipLevel < 0 || mipLevel >= MIP_RECTS.length) {
            throw new IllegalArgumentException("mipLevel must be in 0..4, got " + mipLevel);
        }
        return MIP_RECTS[mipLevel];
    }

    /// Encodes a unit direction vector into octahedral UV coordinates {@code [u, v]} in {@code [0, 1]^2}.
    public static float[] octahedralEncode(Vec3 dir) {
        Objects.requireNonNull(dir, "dir");
        float[] uv = new float[2];
        encodeOctahedral(dir.x(), dir.y(), dir.z(), uv);
        return uv;
    }

    /// Decodes octahedral UV coordinates {@code (u, v)} in {@code [0, 1]^2} back into a unit direction vector.
    public static Vec3 octahedralDecode(float u, float v) {
        float fx = u * 2f - 1f;
        float fy = v * 2f - 1f;
        float fz = 1f - Math.abs(fx) - Math.abs(fy);
        if (fz < 0f) {
            float ox = (1f - Math.abs(fy)) * (fx >= 0f ? 1f : -1f);
            float oy = (1f - Math.abs(fx)) * (fy >= 0f ? 1f : -1f);
            fx = ox;
            fy = oy;
        }
        return Light3D.normalizeOrDefault(new Vec3(fx, fy, fz), Vec3.UNIT_Y);
    }

    /// Zero-allocation octahedral encoder writing {@code [u, v]} into {@code out[0..1]}.
    static void encodeOctahedral(float dx, float dy, float dz, float[] out) {
        float l1 = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
        if (!(l1 > 1e-8f) || !Float.isFinite(l1)) {
            out[0] = 0.5f;
            out[1] = 0.5f;
            return;
        }
        float invL1 = 1f / l1;
        float px = dx * invL1;
        float py = dy * invL1;
        if (dz < 0f) {
            float ox = (1f - Math.abs(py)) * (px >= 0f ? 1f : -1f);
            float oy = (1f - Math.abs(px)) * (py >= 0f ? 1f : -1f);
            px = ox;
            py = oy;
        }
        out[0] = px * 0.5f + 0.5f;
        out[1] = py * 0.5f + 0.5f;
    }

    /// Origin category of this environment.
    public Kind kind() { return kind; }

    /// Compact {@code 256 x 128} linear RGBA8 octahedral mip atlas texture.
    public Texture3D octahedralAtlas() { return octahedralAtlas; }

    /// Backdrop rendering policy associated with this environment.
    public EnvironmentBackdrop backdrop() { return backdrop; }

    /// Linear intensity multiplier applied during IBL and environment sampling.
    public float intensity() { return intensity; }

    /// Returns a copy of this environment using {@code nextBackdrop}, sharing the prefiltered atlas.
    public Environment3D withBackdrop(EnvironmentBackdrop nextBackdrop) {
        if (nextBackdrop == backdrop) return this;
        return new Environment3D(kind, octahedralAtlas, nextBackdrop, intensity);
    }

    /// Returns a copy of this environment scaled by {@code nextIntensity}, sharing the prefiltered atlas.
    public Environment3D withIntensity(float nextIntensity) {
        float validated = Light3D.requireNonNegativeFinite(nextIntensity, "intensity");
        if (validated == intensity) return this;
        return new Environment3D(kind, octahedralAtlas, backdrop, validated);
    }

    /// Samples sharp environment radiance (roughness {@code 0}) along {@code dir}.
    public Vec3 sampleEnvironment(Vec3 dir) {
        float[] out = new float[3];
        float[] uv = new float[2];
        sampleEnvironmentInto(dir.x(), dir.y(), dir.z(), out, uv);
        return new Vec3(out[0], out[1], out[2]);
    }

    /// Samples cosine-weighted diffuse irradiance divided by {@code PI} along surface normal {@code normal}.
    public Vec3 sampleDiffuseIrradiance(Vec3 normal) {
        float[] out = new float[3];
        float[] uv = new float[2];
        sampleDiffuseIrradianceInto(normal.x(), normal.y(), normal.z(), out, uv);
        return new Vec3(out[0], out[1], out[2]);
    }

    /// Samples GGX-prefiltered specular radiance along reflection direction {@code reflDir} for {@code roughness} in {@code [0, 1]}.
    public Vec3 sampleSpecularPrefiltered(Vec3 reflDir, float roughness) {
        float[] out = new float[3];
        float[] uv = new float[2];
        sampleSpecularPrefilteredInto(reflDir.x(), reflDir.y(), reflDir.z(), roughness, out, uv);
        return new Vec3(out[0], out[1], out[2]);
    }

    /// Zero-allocation sharp environment sample writing linear RGB into {@code out[0..2]}.
    void sampleEnvironmentInto(float dx, float dy, float dz, float[] out, float[] uvTmp) {
        encodeOctahedral(dx, dy, dz, uvTmp);
        sampleRect(MIP_RECTS[0], uvTmp[0], uvTmp[1], out);
        out[0] *= intensity;
        out[1] *= intensity;
        out[2] *= intensity;
    }

    /// Zero-allocation diffuse irradiance sample ({@code E / PI}) writing linear RGB into {@code out[0..2]}.
    void sampleDiffuseIrradianceInto(float nx, float ny, float nz, float[] out, float[] uvTmp) {
        encodeOctahedral(nx, ny, nz, uvTmp);
        sampleRect(MIP_RECTS[DIFFUSE_IRRADIANCE_LEVEL], uvTmp[0], uvTmp[1], out);
        out[0] *= intensity;
        out[1] *= intensity;
        out[2] *= intensity;
    }

    /// Zero-allocation roughness-blended specular prefiltered sample writing linear RGB into {@code out[0..2]}.
    void sampleSpecularPrefilteredInto(float rx, float ry, float rz, float roughness,
                                       float[] out, float[] uvTmp) {
        float clampedR = Math.clamp(roughness, 0f, 1f);
        float scaled = clampedR * 3f;
        int lo = Math.min(2, (int) scaled);
        int hi = lo + 1;
        float t = Math.clamp(scaled - lo, 0f, 1f);

        encodeOctahedral(rx, ry, rz, uvTmp);
        sampleRect(MIP_RECTS[lo], uvTmp[0], uvTmp[1], out);
        if (t > 1e-4f) {
            float r0 = out[0], g0 = out[1], b0 = out[2];
            sampleRect(MIP_RECTS[hi], uvTmp[0], uvTmp[1], out);
            out[0] = (r0 + (out[0] - r0) * t) * intensity;
            out[1] = (g0 + (out[1] - g0) * t) * intensity;
            out[2] = (b0 + (out[2] - b0) * t) * intensity;
        } else {
            out[0] *= intensity;
            out[1] *= intensity;
            out[2] *= intensity;
        }
    }

    /// Bilinearly samples a single atlas sub-rectangle, clamping coordinates strictly inside its bounds.
    private void sampleRect(AtlasRect rect, float u, float v, float[] out) {
        float fx = Math.clamp(u, 0f, 1f) * rect.width() - 0.5f;
        float fy = Math.clamp(v, 0f, 1f) * rect.height() - 0.5f;
        int ix = (int) Math.floor(fx);
        int iy = (int) Math.floor(fy);
        float tx = Math.clamp(fx - ix, 0f, 1f);
        float ty = Math.clamp(fy - iy, 0f, 1f);

        int x0 = rect.x() + Math.clamp(ix, 0, rect.width() - 1);
        int x1 = rect.x() + Math.clamp(ix + 1, 0, rect.width() - 1);
        int y0 = rect.y() + Math.clamp(iy, 0, rect.height() - 1);
        int y1 = rect.y() + Math.clamp(iy + 1, 0, rect.height() - 1);

        int o00 = (y0 * ATLAS_WIDTH + x0) * 4;
        int o10 = (y0 * ATLAS_WIDTH + x1) * 4;
        int o01 = (y1 * ATLAS_WIDTH + x0) * 4;
        int o11 = (y1 * ATLAS_WIDTH + x1) * 4;

        float scale = MAX_RADIANCE / 255f;
        for (int c = 0; c < 3; c++) {
            float c00 = octahedralAtlas.sampleByte(o00 + c);
            float c10 = octahedralAtlas.sampleByte(o10 + c);
            float c01 = octahedralAtlas.sampleByte(o01 + c);
            float c11 = octahedralAtlas.sampleByte(o11 + c);
            float top = c00 + (c10 - c00) * tx;
            float bot = c01 + (c11 - c01) * tx;
            out[c] = (top + (bot - top) * ty) * scale;
        }
    }

    /// Synthesizes and prefilters all 5 atlas regions for the provided directional radiance function.
    private static Texture3D buildAtlas(RadianceSampler source) {
        byte[] pixels = new byte[ATLAS_BYTE_SIZE];
        float[] rad = new float[3];
        float[] sampleRad = new float[3];

        // Level 0: crisp environment radiance (roughness 0.0)
        AtlasRect r0 = MIP_RECTS[0];
        for (int py = 0; py < r0.height(); py++) {
            float v = (py + 0.5f) / r0.height();
            for (int px = 0; px < r0.width(); px++) {
                float u = (px + 0.5f) / r0.width();
                Vec3 dir = octahedralDecode(u, v);
                source.sample(dir.x(), dir.y(), dir.z(), rad);
                writeTexel(pixels, r0.x() + px, r0.y() + py, rad[0], rad[1], rad[2]);
            }
        }

        // Levels 1..3: GGX importance-sampled prefiltered specular
        for (int level = 1; level <= 3; level++) {
            AtlasRect rect = MIP_RECTS[level];
            float roughness = SPECULAR_ROUGHNESS[level];
            float alpha = roughness * roughness;
            float a2 = alpha * alpha;
            int sampleCount = 64;
            for (int py = 0; py < rect.height(); py++) {
                float v = (py + 0.5f) / rect.height();
                for (int px = 0; px < rect.width(); px++) {
                    float u = (px + 0.5f) / rect.width();
                    Vec3 n = octahedralDecode(u, v);
                    float nx = n.x(), ny = n.y(), nz = n.z();
                    // Construct orthonormal tangent frame around n.
                    float upX = Math.abs(nz) < 0.999f ? 0f : 1f;
                    float upY = 0f;
                    float upZ = Math.abs(nz) < 0.999f ? 1f : 0f;
                    float tx = upY * nz - upZ * ny;
                    float ty = upZ * nx - upX * nz;
                    float tz = upX * ny - upY * nx;
                    float tLen = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
                    tx /= tLen;
                    ty /= tLen;
                    tz /= tLen;
                    float bx = ny * tz - nz * ty;
                    float by = nz * tx - nx * tz;
                    float bz = nx * ty - ny * tx;

                    float accR = 0f, accG = 0f, accB = 0f, totalWeight = 0f;
                    for (int s = 0; s < sampleCount; s++) {
                        float xi1 = (s + 0.5f) / sampleCount;
                        float xi2 = radicalInverseVdC(s);
                        float phi = (float) (TWO_PI * xi1);
                        float cosTheta = (float) Math.sqrt((1f - xi2) / (1f + (a2 - 1f) * xi2));
                        float sinTheta = (float) Math.sqrt(Math.max(0f, 1f - cosTheta * cosTheta));
                        float hxLocal = (float) Math.cos(phi) * sinTheta;
                        float hyLocal = (float) Math.sin(phi) * sinTheta;

                        float hx = tx * hxLocal + bx * hyLocal + nx * cosTheta;
                        float hy = ty * hxLocal + by * hyLocal + ny * cosTheta;
                        float hz = tz * hxLocal + bz * hyLocal + nz * cosTheta;

                        float vDotH = nx * hx + ny * hy + nz * hz;
                        float lx = 2f * vDotH * hx - nx;
                        float ly = 2f * vDotH * hy - ny;
                        float lz = 2f * vDotH * hz - nz;
                        float nDotL = nx * lx + ny * ly + nz * lz;
                        if (nDotL > 0f) {
                            source.sample(lx, ly, lz, sampleRad);
                            accR += sanitizeRadiance(sampleRad[0]) * nDotL;
                            accG += sanitizeRadiance(sampleRad[1]) * nDotL;
                            accB += sanitizeRadiance(sampleRad[2]) * nDotL;
                            totalWeight += nDotL;
                        }
                    }
                    if (totalWeight > 1e-5f) {
                        float inv = 1f / totalWeight;
                        writeTexel(pixels, rect.x() + px, rect.y() + py, accR * inv, accG * inv, accB * inv);
                    } else {
                        source.sample(nx, ny, nz, rad);
                        writeTexel(pixels, rect.x() + px, rect.y() + py, rad[0], rad[1], rad[2]);
                    }
                }
            }
        }

        // Level 4: cosine-weighted diffuse irradiance / PI
        AtlasRect diff = MIP_RECTS[DIFFUSE_IRRADIANCE_LEVEL];
        int diffSamples = 128;
        for (int py = 0; py < diff.height(); py++) {
            float v = (py + 0.5f) / diff.height();
            for (int px = 0; px < diff.width(); px++) {
                float u = (px + 0.5f) / diff.width();
                Vec3 n = octahedralDecode(u, v);
                float nx = n.x(), ny = n.y(), nz = n.z();
                float upX = Math.abs(nz) < 0.999f ? 0f : 1f;
                float upY = 0f;
                float upZ = Math.abs(nz) < 0.999f ? 1f : 0f;
                float tx = upY * nz - upZ * ny;
                float ty = upZ * nx - upX * nz;
                float tz = upX * ny - upY * nx;
                float tLen = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
                tx /= tLen;
                ty /= tLen;
                tz /= tLen;
                float bx = ny * tz - nz * ty;
                float by = nz * tx - nx * tz;
                float bz = nx * ty - ny * tx;

                float accR = 0f, accG = 0f, accB = 0f;
                for (int s = 0; s < diffSamples; s++) {
                    float xi1 = (s + 0.5f) / diffSamples;
                    float xi2 = radicalInverseVdC(s);
                    // Cosine-weighted hemisphere sampling: PDF = cos(theta) / PI, so average radiance == E / PI.
                    float phi = (float) (TWO_PI * xi1);
                    float r = (float) Math.sqrt(xi2);
                    float sx = r * (float) Math.cos(phi);
                    float sy = r * (float) Math.sin(phi);
                    float sz = (float) Math.sqrt(Math.max(0f, 1f - xi2));
                    float lx = tx * sx + bx * sy + nx * sz;
                    float ly = ty * sx + by * sy + ny * sz;
                    float lz = tz * sx + bz * sy + nz * sz;
                    source.sample(lx, ly, lz, sampleRad);
                    accR += sanitizeRadiance(sampleRad[0]);
                    accG += sanitizeRadiance(sampleRad[1]);
                    accB += sanitizeRadiance(sampleRad[2]);
                }
                float inv = 1f / diffSamples;
                writeTexel(pixels, diff.x() + px, diff.y() + py, accR * inv, accG * inv, accB * inv);
            }
        }

        return Texture3D.ofRGBA8(ATLAS_WIDTH, ATLAS_HEIGHT, pixels, GPUSamplerDescriptor.LINEAR_CLAMP, false);
    }

    /// Procedural three.js {@code RoomEnvironment}-style softbox studio radiance field.
    private static void sampleStudioRoom(float dx, float dy, float dz, float[] out) {
        // Soft room wall/ceiling/floor bounce base.
        float upMix = Math.clamp(dy * 0.5f + 0.5f, 0f, 1f);
        float r = 0.16f + (0.48f - 0.16f) * upMix;
        float g = 0.17f + (0.50f - 0.17f) * upMix;
        float b = 0.19f + (0.54f - 0.19f) * upMix;

        // Subtle warm/cool architectural room wrap.
        float horizon = Math.max(0f, 1f - Math.abs(dy) * 2.2f);
        r += horizon * 0.10f;
        g += horizon * 0.10f;
        b += horizon * 0.11f;

        // Bright overhead softbox (+Y).
        float topBox = softboxPanel(dx, dy, dz, 0f, 1f, 0f, 0.52f, 0.16f);
        r += topBox * 3.1f;
        g += topBox * 3.1f;
        b += topBox * 3.2f;

        // Warm right key softbox (+X, +Y, +Z).
        float keyBox = softboxPanel(dx, dy, dz, 0.65f, 0.48f, 0.59f, 0.42f, 0.18f);
        r += keyBox * 3.2f;
        g += keyBox * 2.8f;
        b += keyBox * 2.25f;

        // Cool left fill softbox (-X, +Y, +Z).
        float fillBox = softboxPanel(dx, dy, dz, -0.78f, 0.35f, 0.52f, 0.38f, 0.22f);
        r += fillBox * 1.15f;
        g += fillBox * 1.50f;
        b += fillBox * 2.05f;

        // Soft rear rim highlight (-Z, +Y).
        float rimBox = softboxPanel(dx, dy, dz, -0.15f, 0.55f, -0.82f, 0.34f, 0.22f);
        r += rimBox * 1.65f;
        g += rimBox * 1.75f;
        b += rimBox * 1.95f;

        out[0] = r;
        out[1] = g;
        out[2] = b;
    }

    /// Procedural clean sky-to-ground studio dome for neutral product/CAD inspection.
    private static void sampleNeutralDome(float dx, float dy, float dz, float[] out) {
        float t = Math.clamp(dy * 0.5f + 0.5f, 0f, 1f);
        float r, g, b;
        if (dy >= 0f) {
            float k = (float) Math.pow(Math.clamp(dy, 0f, 1f), 0.7);
            r = 0.72f + (0.95f - 0.72f) * k;
            g = 0.74f + (0.98f - 0.74f) * k;
            b = 0.78f + (1.08f - 0.78f) * k;
        } else {
            float k = Math.clamp(-dy, 0f, 1f);
            r = 0.72f + (0.22f - 0.72f) * k;
            g = 0.74f + (0.23f - 0.74f) * k;
            b = 0.78f + (0.25f - 0.78f) * k;
        }
        // Soft diffused overhead skylight highlight.
        float zenith = softboxPanel(dx, dy, dz, 0.22f, 0.94f, 0.26f, 0.55f, 0.28f);
        r += zenith * (0.9f + 0.2f * t);
        g += zenith * (0.92f + 0.2f * t);
        b += zenith * (0.96f + 0.2f * t);
        out[0] = r;
        out[1] = g;
        out[2] = b;
    }

    /// Evaluates a soft-edged angular studio panel mask centered on {@code (px, py, pz)}.
    private static float softboxPanel(float dx, float dy, float dz,
                                      float px, float py, float pz,
                                      float cosCenter, float softness) {
        float d = dx * px + dy * py + dz * pz;
        float t = Math.clamp((d - cosCenter) / Math.max(1e-4f, softness), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    /// Packs scaled linear RGB radiance into RGBA8 at {@code (x, y)}.
    private static void writeTexel(byte[] pixels, int x, int y, float r, float g, float b) {
        int off = (y * ATLAS_WIDTH + x) * 4;
        float invMax = 1f / MAX_RADIANCE;
        pixels[off] = (byte) Math.clamp(Math.round(sanitizeRadiance(r) * invMax * 255f), 0, 255);
        pixels[off + 1] = (byte) Math.clamp(Math.round(sanitizeRadiance(g) * invMax * 255f), 0, 255);
        pixels[off + 2] = (byte) Math.clamp(Math.round(sanitizeRadiance(b) * invMax * 255f), 0, 255);
        pixels[off + 3] = (byte) 255;
    }

    /// Replaces non-finite or negative radiance samples with zero.
    private static float sanitizeRadiance(float v) {
        return Float.isFinite(v) && v > 0f ? v : 0f;
    }

    /// Van der Corput radical inverse in base 2 for deterministic Hammersley sampling.
    private static float radicalInverseVdC(int bits) {
        int b = bits;
        b = (b << 16) | (b >>> 16);
        b = ((b & 0x55555555) << 1) | ((b & 0xAAAAAAAA) >>> 1);
        b = ((b & 0x33333333) << 2) | ((b & 0xCCCCCCCC) >>> 2);
        b = ((b & 0x0F0F0F0F) << 4) | ((b & 0xF0F0F0F0) >>> 4);
        b = ((b & 0x00FF00FF) << 8) | ((b & 0xFF00FF00) >>> 8);
        return (b & 0xFFFFFFFFL) * 2.3283064365386963e-10f;
    }
}
