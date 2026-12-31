package org.glavo.oruto.particles;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.TriangleMesh;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-batch {@link TriangleMesh} renderer packing live particles from a {@link ParticleSystemController}.
@NotNullByDefault
public final class ParticleRenderer {
    /// Precomputed unit-circle cosine table for regular hexagon vertices.
    private static final float[] HEX_COS = new float[6];
    /// Precomputed unit-circle sine table for regular hexagon vertices.
    private static final float[] HEX_SIN = new float[6];

    static {
        for (int k = 0; k < 6; k++) {
            double angle = k * (Math.PI / 3.0);
            HEX_COS[k] = (float) Math.cos(angle);
            HEX_SIN[k] = (float) Math.sin(angle);
        }
    }

    /// Utility class.
    private ParticleRenderer() {}

    /// Packs all visible particles into one {@link TriangleMesh} and submits it to {@code canvas}.
    public static void draw(Canvas canvas, ParticleSystemController controller, ParticleAtlas atlas,
                            BlendMode blendMode, float opacity) {
        Objects.requireNonNull(canvas, "canvas");
        Objects.requireNonNull(controller, "controller");
        Objects.requireNonNull(atlas, "atlas");
        Objects.requireNonNull(blendMode, "blendMode");

        int count = controller.activeCount();
        if (count <= 0 || !(opacity > 0f)) {
            return;
        }
        float clampedOpacity = Math.clamp(opacity, 0f, 1f);

        int vertsPerParticle;
        int indicesPerParticle;
        boolean textured = false;
        @Nullable ImageResourceId textureId = null;
        ImageSampling sampling = ImageSampling.LINEAR;
        @Nullable List<Rect> uvRects = null;
        @Nullable ParticleAtlas.Shape shape = null;

        switch (atlas) {
            case ParticleAtlas.Geometric g -> {
                shape = g.shape();
                vertsPerParticle = switch (shape) {
                    case RECT, DIAMOND -> 4;
                    case TRIANGLE -> 3;
                    case HEXAGON -> 7;
                };
                indicesPerParticle = switch (shape) {
                    case RECT, DIAMOND -> 6;
                    case TRIANGLE -> 3;
                    case HEXAGON -> 18;
                };
            }
            case ParticleAtlas.SpriteSheet sheet -> {
                textured = true;
                textureId = sheet.imageId();
                sampling = sheet.sampling();
                uvRects = sheet.normalizedUVs();
                vertsPerParticle = 4;
                indicesPerParticle = 6;
            }
        }

        var scratch = controller.scratch;
        scratch.ensureCapacity(count * vertsPerParticle, count * indicesPerParticle, textured);
        float[] pos = scratch.positions;
        float[] uvs = scratch.uvs;
        int[] cols = scratch.colors;
        int[] idx = scratch.indices;

        int vc = 0;
        int ic = 0;
        for (int i = 0; i < count; i++) {
            float life = controller.lifetime[i];
            float t = Math.clamp(controller.age[i] / life, 0f, 1f);
            float scale = controller.startScale[i] + (controller.endScale[i] - controller.startScale[i]) * t;
            float hw = controller.width[i] * scale * 0.5f;
            float hh = controller.height[i] * scale * 0.5f;
            if (scale <= 0f || (hw <= 0f && hh <= 0f)) {
                continue;
            }
            int color = interpolateColor(
                    controller.startColorRgba[i], controller.endColorRgba[i],
                    t, controller.fadeIn[i], controller.fadeOut[i]);
            if ((color >>> 24) == 0) {
                continue;
            }

            float cx = controller.x[i];
            float cy = controller.y[i];
            float angle = controller.rotation[i];
            float cos = (float) Math.cos(angle);
            float sin = (float) Math.sin(angle);
            int baseV = vc;

            if (textured) {
                Rect uv = uvRects.get(controller.spriteIndex[i] % uvRects.size());
                float ux = cos * hw;
                float uy = sin * hw;
                float vx = -sin * hh;
                float vy = cos * hh;
                // Top-left, top-right, bottom-right, bottom-left quad corners.
                writeTexturedVertex(pos, uvs, cols, vc++, cx - ux - vx, cy - uy - vy, uv.x(), uv.y(), color);
                writeTexturedVertex(pos, uvs, cols, vc++, cx + ux - vx, cy + uy - vy, uv.maxX(), uv.y(), color);
                writeTexturedVertex(pos, uvs, cols, vc++, cx + ux + vx, cy + uy + vy, uv.maxX(), uv.maxY(), color);
                writeTexturedVertex(pos, uvs, cols, vc++, cx - ux + vx, cy - uy + vy, uv.x(), uv.maxY(), color);
                idx[ic++] = baseV;
                idx[ic++] = baseV + 1;
                idx[ic++] = baseV + 2;
                idx[ic++] = baseV;
                idx[ic++] = baseV + 2;
                idx[ic++] = baseV + 3;
            } else {
                switch (shape) {
                    case RECT -> {
                        float ux = cos * hw;
                        float uy = sin * hw;
                        float vx = -sin * hh;
                        float vy = cos * hh;
                        writeVertex(pos, cols, vc++, cx - ux - vx, cy - uy - vy, color);
                        writeVertex(pos, cols, vc++, cx + ux - vx, cy + uy - vy, color);
                        writeVertex(pos, cols, vc++, cx + ux + vx, cy + uy + vy, color);
                        writeVertex(pos, cols, vc++, cx - ux + vx, cy - uy + vy, color);
                        idx[ic++] = baseV;
                        idx[ic++] = baseV + 1;
                        idx[ic++] = baseV + 2;
                        idx[ic++] = baseV;
                        idx[ic++] = baseV + 2;
                        idx[ic++] = baseV + 3;
                    }
                    case DIAMOND -> {
                        float ux = cos * hw;
                        float uy = sin * hw;
                        float vx = -sin * hh;
                        float vy = cos * hh;
                        writeVertex(pos, cols, vc++, cx - vx, cy - vy, color);
                        writeVertex(pos, cols, vc++, cx + ux, cy + uy, color);
                        writeVertex(pos, cols, vc++, cx + vx, cy + vy, color);
                        writeVertex(pos, cols, vc++, cx - ux, cy - uy, color);
                        idx[ic++] = baseV;
                        idx[ic++] = baseV + 1;
                        idx[ic++] = baseV + 2;
                        idx[ic++] = baseV;
                        idx[ic++] = baseV + 2;
                        idx[ic++] = baseV + 3;
                    }
                    case TRIANGLE -> {
                        // Apex at top, base spanning bottom width.
                        float ux = cos * hw;
                        float uy = sin * hw;
                        float vx = -sin * hh;
                        float vy = cos * hh;
                        writeVertex(pos, cols, vc++, cx - vx, cy - vy, color);
                        writeVertex(pos, cols, vc++, cx + ux + vx, cy + uy + vy, color);
                        writeVertex(pos, cols, vc++, cx - ux + vx, cy - uy + vy, color);
                        idx[ic++] = baseV;
                        idx[ic++] = baseV + 1;
                        idx[ic++] = baseV + 2;
                    }
                    case HEXAGON -> {
                        writeVertex(pos, cols, vc++, cx, cy, color);
                        for (int k = 0; k < 6; k++) {
                            float lx = HEX_COS[k] * hw;
                            float ly = HEX_SIN[k] * hh;
                            float wx = cx + cos * lx - sin * ly;
                            float wy = cy + sin * lx + cos * ly;
                            writeVertex(pos, cols, vc++, wx, wy, color);
                        }
                        for (int k = 0; k < 6; k++) {
                            idx[ic++] = baseV;
                            idx[ic++] = baseV + 1 + k;
                            idx[ic++] = baseV + 1 + ((k + 1) % 6);
                        }
                    }
                }
            }
        }

        if (vc < 3 || ic < 3) {
            return;
        }
        float[] outPos = Arrays.copyOf(pos, vc * 2);
        float @Nullable [] outUVs = textured ? Arrays.copyOf(uvs, vc * 2) : null;
        int[] outCols = Arrays.copyOf(cols, vc);
        int[] outIdx = Arrays.copyOf(idx, ic);
        var mesh = TriangleMesh.of(outPos, outUVs, outCols, outIdx, textureId, sampling, blendMode, clampedOpacity);
        canvas.drawTriangleMesh(mesh);
    }

    /// Writes one untextured vertex into flat scratch arrays.
    private static void writeVertex(float[] pos, int[] cols, int vertex, float px, float py, int color) {
        int p = vertex * 2;
        pos[p] = px;
        pos[p + 1] = py;
        cols[vertex] = color;
    }

    /// Writes one textured vertex into flat scratch arrays.
    private static void writeTexturedVertex(float[] pos, float[] uvs, int[] cols, int vertex,
                                            float px, float py, float u, float v, int color) {
        int p = vertex * 2;
        pos[p] = px;
        pos[p + 1] = py;
        uvs[p] = u;
        uvs[p + 1] = v;
        cols[vertex] = color;
    }

    /// Linearly interpolates two ABGR-packed straight sRGB colors and applies fade-in/fade-out envelopes.
    private static int interpolateColor(int start, int end, float t, float fadeIn, float fadeOut) {
        float r0 = start & 0xFF;
        float g0 = (start >>> 8) & 0xFF;
        float b0 = (start >>> 16) & 0xFF;
        float a0 = (start >>> 24) & 0xFF;

        float r1 = end & 0xFF;
        float g1 = (end >>> 8) & 0xFF;
        float b1 = (end >>> 16) & 0xFF;
        float a1 = (end >>> 24) & 0xFF;

        float envIn = fadeIn <= 0f ? 1f : Math.min(1f, t / fadeIn);
        float envOut = fadeOut <= 0f ? 1f : Math.min(1f, (1f - t) / fadeOut);
        int r = Math.round(r0 + (r1 - r0) * t);
        int g = Math.round(g0 + (g1 - g0) * t);
        int b = Math.round(b0 + (b1 - b0) * t);
        int a = Math.round((a0 + (a1 - a0) * t) * envIn * envOut);
        return (r & 0xFF) | ((g & 0xFF) << 8) | ((b & 0xFF) << 16) | ((Math.clamp(a, 0, 255)) << 24);
    }
}
