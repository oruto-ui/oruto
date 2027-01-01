package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.MeshWidget;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.RadialGradient;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.TriangleMesh;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Responsive deep-space canvas featuring a rotating 3D-tilted spiral galaxy (Astra promo style).
@NotNullByDefault
final class FluidMeshCanvas extends MeshWidget implements FrameTicker {
    /// Number of distant static void stars.
    private static final int FIELD_STAR_COUNT = 90;
    /// Normalized horizontal void star coordinates.
    private static final float @Unmodifiable [] FIELD_U = new float[FIELD_STAR_COUNT];
    /// Normalized vertical void star coordinates.
    private static final float @Unmodifiable [] FIELD_V = new float[FIELD_STAR_COUNT];
    /// Void star radii in logical pixels.
    private static final float @Unmodifiable [] FIELD_R = new float[FIELD_STAR_COUNT];
    /// Void star baseline opacity.
    private static final float @Unmodifiable [] FIELD_ALPHA = new float[FIELD_STAR_COUNT];
    /// Void star packed RGB tints.
    private static final int @Unmodifiable [] FIELD_RGB = new int[FIELD_STAR_COUNT];
    /// Void star scintillation phase offsets.
    private static final float @Unmodifiable [] FIELD_PHASE = new float[FIELD_STAR_COUNT];

    /// Number of stars orbiting inside the three-population spiral galaxy.
    private static final int GALAXY_STAR_COUNT = 660;
    /// Normalized galactic radii in [0.01, 1.0].
    private static final float @Unmodifiable [] GAL_R = new float[GALAXY_STAR_COUNT];
    /// Intrinsic polar angles in radians along the logarithmic spiral arms.
    private static final float @Unmodifiable [] GAL_ANGLE = new float[GALAXY_STAR_COUNT];
    /// Intrinsic star core radii in logical pixels.
    private static final float @Unmodifiable [] GAL_SIZE = new float[GALAXY_STAR_COUNT];
    /// Intrinsic baseline star opacity.
    private static final float @Unmodifiable [] GAL_ALPHA = new float[GALAXY_STAR_COUNT];
    /// Spectral RGB star colors by galactic radius.
    private static final int @Unmodifiable [] GAL_RGB = new int[GALAXY_STAR_COUNT];
    /// Scintillation phase offsets for galactic stars.
    private static final float @Unmodifiable [] GAL_PHASE = new float[GALAXY_STAR_COUNT];

    /// Number of soft rotating nebula mist wisps embedded along the primary spiral arms.
    private static final int NEBULA_COUNT = 14;
    /// Normalized radial positions of nebula wisps.
    private static final float @Unmodifiable [] NEB_R = new float[NEBULA_COUNT];
    /// Intrinsic polar angles of nebula wisps.
    private static final float @Unmodifiable [] NEB_ANGLE = new float[NEBULA_COUNT];
    /// Wisp radii relative to the galactic major radius.
    private static final float @Unmodifiable [] NEB_SIZE = new float[NEBULA_COUNT];
    /// Packed RGB colors (without alpha) for nebula wisps.
    private static final int @Unmodifiable [] NEB_RGB = new int[NEBULA_COUNT];
    /// Low peak opacity bytes (22..32) for seamless Gaussian mist layering.
    private static final int @Unmodifiable [] NEB_ALPHA = new int[NEBULA_COUNT];

    /// Number of subtle rotating 4-point diffraction star glints on the arms.
    private static final int HERO_COUNT = 6;
    /// Normalized radii of hero arm stars.
    private static final float @Unmodifiable [] HERO_R = new float[HERO_COUNT];
    /// Intrinsic polar angles of hero arm stars.
    private static final float @Unmodifiable [] HERO_ANGLE = new float[HERO_COUNT];
    /// Spike lengths in logical pixels.
    private static final float @Unmodifiable [] HERO_SPIKE = new float[HERO_COUNT];
    /// Packed RGB tints of hero stars.
    private static final int @Unmodifiable [] HERO_RGB = new int[HERO_COUNT];

    /// Diagonal tilt angle of the galactic plane in radians.
    private static final float PLANE_TILT = -0.18f;
    /// Cosine of galactic plane inclination.
    private static final float COS_TILT = (float) Math.cos(PLANE_TILT);
    /// Sine of galactic plane inclination.
    private static final float SIN_TILT = (float) Math.sin(PLANE_TILT);
    /// Elliptical vertical foreshortening factor for 3D oblique perspective.
    private static final float DISK_TILT_Y = 0.36f;

    /// Core spectral tints.
    private static final int @Unmodifiable [] CORE_TINTS = {0xffffff, 0xfff6e8, 0xe0f2fe};
    /// Mid spiral-arm O/B star tints.
    private static final int @Unmodifiable [] ARM_TINTS = {0xffffff, 0xdbeafe, 0x7dd3fc, 0x93c5fd};
    /// Outer dusty arm tints.
    private static final int @Unmodifiable [] OUTER_TINTS = {0xa5b4fc, 0xc4b5fd, 0xcfe8ff};
    /// Distant field star tints.
    private static final int @Unmodifiable [] FIELD_TINTS = {0xffffff, 0xcfe8ff, 0x93c5fd, 0xfff5e4, 0xd8b4fe};
    /// Subtle deep-space spiral mist RGB palette (never opaque white).
    private static final int @Unmodifiable [] NEBULA_RGB_PALETTE = {
            0x1d4ed8, 0x2563eb, 0x0284c7, 0x6366f1, 0x7c3aed
    };

    static {
        long seed = 0x51a7_a574_a0c0_2026L;
        // Distant static field stars across the near-black void.
        for (int i = 0; i < FIELD_STAR_COUNT; i++) {
            seed = nextRand(seed);
            FIELD_U[i] = randFloat(seed);
            seed = nextRand(seed);
            FIELD_V[i] = randFloat(seed);
            seed = nextRand(seed);
            float sp = randFloat(seed);
            FIELD_R[i] = 0.45f + sp * sp * 0.65f;
            seed = nextRand(seed);
            FIELD_ALPHA[i] = 0.18f + randFloat(seed) * 0.54f;
            seed = nextRand(seed);
            FIELD_RGB[i] = FIELD_TINTS[(int) (randFloat(seed) * FIELD_TINTS.length)];
            seed = nextRand(seed);
            FIELD_PHASE[i] = randFloat(seed) * 6.283185f;
        }
        // Population 1: dense sparkling galactic nucleus (100 stars).
        for (int i = 0; i < 100; i++) {
            seed = nextRand(seed);
            float u = randFloat(seed);
            float r = 0.01f + u * u * 0.24f;
            seed = nextRand(seed);
            GAL_R[i] = r;
            GAL_ANGLE[i] = randFloat(seed) * 6.283185f;
            seed = nextRand(seed);
            float sp = randFloat(seed);
            GAL_SIZE[i] = 0.50f + sp * sp * 0.85f;
            seed = nextRand(seed);
            GAL_ALPHA[i] = 0.42f + randFloat(seed) * 0.54f;
            seed = nextRand(seed);
            GAL_RGB[i] = CORE_TINTS[(int) (randFloat(seed) * CORE_TINTS.length)];
            seed = nextRand(seed);
            GAL_PHASE[i] = randFloat(seed) * 6.283185f;
        }
        // Population 2: fine spiral dust-lane micro-stars (340 stars).
        for (int i = 100; i < 440; i++) {
            seed = nextRand(seed);
            float u = randFloat(seed);
            float r = 0.08f + (float) Math.pow(u, 1.15) * 0.92f;
            boolean spur = (i % 4 == 3);
            float armBase = spur
                    ? ((i / 4) % 2 == 0 ? 1.5707964f : 4.712389f)
                    : ((i % 2) * 3.1415927f);
            seed = nextRand(seed);
            float g1 = randFloat(seed);
            seed = nextRand(seed);
            float g2 = randFloat(seed);
            seed = nextRand(seed);
            float g3 = randFloat(seed);
            float scatter = (g1 + g2 + g3 - 1.5f) * (0.07f + 0.28f * r) * (spur ? 1.25f : 1.0f);
            GAL_R[i] = r;
            GAL_ANGLE[i] = armBase + r * 4.6f + scatter;
            seed = nextRand(seed);
            GAL_SIZE[i] = 0.45f + randFloat(seed) * 0.50f;
            seed = nextRand(seed);
            GAL_ALPHA[i] = 0.18f + randFloat(seed) * 0.38f;
            seed = nextRand(seed);
            int[] palette = r < 0.26f ? CORE_TINTS : (r < 0.72f ? ARM_TINTS : OUTER_TINTS);
            GAL_RGB[i] = palette[(int) (randFloat(seed) * palette.length)];
            seed = nextRand(seed);
            GAL_PHASE[i] = randFloat(seed) * 6.283185f;
        }
        // Population 3: bright O/B ridge stars tightly tracing both main spiral arms (220 stars).
        for (int i = 440; i < GALAXY_STAR_COUNT; i++) {
            seed = nextRand(seed);
            float u = randFloat(seed);
            float r = 0.08f + (float) Math.pow(u, 1.10) * 0.90f;
            float armBase = (i % 2) * 3.1415927f;
            seed = nextRand(seed);
            float g1 = randFloat(seed);
            seed = nextRand(seed);
            float g2 = randFloat(seed);
            float scatter = (g1 + g2 - 1.0f) * (0.04f + 0.16f * r);
            GAL_R[i] = r;
            GAL_ANGLE[i] = armBase + r * 4.6f + scatter;
            seed = nextRand(seed);
            float sp = randFloat(seed);
            GAL_SIZE[i] = 0.75f + sp * sp * 0.90f;
            seed = nextRand(seed);
            GAL_ALPHA[i] = 0.48f + randFloat(seed) * 0.50f;
            seed = nextRand(seed);
            int[] palette = r < 0.22f ? CORE_TINTS : (r < 0.70f ? ARM_TINTS : OUTER_TINTS);
            GAL_RGB[i] = palette[(int) (randFloat(seed) * palette.length)];
            seed = nextRand(seed);
            GAL_PHASE[i] = randFloat(seed) * 6.283185f;
        }
        // Soft deep-toned Gaussian mist wisps along both primary spiral arms.
        for (int i = 0; i < NEBULA_COUNT; i++) {
            float frac = i / (float) (NEBULA_COUNT - 1);
            float r = 0.18f + frac * 0.62f;
            float armBase = (i % 2) * 3.1415927f;
            seed = nextRand(seed);
            float jitter = (randFloat(seed) - 0.5f) * 0.14f;
            NEB_R[i] = r;
            NEB_ANGLE[i] = armBase + r * 4.6f + jitter;
            NEB_SIZE[i] = 0.16f + 0.08f * (1.0f - frac * 0.4f);
            NEB_RGB[i] = NEBULA_RGB_PALETTE[i % NEBULA_RGB_PALETTE.length];
            seed = nextRand(seed);
            NEB_ALPHA[i] = 0x16 + Math.round(randFloat(seed) * 0x0a);
        }
        // Six subtle rotating diffraction glints embedded on the primary spiral arms.
        float[] heroRadii = {0.26f, 0.42f, 0.55f, 0.64f, 0.78f, 0.85f};
        float[] heroSpikes = {10f, 8.5f, 9f, 8f, 7f, 6.5f};
        int[] heroColors = {0xffffff, 0xcfe8ff, 0xe0f2fe, 0xfff6e8, 0x93c5fd, 0xc4b5fd};
        for (int i = 0; i < HERO_COUNT; i++) {
            float r = heroRadii[i];
            HERO_R[i] = r;
            HERO_ANGLE[i] = (i % 2) * 3.1415927f + r * 4.6f + (i == 2 ? 0.12f : -0.08f);
            HERO_SPIKE[i] = heroSpikes[i];
            HERO_RGB[i] = heroColors[i];
        }
    }

    /// Advances the deterministic 64-bit LCG state.
    private static long nextRand(long s) {
        return s * 6364136223846793005L + 1442695040888963407L;
    }

    /// Maps upper bits of a 64-bit LCG state to [0, 1).
    private static float randFloat(long s) {
        return ((s >>> 40) & 0xffffff) / (float) (1 << 24);
    }

    /// Shared graphics lab state.
    private final GalleryState state;
    /// Latest displaced void mesh snapshot.
    private TriangleMesh current = fluidMesh(0d);
    /// Continuous rotation angle in radians, preserved cleanly across pause/resume.
    private double currentPhase;
    /// Previous frame timestamp for seamless delta accumulation, or -1 before first tick.
    private long lastTickNanos = -1L;

    /// Creates the galaxy canvas.
    FluidMeshCanvas(GalleryState state) {
        super(fluidMesh(0d));
        this.state = state;
    }

    /// Registers the ticker when mounted.
    @Override
    protected void onMount() {
        runtime().addTicker(mountScope(), this);
        watchPaint(state.meshAnimated::get);
    }

    /// Runs only when animation is active.
    @Override
    public boolean isActive() {
        return state.meshAnimated.peek();
    }

    /// Advances galactic rotation smoothly via clamped frame deltas (~14s per revolution).
    @Override
    public void tick(long nanos) {
        if (!state.meshAnimated.peek()) {
            lastTickNanos = -1L;
            return;
        }
        if (lastTickNanos >= 0L) {
            long dt = nanos - lastTickNanos;
            if (dt > 0L && dt < 250_000_000L) {
                currentPhase += dt * 0.45e-9;
            }
        }
        lastTickNanos = nanos;
        current = fluidMesh(currentPhase);
        runtime().scheduleAfterCommit(() -> markDirty(DirtyDomain.PAINT));
    }

    /// Fills allocated stage bounds.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 640f;
        float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 284f;
        var size = limits.constrain(new Size(w, h));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Draws the deep-space mesh and paints the 3D-tilted rotating spiral galaxy in 1:1 logical pixels.
    @Override
    public void paintOverlay(Canvas canvas, Rect area) {
        if (area.width() <= 0f || area.height() <= 0f) return;
        canvas.withTransform(Affine.scale(area.width() / 640f, area.height() / 240f),
                scaled -> scaled.drawTriangleMesh(current));
        paintGalaxyBackdrop(canvas, area.width(), area.height(), currentPhase);
    }

    /// Builds a 6-stop perceptual Gaussian radial gradient that fades cleanly to zero with no ring edge.
    private static RadialGradient gaussianRadial(float cx, float cy, float radius, int rgb, int peakAlpha) {
        int a0 = Math.clamp(peakAlpha, 0, 255);
        int a1 = Math.round(a0 * 0.62f);
        int a2 = Math.round(a0 * 0.28f);
        int a3 = Math.round(a0 * 0.09f);
        int a4 = Math.round(a0 * 0.018f);
        return Gradient.radial(new Point(cx, cy), radius, List.of(
                new ColorStop(0.00f, Color.argb8((a0 << 24) | rgb)),
                new ColorStop(0.20f, Color.argb8((a1 << 24) | rgb)),
                new ColorStop(0.40f, Color.argb8((a2 << 24) | rgb)),
                new ColorStop(0.60f, Color.argb8((a3 << 24) | rgb)),
                new ColorStop(0.80f, Color.argb8((a4 << 24) | rgb)),
                new ColorStop(1.00f, Color.argb8(rgb))),
                GradientSpread.CLAMP, GradientInterpolation.SRGB);
    }

    /// Paints outer void stars, Gaussian spiral mist wisps, radiant nucleus, 660 stars, and subtle glints.
    private static void paintGalaxyBackdrop(Canvas canvas, float w, float h, double phase) {
        float cx = w * 0.50f;
        float cy = h * 0.52f;
        float majorR = Math.min(w * 0.44f, h * 1.25f);

        // 1. Distant static outer-space field stars with gentle scintillation.
        for (int i = 0; i < FIELD_STAR_COUNT; i++) {
            float sx = FIELD_U[i] * w;
            float sy = FIELD_V[i] * h;
            float twinkle = 0.84f + 0.16f * (float) Math.sin(phase * 2.2 + FIELD_PHASE[i]);
            int aByte = Math.round(Math.clamp(FIELD_ALPHA[i] * twinkle, 0f, 1f) * 255f);
            canvas.fillCircle(sx, sy, FIELD_R[i], Brush.solid(Color.argb8((aByte << 24) | FIELD_RGB[i])));
        }

        // 2. Subtle axis-aligned elliptical galactic disk halo (avoids rotated radial gradient distortion).
        canvas.withTransform(
                Affine.translate(cx, cy).multiply(Affine.scale(1f, 0.44f)),
                disk -> disk.fillCircle(0f, 0f, majorR * 1.02f,
                        gaussianRadial(0f, 0f, majorR * 1.02f, 0x1d4ed8, 0x26)));

        // 3. Soft rotating spiral-arm mist wisps flattened with axis-aligned Gaussian falloff.
        for (int i = 0; i < NEBULA_COUNT; i++) {
            double ang = NEB_ANGLE[i] - phase;
            float lx = (float) Math.cos(ang) * NEB_R[i] * majorR;
            float ly = (float) Math.sin(ang) * NEB_R[i] * majorR * DISK_TILT_Y;
            float sx = cx + lx * COS_TILT - ly * SIN_TILT;
            float sy = cy + lx * SIN_TILT + ly * COS_TILT;
            float cloudR = NEB_SIZE[i] * majorR;
            int rgb = NEB_RGB[i];
            int peakAlpha = NEB_ALPHA[i];
            canvas.withTransform(
                    Affine.translate(sx, sy).multiply(Affine.scale(1f, 0.55f)),
                    wisp -> wisp.fillCircle(0f, 0f, cloudR, gaussianRadial(0f, 0f, cloudR, rgb, peakAlpha)));
        }

        // 4. Seamless multi-layered Gaussian galactic nucleus (axis-aligned flattening).
        canvas.withTransform(
                Affine.translate(cx, cy).multiply(Affine.scale(1f, 0.46f)),
                bulge -> {
                    bulge.fillCircle(0f, 0f, majorR * 0.40f,
                            gaussianRadial(0f, 0f, majorR * 0.40f, 0x3b82f6, 0x34));
                    bulge.fillCircle(0f, 0f, majorR * 0.22f,
                            gaussianRadial(0f, 0f, majorR * 0.22f, 0xbae6fd, 0x48));
                });
        canvas.fillCircle(cx, cy, 34f, gaussianRadial(cx, cy, 34f, 0xffffff, 0x62));

        // 5. Three-population rotating spiral stars with 3D front/back depth modulation.
        for (int i = 0; i < GALAXY_STAR_COUNT; i++) {
            double ang = GAL_ANGLE[i] - phase;
            float sinA = (float) Math.sin(ang);
            float lx = (float) Math.cos(ang) * GAL_R[i] * majorR;
            float ly = sinA * GAL_R[i] * majorR * DISK_TILT_Y;
            float sx = cx + lx * COS_TILT - ly * SIN_TILT;
            float sy = cy + lx * SIN_TILT + ly * COS_TILT;
            float depth = 0.84f + 0.28f * (0.5f + 0.5f * sinA);
            float twinkle = 0.86f + 0.14f * (float) Math.sin(phase * 2.4 + GAL_PHASE[i]);
            float alpha = Math.clamp(GAL_ALPHA[i] * depth * twinkle, 0f, 1f);
            float r = GAL_SIZE[i];
            int rgb = GAL_RGB[i];
            if (r >= 1.38f) {
                int haloA = Math.round(alpha * 56f);
                canvas.fillCircle(sx, sy, r * 4.2f, gaussianRadial(sx, sy, r * 4.2f, rgb, haloA));
            }
            int aByte = Math.round(alpha * 255f);
            canvas.fillCircle(sx, sy, r, Brush.solid(Color.argb8((aByte << 24) | rgb)));
        }

        // 6. Six rotating 4-point diffraction star glints along the primary arms.
        for (int i = 0; i < HERO_COUNT; i++) {
            double ang = HERO_ANGLE[i] - phase;
            float lx = (float) Math.cos(ang) * HERO_R[i] * majorR;
            float ly = (float) Math.sin(ang) * HERO_R[i] * majorR * DISK_TILT_Y;
            float sx = cx + lx * COS_TILT - ly * SIN_TILT;
            float sy = cy + lx * SIN_TILT + ly * COS_TILT;
            paintHeroStar(canvas, sx, sy, HERO_SPIKE[i], HERO_RGB[i]);
        }
    }

    /// Paints a crisp star core with delicate cross diffraction spikes and Gaussian halo.
    private static void paintHeroStar(Canvas canvas, float cx, float cy, float spikeLen, int rgb) {
        canvas.fillCircle(cx, cy, spikeLen * 1.1f, gaussianRadial(cx, cy, spikeLen * 1.1f, rgb, 0x38));
        var spikes = Path.builder();
        spikes.moveTo(cx - spikeLen, cy);
        spikes.lineTo(cx + spikeLen, cy);
        spikes.moveTo(cx, cy - spikeLen);
        spikes.lineTo(cx, cy + spikeLen);
        canvas.strokePath(spikes.build(), Stroke.width(0.85f).capRound(),
                Brush.solid(Color.argb8(0x88000000 | rgb)));
        canvas.fillCircle(cx, cy, 1.9f, Brush.solid(Color.argb8(0xffffffff)));
    }

    /// Builds a deep-space cosmic nebula mesh displaced gently by animation phase.
    private static TriangleMesh fluidMesh(double phase) {
        int cols = 9;
        int rows = 5;
        float[] xy = new float[cols * rows * 2];
        int[] rgba = new int[cols * rows];
        int[] indices = new int[(cols - 1) * (rows - 1) * 6];
        int next = 0;
        for (int y = 0; y < rows; y++) {
            float v = y / (float) (rows - 1);
            for (int x = 0; x < cols; x++) {
                float u = x / (float) (cols - 1);
                int p = y * cols + x;
                double angle = x * 0.9 + y * 1.4;
                xy[p * 2] = x * 80f + (x == 0 || x == cols - 1 ? 0f : (float) Math.sin(phase + angle) * 24f);
                xy[p * 2 + 1] = y * 60f + (y == 0 || y == rows - 1 ? 0f : (float) Math.cos(phase - angle) * 16f);
                rgba[p] = toMeshRGBA(cosmosColor(u, v, phase));
                if (x == 0 || y == 0) continue;
                indices[next++] = p - cols - 1;
                indices[next++] = p - cols;
                indices[next++] = p;
                indices[next++] = p - cols - 1;
                indices[next++] = p;
                indices[next++] = p - 1;
            }
        }
        return TriangleMesh.of(xy, null, rgba, indices, null, ImageSampling.LINEAR, BlendMode.SRC_OVER, 1f);
    }

    /// Converts 0xAARRGGBB into TriangleMesh's low-byte-red 0xAABBGGRR format.
    private static int toMeshRGBA(int argb) {
        return (argb & 0xff00ff00) | ((argb & 0xff) << 16) | ((argb >>> 16) & 0xff);
    }

    /// Evaluates an obsidian space void with only a whisper of midnight indigo behind the nucleus.
    private static int cosmosColor(float u, float v, double phase) {
        float drift = (float) Math.sin(phase * 0.4) * 0.02f;
        float dist = (float) Math.hypot((u - (0.50f + drift)) * 1.15f, (v - 0.52f) * 1.55f);
        float inner = Math.max(0f, 1f - dist / 0.72f);
        inner = inner * inner * (3f - 2f * inner);
        return lerpARGB(0xff020308, 0xff050916, inner);
    }

    /// Linearly blends two opaque packed ARGB colors channel by channel.
    private static int lerpARGB(int a, int b, float t) {
        float k = Math.clamp(t, 0f, 1f);
        int r = Math.round(((a >>> 16) & 255) + (((b >>> 16) & 255) - ((a >>> 16) & 255)) * k);
        int g = Math.round(((a >>> 8) & 255) + (((b >>> 8) & 255) - ((a >>> 8) & 255)) * k);
        int bl = Math.round((a & 255) + ((b & 255) - (a & 255)) * k);
        return 0xff000000 | (r << 16) | (g << 8) | bl;
    }
}
