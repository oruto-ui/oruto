package cloud.oruto.scene3d;

import cloud.oruto.base.color.Color;
import cloud.oruto.scene3d.math.Aabb;
import cloud.oruto.scene3d.math.Mat4;
import cloud.oruto.scene3d.math.Vec3;
import cloud.oruto.scene3d.mesh.Mesh3d;
import cloud.oruto.spi.gpu.GpuCompareOp;
import cloud.oruto.spi.gpu.GpuCullMode;
import cloud.oruto.spi.gpu.GpuDepthState;
import cloud.oruto.spi.gpu.GpuFilterMode;
import cloud.oruto.spi.gpu.GpuTopology;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java software Z-buffer rasterizer matching {@code Oruto3dShaders}'s canonical {@code [0, 1]} clip depth,
/// CCW front-face culling, perspective-correct interpolation, hemisphere/Blinn-Phong lighting, and premultiplied
/// linear-to-sRGB output.
///
/// Scratch color and depth arrays are reused across calls of equal or smaller resolution.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Software3dRasterizer {
    /// Floats stored per clipped vertex: clip(4), normal(3), uv(2), color(4).
    private static final int CLIP_STRIDE = 13;
    /// Big-endian unaligned 32-bit layout matching packed {@code 0xRRGGBBAA} RGBA8 bytes.
    private static final ValueLayout.OfInt RGBA_BE = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);

    /// Reusable premultiplied sRGB pixel buffer packed as {@code 0xRRGGBBAA}.
    private int[] pixels = new int[0];
    /// Reusable per-pixel depth buffer initialized to {@code 1.0f}.
    private float[] zBuffer = new float[0];
    /// Reusable vertex attribute clip polygon buffers for Sutherland-Hodgman near clipping.
    private float[] polyA = new float[CLIP_STRIDE * 6];
    /// Secondary clip polygon buffer.
    private float[] polyB = new float[CLIP_STRIDE * 6];
    /// Transformed attributes shared by indexed triangles in one draw.
    private float[] vertices = new float[0];
    /// Opaque indices at the front and depth-sorted translucent indices at the back.
    private long[] order = new long[16];
    /// Clip transforms indexed by scene node, including the current viewport aspect.
    private @Nullable Mat4[] transforms = new Mat4[16];
    /// Conservative normalized depth intervals for reorderable opaque nodes.
    private float[] near = new float[16], far = new float[16];
    /// Reusable normal matrix vec4 rows buffer (12 floats = 48 bytes).
    private final float[] nrmBuf = new float[12];
    /// Segment view over {@link #nrmBuf} for zero-allocation {@link Mat4#writeNormalRows}.
    private final MemorySegment nrmSeg = MemorySegment.ofArray(nrmBuf);
    /// Reusable Liang-Barsky interval {@code [t0, t1]} for line clipping.
    private final float[] clipT = new float[2];

    /// Creates a reusable software rasterizer instance.
    public Software3dRasterizer() {}

    /// Ensures color and depth scratch storage covers {@code width * height} pixels.
    private void ensureBuffers(int width, int height) {
        int total = Math.multiplyExact(width, height);
        if (pixels.length < total) {
            pixels = new int[total];
            zBuffer = new float[total];
        }
    }

    /// Renders {@code scene} and returns a fresh {@code width * height} array of premultiplied {@code 0xRRGGBBAA} pixels.
    public int[] render(Scene3d scene, int width, int height) {
        renderInternal(scene, width, height);
        return Arrays.copyOf(pixels, width * height);
    }

    /// Renders {@code scene} as tightly packed premultiplied sRGB {@code RGBA8} bytes into {@code dst}.
    public void render(Scene3d scene, int width, int height, MemorySegment dst) {
        long needed = (long) width * height * 4L;
        if (dst.byteSize() < needed) {
            throw new IllegalArgumentException("Destination segment too small: " + dst.byteSize() + " < " + needed);
        }
        renderInternal(scene, width, height);
        int count = width * height;
        MemorySegment.copy(pixels, 0, dst, RGBA_BE, 0L, count);
    }

    /// Executes the full software Z-buffer frame into internal scratch arrays.
    private void renderInternal(Scene3d scene, int width, int height) {
        Objects.requireNonNull(scene);
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid raster dimensions");
        ensureBuffers(width, height);

        int count = width * height;
        int clearRgba = scene.backgroundColor().toPremultipliedRgba8();
        Arrays.fill(pixels, 0, count, clearRgba);
        Arrays.fill(zBuffer, 0, count, 1.0f);

        float aspect = (float) width / (float) height;
        Camera3d camera = scene.camera();
        Mat4 vp = camera.viewProjectionMatrix(aspect);
        Vec3 camPos = camera.position();

        List<Node3d> nodes = scene.nodes();
        int opaque = 0, translucent = nodes.size();
        if (order.length < nodes.size()) {
            order = new long[nodes.size()];
            transforms = new Mat4[nodes.size()];
            near = new float[nodes.size()];
            far = new float[nodes.size()];
        }
        for (int i = 0; i < nodes.size(); i++) {
            Node3d node = nodes.get(i);
            if (!node.visible() || node.mesh().indexCount() == 0) continue;
            var mvp = vp.multiply(node.transform());
            if (outside(node.mesh().bounds(), mvp, i)) continue;
            transforms[i] = mvp;
            if (node.material().transparent()) {
                float distance = distanceSquared(node, camPos);
                // Nonnegative float bits sort by distance. The original index breaks ties stably.
                order[--translucent] = ((long) ~Float.floatToIntBits(distance) << 32) | i;
            } else {
                int at = opaque;
                if (GpuDepthState.READ_WRITE_LESS.equals(node.material().depthState())) {
                    // A bounded insertion window avoids quadratic sorting on large node lists.
                    int start = Math.max(0, opaque - 64);
                    while (at > start && far[i] + 1e-5f < near[(int) order[at - 1]]) {
                        order[at] = order[at - 1];
                        at--;
                    }
                } else {
                    // Disabled testing, overlays and custom comparisons are ordering barriers.
                    near[i] = Float.NEGATIVE_INFINITY;
                }
                order[at] = i;
                opaque++;
            }
        }
        Arrays.sort(order, translucent, nodes.size());

        LightRig3d lights = scene.lights();
        Color keyLin = lights.keyColor().toLinearSrgb();
        Color skyLin = lights.ambientSky().toLinearSrgb();
        Color gndLin = lights.ambientGround().toLinearSrgb();
        Vec3 lightDir = lights.keyDirection();
        Vec3 vdRaw = camera.position().sub(camera.target()).normalized();
        Vec3 viewDir = vdRaw.lengthSquared() < 0.5f ? Vec3.UNIT_Z : vdRaw;

        Vec3 halfDir = lightDir.add(viewDir).normalized();
        for (int i = 0; i < opaque; i++) {
            int index = (int) order[i];
            drawNode(nodes.get(index), Objects.requireNonNull(transforms[index]), viewDir, lightDir, halfDir,
                    keyLin, lights.keyIntensity(),
                    skyLin, gndLin, lights.ambientIntensity(), width, height);
        }
        for (int i = translucent; i < nodes.size(); i++) {
            int index = (int) order[i];
            drawNode(nodes.get(index), Objects.requireNonNull(transforms[index]), viewDir, lightDir, halfDir,
                    keyLin, lights.keyIntensity(),
                    skyLin, gndLin, lights.ambientIntensity(), width, height);
        }
    }

    /// Bounds a clip-space coordinate over an axis-aligned mesh box.
    private static float bound(Aabb box, float a, float b, float c, float d, boolean high) {
        Vec3 lo = box.min(), hi = box.max();
        return a * ((a >= 0) == high ? hi.x() : lo.x())
                + b * ((b >= 0) == high ? hi.y() : lo.y())
                + c * ((c >= 0) == high ? hi.z() : lo.z()) + d;
    }

    /// Matches world-box center sorting without constructing intermediate boxes for affine transforms.
    private static float distanceSquared(Node3d node, Vec3 eye) {
        var m = node.transform();
        var b = node.mesh().bounds();
        if (m.m30 == 0 && m.m31 == 0 && m.m32 == 0 && m.m33 == 1 && !b.isEmpty()) {
            float x = (bound(b, m.m00, m.m01, m.m02, m.m03, false)
                    + bound(b, m.m00, m.m01, m.m02, m.m03, true)) * 0.5f - eye.x();
            float y = (bound(b, m.m10, m.m11, m.m12, m.m13, false)
                    + bound(b, m.m10, m.m11, m.m12, m.m13, true)) * 0.5f - eye.y();
            float z = (bound(b, m.m20, m.m21, m.m22, m.m23, false)
                    + bound(b, m.m20, m.m21, m.m22, m.m23, true)) * 0.5f - eye.z();
            float d = x * x + y * y + z * z;
            if (Float.isFinite(d)) return d;
        }
        return node.worldBounds().center().sub(eye).lengthSquared();
    }

    /// Rejects boxes wholly outside the canonical clip volume, including nodes behind the eye.
    private boolean outside(Aabb box, Mat4 m, int i) {
        float w = bound(box, m.m30, m.m31, m.m32, m.m33, true);
        if (w <= 1e-5f) return true;
        // Leave contacts and rounding-sensitive cases to per-primitive clipping.
        float limit = w + 8 * Math.ulp(w);
        float maxZ = bound(box, m.m20, m.m21, m.m22, m.m23, true);
        float minZ = bound(box, m.m20, m.m21, m.m22, m.m23, false);
        if (maxZ < 0 || minZ > limit
                || bound(box, m.m00, m.m01, m.m02, m.m03, true) < -limit
                || bound(box, m.m00, m.m01, m.m02, m.m03, false) > limit
                || bound(box, m.m10, m.m11, m.m12, m.m13, true) < -limit
                || bound(box, m.m10, m.m11, m.m12, m.m13, false) > limit) return true;
        float minW = bound(box, m.m30, m.m31, m.m32, m.m33, false);
        near[i] = minZ <= 0 ? 0 : minZ / w;
        far[i] = minW <= 1e-5f ? 1 : Math.min(1, maxZ / minW);
        return false;
    }

    /// Transforms and rasterizes one scene node.
    private void drawNode(Node3d node, Mat4 mvp, Vec3 viewDir, Vec3 lightDir, Vec3 halfDir,
                          Color keyLin, float keyIntensity, Color skyLin, Color gndLin, float ambIntensity,
                          int width, int height) {
        Mesh3d mesh = node.mesh();
        int idxCount = mesh.indexCount();

        Material3d mat = node.material();
        Mat4 model = node.transform();
        model.writeNormalRows(nrmSeg, 0L);

        Color tint = mat.baseColor().toLinearSrgb();
        float tr = tint.c0(), tg = tint.c1(), tb = tint.c2(), ta = tint.alpha();

        if (mesh.topology() == GpuTopology.LINES) {
            for (int i = 0; i < idxCount; i += 2) {
                int i0 = mesh.indexAt(i);
                int i1 = mesh.indexAt(i + 1);
                loadVertex(mesh, i0, mvp, tr, tg, tb, ta, polyA, 0);
                loadVertex(mesh, i1, mvp, tr, tg, tb, ta, polyA, CLIP_STRIDE);
                drawClippedLine(mat, width, height);
            }
            return;
        }

        boolean lit = mat.lit();
        float specStrength = mat.specularStrength();
        float shininess = mat.shininess();
        float alphaCutoff = mat.alphaCutoff();
        @Nullable Texture3d tex = mat.albedoTexture();
        GpuCullMode cull = mat.cullMode();
        GpuDepthState depth = mat.depthState();
        boolean blend = mat.transparent();

        int count = mesh.vertexCount();
        // Bound persistent storage and keep sparse or unshared meshes on the streaming path.
        boolean indexed = count <= 262144 && idxCount >= count * 2;
        if (indexed) {
            if (vertices.length < count * CLIP_STRIDE) vertices = new float[count * CLIP_STRIDE];
            for (int i = 0; i < count; i++)
                loadVertex(mesh, i, mvp, tr, tg, tb, ta, vertices, i * CLIP_STRIDE);
        }
        float[] data = indexed ? vertices : polyA;
        for (int i = 0; i < idxCount; i += 3) {
            int i0 = mesh.indexAt(i), i1 = mesh.indexAt(i + 1), i2 = mesh.indexAt(i + 2);
            int o0 = 0, o1 = CLIP_STRIDE, o2 = CLIP_STRIDE * 2;
            if (indexed) {
                o0 = i0 * CLIP_STRIDE;
                o1 = i1 * CLIP_STRIDE;
                o2 = i2 * CLIP_STRIDE;
            } else {
                loadVertex(mesh, i0, mvp, tr, tg, tb, ta, data, o0);
                loadVertex(mesh, i1, mvp, tr, tg, tb, ta, data, o1);
                loadVertex(mesh, i2, mvp, tr, tg, tb, ta, data, o2);
            }

            boolean a = inFront(data, o0), b = inFront(data, o1), c = inFront(data, o2);
            if (a && b && c) {
                rasterTriangle(data, o0, o1, o2,
                        width, height, cull, depth, blend, lit,
                        viewDir, lightDir, halfDir, keyLin, keyIntensity,
                        skyLin, gndLin, ambIntensity,
                        specStrength, shininess, alphaCutoff, tex);
                continue;
            }
            if (!a && !b && !c) continue;
            if (indexed) {
                System.arraycopy(data, o0, polyA, 0, CLIP_STRIDE);
                System.arraycopy(data, o1, polyA, CLIP_STRIDE, CLIP_STRIDE);
                System.arraycopy(data, o2, polyA, 2 * CLIP_STRIDE, CLIP_STRIDE);
            }
            int clipped = clipNearPlane(3, polyA, polyB);
            if (clipped < 3) continue;
            for (int t = 1; t + 1 < clipped; t++) {
                rasterTriangle(polyB, 0, t * CLIP_STRIDE, (t + 1) * CLIP_STRIDE,
                        width, height, cull, depth, blend, lit,
                        viewDir, lightDir, halfDir, keyLin, keyIntensity,
                        skyLin, gndLin, ambIntensity,
                        specStrength, shininess, alphaCutoff, tex);
            }
        }
    }

    /// Loads one canonical mesh vertex transformed to clip space into {@code dst} at {@code off}.
    private void loadVertex(Mesh3d mesh, int index, Mat4 mvp, float tr, float tg, float tb, float ta,
                            float[] dst, int off) {
        int vo = index * Mesh3d.FLOATS_PER_VERTEX;
        float px = mesh.vertexFloat(vo);
        float py = mesh.vertexFloat(vo + 1);
        float pz = mesh.vertexFloat(vo + 2);
        dst[off] = mvp.m00 * px + mvp.m01 * py + mvp.m02 * pz + mvp.m03;
        dst[off + 1] = mvp.m10 * px + mvp.m11 * py + mvp.m12 * pz + mvp.m13;
        dst[off + 2] = mvp.m20 * px + mvp.m21 * py + mvp.m22 * pz + mvp.m23;
        dst[off + 3] = mvp.m30 * px + mvp.m31 * py + mvp.m32 * pz + mvp.m33;

        float lnx = mesh.vertexFloat(vo + 4);
        float lny = mesh.vertexFloat(vo + 5);
        float lnz = mesh.vertexFloat(vo + 6);
        float wnx = nrmBuf[0] * lnx + nrmBuf[1] * lny + nrmBuf[2] * lnz;
        float wny = nrmBuf[4] * lnx + nrmBuf[5] * lny + nrmBuf[6] * lnz;
        float wnz = nrmBuf[8] * lnx + nrmBuf[9] * lny + nrmBuf[10] * lnz;
        float nLenSq = wnx * wnx + wny * wny + wnz * wnz;
        if (nLenSq < 1e-12f || !Float.isFinite(nLenSq)) {
            wnx = 0f;
            wny = 0f;
            wnz = 1f;
        } else {
            float invLen = 1f / (float) Math.sqrt(nLenSq);
            wnx *= invLen;
            wny *= invLen;
            wnz *= invLen;
        }
        dst[off + 4] = wnx;
        dst[off + 5] = wny;
        dst[off + 6] = wnz;

        dst[off + 7] = mesh.vertexFloat(vo + 8);
        dst[off + 8] = mesh.vertexFloat(vo + 9);

        dst[off + 9] = mesh.vertexFloat(vo + 12) * tr;
        dst[off + 10] = mesh.vertexFloat(vo + 13) * tg;
        dst[off + 11] = mesh.vertexFloat(vo + 14) * tb;
        dst[off + 12] = mesh.vertexFloat(vo + 15) * ta;
    }

    /// A vertex in front of the near plane is safe to project directly.
    private static boolean inFront(float[] vertices, int offset) {
        return vertices[offset + 2] >= 0 && vertices[offset + 3] > 1e-5f;
    }

    /// Sutherland-Hodgman clips polygon {@code in} against canonical near plane {@code z_clip >= 0}.
    private static int clipNearPlane(int vertCount, float[] in, float[] out) {
        int outCount = 0;
        int prevOff = (vertCount - 1) * CLIP_STRIDE;
        float prevDist = in[prevOff + 2];
        boolean prevIn = inFront(in, prevOff);

        for (int i = 0; i < vertCount; i++) {
            int currOff = i * CLIP_STRIDE;
            float currDist = in[currOff + 2];
            boolean currIn = inFront(in, currOff);

            if (currIn != prevIn) {
                float denom = prevDist - currDist;
                float t = Math.abs(denom) < 1e-8f ? 0f : prevDist / denom;
                int dstOff = outCount * CLIP_STRIDE;
                for (int k = 0; k < CLIP_STRIDE; k++) {
                    out[dstOff + k] = in[prevOff + k] + (in[currOff + k] - in[prevOff + k]) * t;
                }
                if (out[dstOff + 3] < 1e-5f) out[dstOff + 3] = 1e-5f;
                outCount++;
            }
            if (currIn) {
                System.arraycopy(in, currOff, out, outCount * CLIP_STRIDE, CLIP_STRIDE);
                outCount++;
            }
            prevOff = currOff;
            prevDist = currDist;
            prevIn = currIn;
        }
        return outCount;
    }

    /// Clips and rasterizes a single line segment with near-plane and Liang-Barsky NDC clipping.
    private void drawClippedLine(Material3d mat, int width, int height) {
        int o0 = 0, o1 = CLIP_STRIDE;
        float z0 = polyA[o0 + 2], z1 = polyA[o1 + 2];
        boolean in0 = z0 >= 0f && polyA[o0 + 3] > 1e-5f;
        boolean in1 = z1 >= 0f && polyA[o1 + 3] > 1e-5f;
        if (!in0 && !in1) return;
        if (!in0 || !in1) {
            float denom = z0 - z1;
            float t = Math.abs(denom) < 1e-8f ? 0f : z0 / denom;
            int replace = !in0 ? o0 : o1;
            for (int k = 0; k < CLIP_STRIDE; k++) {
                polyA[replace + k] = polyA[o0 + k] + (polyA[o1 + k] - polyA[o0 + k]) * t;
            }
            if (polyA[replace + 3] < 1e-5f) polyA[replace + 3] = 1e-5f;
        }
        float iw0 = 1f / polyA[o0 + 3], iw1 = 1f / polyA[o1 + 3];
        float nx0 = polyA[o0] * iw0, ny0 = polyA[o0 + 1] * iw0, nz0 = polyA[o0 + 2] * iw0;
        float nx1 = polyA[o1] * iw1, ny1 = polyA[o1 + 1] * iw1, nz1 = polyA[o1 + 2] * iw1;
        if (!Float.isFinite(nx0) || !Float.isFinite(ny0) || !Float.isFinite(nz0)
                || !Float.isFinite(nx1) || !Float.isFinite(ny1) || !Float.isFinite(nz1)) {
            return;
        }

        // Liang-Barsky clip against canonical NDC box [-1, 1] x [-1, 1] x [0, 1].
        float dnx = nx1 - nx0, dny = ny1 - ny0, dnz = nz1 - nz0;
        clipT[0] = 0f;
        clipT[1] = 1f;
        if (!clipInterval(-dnx, nx0 + 1f, clipT)
                || !clipInterval(dnx, 1f - nx0, clipT)
                || !clipInterval(-dny, ny0 + 1f, clipT)
                || !clipInterval(dny, 1f - ny0, clipT)
                || !clipInterval(-dnz, nz0, clipT)
                || !clipInterval(dnz, 1f - nz0, clipT)) {
            return;
        }
        float t0 = clipT[0];
        float t1 = clipT[1];
        if (t0 > t1) return;

        float x0 = ((nx0 + dnx * t0) * 0.5f + 0.5f) * width;
        float y0 = (0.5f - (ny0 + dny * t0) * 0.5f) * height;
        float ndcZ0 = nz0 + dnz * t0;

        float x1 = ((nx0 + dnx * t1) * 0.5f + 0.5f) * width;
        float y1 = (0.5f - (ny0 + dny * t1) * 0.5f) * height;
        float ndcZ1 = nz0 + dnz * t1;

        float dx = x1 - x0, dy = y1 - y0;
        int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy))));
        GpuDepthState depth = mat.depthState();
        boolean blend = mat.transparent();

        float r0 = polyA[o0 + 9], g0 = polyA[o0 + 10], b0 = polyA[o0 + 11], a0 = polyA[o0 + 12];
        float dr = polyA[o1 + 9] - r0, dg = polyA[o1 + 10] - g0, db = polyA[o1 + 11] - b0, da = polyA[o1 + 12] - a0;

        int previous = -1;
        for (int s = 0; s <= steps; s++) {
            float f = (float) s / steps;
            int px = (int) Math.floor(x0 + dx * f);
            int py = (int) Math.floor(y0 + dy * f);
            if (px < 0 || py < 0 || px >= width || py >= height) continue;
            float z = ndcZ0 + (ndcZ1 - ndcZ0) * f;
            if (z < 0f || z > 1f) continue;
            int idx = py * width + px;
            if (idx == previous) continue;
            if (depth.testEnabled() && !passesDepth(z, zBuffer[idx], depth.compareOp())) continue;
            float ct = t0 + (t1 - t0) * f;
            float r = r0 + dr * ct;
            float g = g0 + dg * ct;
            float b = b0 + db * ct;
            float a = a0 + da * ct;
            if (a < mat.alphaCutoff()) continue;
            previous = idx;
            if (depth.writeEnabled()) zBuffer[idx] = z;
            writePixel(idx, r * a, g * a, b * a, a, blend);
        }
    }

    /// Evaluates one Liang-Barsky half-space constraint against {@code range = [t0, t1]}.
    private static boolean clipInterval(float p, float q, float[] range) {
        if (Math.abs(p) < 1e-12f) {
            return q >= 0f;
        }
        float r = q / p;
        if (p < 0f) {
            if (r > range[1]) return false;
            if (r > range[0]) range[0] = r;
        } else {
            if (r < range[0]) return false;
            if (r < range[1]) range[1] = r;
        }
        return true;
    }

    /// Selects the top and left edges after normalizing triangle orientation on a Y-down surface.
    private static boolean inclusive(float ax, float ay, float bx, float by, float sign) {
        return ay == by ? (ax - bx) * sign > 0 : (by - ay) * sign > 0;
    }

    /// Rasterizes one near-clipped triangle with perspective-correct attribute interpolation and Z-buffering.
    private void rasterTriangle(float[] v, int o0, int o1, int o2,
                                int width, int height, GpuCullMode cull, GpuDepthState depth, boolean blend, boolean lit,
                                Vec3 viewDir, Vec3 lightDir, Vec3 halfDir, Color keyLin, float keyIntensity,
                                Color skyLin, Color gndLin, float ambIntensity,
                                float specStrength, float shininess, float alphaCutoff,
                                @Nullable Texture3d tex) {
        float iw0 = 1f / v[o0 + 3];
        float iw1 = 1f / v[o1 + 3];
        float iw2 = 1f / v[o2 + 3];

        float x0 = (v[o0] * iw0 * 0.5f + 0.5f) * width;
        float y0 = (0.5f - v[o0 + 1] * iw0 * 0.5f) * height;
        float z0 = v[o0 + 2] * iw0;

        float x1 = (v[o1] * iw1 * 0.5f + 0.5f) * width;
        float y1 = (0.5f - v[o1 + 1] * iw1 * 0.5f) * height;
        float z1 = v[o1 + 2] * iw1;

        float x2 = (v[o2] * iw2 * 0.5f + 0.5f) * width;
        float y2 = (0.5f - v[o2 + 1] * iw2 * 0.5f) * height;
        float z2 = v[o2 + 2] * iw2;

        // Positive area corresponds to CCW front-facing triangles in Y-down screen coordinates.
        double area = ((double) y1 - y0) * ((double) x2 - x0) - ((double) x1 - x0) * ((double) y2 - y0);
        if (Math.abs(area) < 1e-6f) return;
        if (cull == GpuCullMode.BACK && area < 0f) return;
        if (cull == GpuCullMode.FRONT && area > 0f) return;
        float sign = area < 0f ? -1f : 1f;
        double invArea = 1.0 / Math.abs(area);
        boolean include0 = inclusive(x1, y1, x2, y2, sign);
        boolean include1 = inclusive(x2, y2, x0, y0, sign);
        boolean include2 = inclusive(x0, y0, x1, y1, sign);

        int minX = Math.max(0, (int) Math.ceil(Math.min(x0, Math.min(x1, x2)) - 0.5));
        int maxX = Math.min(width - 1, (int) Math.floor(Math.max(x0, Math.max(x1, x2)) - 0.5));
        int minY = Math.max(0, (int) Math.ceil(Math.min(y0, Math.min(y1, y2)) - 0.5));
        int maxY = Math.min(height - 1, (int) Math.floor(Math.max(y0, Math.max(y1, y2)) - 0.5));
        if (minX > maxX || minY > maxY) return;

        float vx = viewDir.x(), vy = viewDir.y(), vz = viewDir.z();
        float lx = lightDir.x(), ly = lightDir.y(), lz = lightDir.z();
        float hx = halfDir.x(), hy = halfDir.y(), hz = halfDir.z();
        float skyR = skyLin.c0(), skyG = skyLin.c1(), skyB = skyLin.c2();
        float gndR = gndLin.c0(), gndG = gndLin.c1(), gndB = gndLin.c2();
        float lkr = keyLin.c0() * keyIntensity;
        float lkg = keyLin.c1() * keyIntensity;
        float lkb = keyLin.c2() * keyIntensity;

        // Reversing a shared edge negates the same coefficients, including its constant term.
        double dx0 = ((double) y2 - y1) * sign, dy0 = ((double) x1 - x2) * sign;
        double dx1 = ((double) y0 - y2) * sign, dy1 = ((double) x2 - x0) * sign;
        double dx2 = ((double) y1 - y0) * sign, dy2 = ((double) x0 - x1) * sign;
        double c0 = ((double) x2 * y1 - (double) x1 * y2) * sign + dx0 * (minX + 0.5);
        double c1 = ((double) x0 * y2 - (double) x2 * y0) * sign + dx1 * (minX + 0.5);
        double c2 = ((double) x1 * y0 - (double) x0 * y1) * sign + dx2 * (minX + 0.5);
        for (int py = minY; py <= maxY; py++) {
            double cy = py + 0.5;
            double e0 = c0 + dy0 * cy, e1 = c1 + dy1 * cy, e2 = c2 + dy2 * cy;
            int rowBase = py * width;
            for (int px = minX; px <= maxX; px++, e0 += dx0, e1 += dx1, e2 += dx2) {
                if (e0 < 0 || e1 < 0 || e2 < 0) continue;
                if ((e0 == 0 && !include0) || (e1 == 0 && !include1) || (e2 == 0 && !include2)) continue;
                float b0 = (float) (e0 * invArea);
                float b1 = (float) (e1 * invArea);
                float b2 = (float) (e2 * invArea);
                float z = b0 * z0 + b1 * z1 + b2 * z2;
                if (z < 0f || z > 1f) continue;

                int idx = rowBase + px;
                if (depth.testEnabled() && !passesDepth(z, zBuffer[idx], depth.compareOp())) continue;

                float pb0 = b0 * iw0;
                float pb1 = b1 * iw1;
                float pb2 = b2 * iw2;
                float invW = pb0 + pb1 + pb2;
                if (invW <= 1e-12f) continue;
                float w = 1f / invW;
                pb0 *= w; pb1 *= w; pb2 *= w;

                float ar = pb0 * v[o0 + 9] + pb1 * v[o1 + 9] + pb2 * v[o2 + 9];
                float ag = pb0 * v[o0 + 10] + pb1 * v[o1 + 10] + pb2 * v[o2 + 10];
                float ab = pb0 * v[o0 + 11] + pb1 * v[o1 + 11] + pb2 * v[o2 + 11];
                float aa = pb0 * v[o0 + 12] + pb1 * v[o1 + 12] + pb2 * v[o2 + 12];

                if (tex != null) {
                    float u = pb0 * v[o0 + 7] + pb1 * v[o1 + 7] + pb2 * v[o2 + 7];
                    float tv = pb0 * v[o0 + 8] + pb1 * v[o1 + 8] + pb2 * v[o2 + 8];
                    int s = sampleTexture(tex, u, tv);
                    ar *= Color.srgb8ToLinear((s >>> 24) & 0xff);
                    ag *= Color.srgb8ToLinear((s >>> 16) & 0xff);
                    ab *= Color.srgb8ToLinear((s >>> 8) & 0xff);
                    aa *= (s & 0xff) / 255f;
                }
                if (alphaCutoff > 0f && aa < alphaCutoff) continue;

                float outR = ar, outG = ag, outB = ab;
                if (lit) {
                    float nx = pb0 * v[o0 + 4] + pb1 * v[o1 + 4] + pb2 * v[o2 + 4];
                    float ny = pb0 * v[o0 + 5] + pb1 * v[o1 + 5] + pb2 * v[o2 + 5];
                    float nz = pb0 * v[o0 + 6] + pb1 * v[o1 + 6] + pb2 * v[o2 + 6];
                    float nLenSq = nx * nx + ny * ny + nz * nz;
                    if (nLenSq < 1e-12f || !Float.isFinite(nLenSq)) {
                        nx = 0f;
                        ny = 0f;
                        nz = 1f;
                    } else {
                        float invLen = 1f / (float) Math.sqrt(nLenSq);
                        nx *= invLen;
                        ny *= invLen;
                        nz *= invLen;
                    }
                    // Two-sided lighting: match Oruto3dShaders normal flip toward camera ray.
                    if (nx * vx + ny * vy + nz * vz < 0f) {
                        nx = -nx;
                        ny = -ny;
                        nz = -nz;
                    }

                    float hemiT = Math.clamp(ny * 0.5f + 0.5f, 0f, 1f);
                    float hr = (gndR + (skyR - gndR) * hemiT) * ambIntensity;
                    float hg = (gndG + (skyG - gndG) * hemiT) * ambIntensity;
                    float hb = (gndB + (skyB - gndB) * hemiT) * ambIntensity;

                    float ndotl = Math.max(0f, nx * lx + ny * ly + nz * lz);
                    float ndoth = Math.max(0f, nx * hx + ny * hy + nz * hz);
                    float spec = (ndoth > 0f && specStrength > 0f)
                            ? highlight(ndoth, shininess) * specStrength
                            : 0f;

                    outR = ar * (hr + lkr * ndotl) + lkr * spec;
                    outG = ag * (hg + lkg * ndotl) + lkg * spec;
                    outB = ab * (hb + lkb * ndotl) + lkb * spec;
                }

                if (depth.writeEnabled()) zBuffer[idx] = z;
                writePixel(idx, outR * aa, outG * aa, outB * aa, aa, blend);
            }
        }
    }

    /// Evaluates common Blinn-Phong powers in double precision without changing the lighting model.
    private static float highlight(double cosine, float exponent) {
        if (exponent == 32 || exponent == 16 || exponent == 64 || exponent == 8) {
            double square = cosine * cosine;
            double fourth = square * square;
            double eighth = fourth * fourth;
            if (exponent == 8) return (float) eighth;
            double sixteenth = eighth * eighth;
            if (exponent == 16) return (float) sixteenth;
            double power = sixteenth * sixteenth;
            return (float) (exponent == 32 ? power : power * power);
        }
        return (float) Math.pow(cosine, exponent);
    }

    /// Tests fragment depth {@code z} against stored {@code dst} using {@code op}.
    private static boolean passesDepth(float z, float dst, GpuCompareOp op) {
        return switch (op) {
            case ALWAYS -> true;
            case LESS -> z < dst;
            case LESS_EQUAL -> z <= dst;
            case GREATER -> z > dst;
            case GREATER_EQUAL -> z >= dst;
        };
    }

    /// Samples an RGBA8 texture with repeat/clamp wrapping matching default nearest or linear filtering.
    private static int sampleTexture(Texture3d tex, float u, float v) {
        int w = tex.width(), h = tex.height();
        float fu = u - (float) Math.floor(u);
        float fv = v - (float) Math.floor(v);
        if (tex.filterMode() == GpuFilterMode.NEAREST) {
            int tx = Math.clamp((int) (fu * w), 0, w - 1);
            int ty = Math.clamp((int) (fv * h), 0, h - 1);
            int off = (ty * w + tx) * 4;
            return (tex.sampleByte(off) << 24)
                    | (tex.sampleByte(off + 1) << 16)
                    | (tex.sampleByte(off + 2) << 8)
                    | tex.sampleByte(off + 3);
        }
        float sx = fu * w - 0.5f;
        float sy = fv * h - 0.5f;
        int x0 = Math.floorMod((int) Math.floor(sx), w);
        int y0 = Math.floorMod((int) Math.floor(sy), h);
        int x1 = (x0 + 1) % w;
        int y1 = (y0 + 1) % h;
        float tx = sx - (float) Math.floor(sx);
        float ty = sy - (float) Math.floor(sy);
        int o00 = (y0 * w + x0) * 4;
        int o10 = (y0 * w + x1) * 4;
        int o01 = (y1 * w + x0) * 4;
        int o11 = (y1 * w + x1) * 4;
        int r = bilerpByte(tex, o00, o10, o01, o11, 0, tx, ty);
        int g = bilerpByte(tex, o00, o10, o01, o11, 1, tx, ty);
        int b = bilerpByte(tex, o00, o10, o01, o11, 2, tx, ty);
        int a = bilerpByte(tex, o00, o10, o01, o11, 3, tx, ty);
        return (r << 24) | (g << 16) | (b << 8) | a;
    }

    /// Bilinearly interpolates one unsigned byte channel.
    private static int bilerpByte(Texture3d tex, int o00, int o10, int o01, int o11, int ch, float tx, float ty) {
        float c00 = tex.sampleByte(o00 + ch);
        float c10 = tex.sampleByte(o10 + ch);
        float c01 = tex.sampleByte(o01 + ch);
        float c11 = tex.sampleByte(o11 + ch);
        float top = c00 + (c10 - c00) * tx;
        float bot = c01 + (c11 - c01) * tx;
        return Math.clamp(Math.round(top + (bot - top) * ty), 0, 255);
    }

    /// Blends in linear light and associates the encoded sRGB channels with output alpha.
    private void writePixel(int idx, float pr, float pg, float pb, float pa, boolean blend) {
        float a = Math.clamp(pa, 0f, 1f);
        if (blend && a < 1) {
            if (a == 0) return;
            int dst = pixels[idx], alpha = dst & 255;
            if (alpha != 0) {
                float remaining = (alpha / 255f) * (1 - a);
                pr += Color.premultipliedSrgb8ToLinear(dst >>> 24, alpha) * remaining;
                pg += Color.premultipliedSrgb8ToLinear(dst >>> 16 & 255, alpha) * remaining;
                pb += Color.premultipliedSrgb8ToLinear(dst >>> 8 & 255, alpha) * remaining;
                a += remaining;
            }
        }
        if (a >= 1) {
            pixels[idx] = (Color.linearToSrgb8(pr) << 24) | (Color.linearToSrgb8(pg) << 16)
                    | (Color.linearToSrgb8(pb) << 8) | 255;
        } else if (a > 0) {
            pixels[idx] = (Color.linearToPremultipliedSrgb8(pr / a, a) << 24)
                    | (Color.linearToPremultipliedSrgb8(pg / a, a) << 16)
                    | (Color.linearToPremultipliedSrgb8(pb / a, a) << 8) | Math.round(a * 255);
        } else {
            pixels[idx] = 0;
        }
    }
}
