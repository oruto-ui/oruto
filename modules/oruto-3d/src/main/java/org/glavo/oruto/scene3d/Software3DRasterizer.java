package org.glavo.oruto.scene3d;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene.raster.RasterWorkers;
import org.glavo.oruto.scene3d.math.AABB;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.math.Vec4;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.MeshSortState;
import org.glavo.oruto.spi.gpu.GPUAddressMode;
import org.glavo.oruto.spi.gpu.GPUCompareOp;
import org.glavo.oruto.spi.gpu.GPUCullMode;
import org.glavo.oruto.spi.gpu.GPUDepthState;
import org.glavo.oruto.spi.gpu.GPUFilterMode;
import org.glavo.oruto.spi.gpu.GPUSamplerDescriptor;
import org.glavo.oruto.spi.gpu.GPUTopology;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java software Z-buffer rasterizer matching {@code Oruto3DShaders}'s canonical {@code [0, 1]} clip depth,
/// CCW front-face culling, perspective-correct interpolation, hemisphere/Blinn-Phong lighting, and premultiplied
/// linear-to-sRGB output.
///
/// Scratch color and depth arrays are reused across calls of equal or smaller resolution.
/// Use separate instances for concurrent renders.
@NotNullByDefault
public final class Software3DRasterizer {
    /// Floats stored per clipped vertex: clip(4), normal(3), uv(2), color(4), worldPos(3), tangent(4).
    private static final int CLIP_STRIDE = 20;
    /// Resolution of the optional CPU shadow depth map (width and height in texels).
    private static final int SHADOW_MAP_SIZE = 512;
    /// Inverse PI constant for Lambertian diffuse normalization.
    private static final float INV_PI = (float) (1.0 / Math.PI);
    /// Upper bound on the combined index count of a run of small meshes.
    private static final int INSTANCE_INDEX_LIMIT = 65536;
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
    /// The last projected range belongs to a contiguous run in one draw list and viewport.
    private long projectedRevision;
    /// First node index of the projected run, or -1 while the scratch vertices contain clip coordinates.
    private int projectedIndex = -1;
    /// Physical dimensions used by the perspective divide.
    private int projectedWidth, projectedHeight;
    /// Reusable scene preparation, independent of destination storage.
    private final SoftwareDrawList draws = new SoftwareDrawList();
    /// Reusable normal matrix vec4 rows buffer (12 floats = 48 bytes).
    private final float[] nrmBuf = new float[12];
    /// Segment view over {@link #nrmBuf} for zero-allocation {@link Mat4#writeNormalRows}.
    private final MemorySegment nrmSeg = MemorySegment.ofArray(nrmBuf);
    /// Reusable Liang-Barsky interval {@code [t0, t1]} for line clipping.
    private final float[] clipT = new float[2];
    /// Reusable camera-relative back-to-front index sorter for translucent triangle meshes.
    private final MeshSortState sortState = new MeshSortState();
    /// Active sorted index override during a translucent draw, or {@code null} to read {@code mesh.indexAt}.
    private int @Nullable [] activeIndexOverride;
    /// Reusable 4x4 clip transform scratch array for opaque batched {@link InstancedMeshNode3D} draws.
    private final float[] instMvp = new float[16];
    /// Reusable 4x4 shadow clip transform scratch array.
    private final float[] shadowMvp = new float[16];
    /// Reusable CPU shadow depth buffer ({@value #SHADOW_MAP_SIZE} x {@value #SHADOW_MAP_SIZE}).
    private float[] shadowDepth = new float[0];
    /// Active light-space view-projection matrix when {@link #shadowActive} is true.
    private Mat4 shadowVP = Mat4.IDENTITY;
    /// Whether a shadow depth map was rendered for the current frame.
    private boolean shadowActive;
    /// Normal-offset bias derived from the scene bounding-sphere radius.
    private float shadowNormalBias;
    /// Cached per-draw tangent sidecar array (null when the active mesh has no tangents).
    private float @Nullable [] activeTangents;
    /// Per-lane scratch buffers for race-free PBR shading: {@code [uv(2), rgba(4)]}.
    private final float[][] laneScratch;
    /// Per-lane RGB scratch buffer for zero-allocation IBL sampling.
    private final float[][] laneIblRgb;
    /// Per-lane UV scratch buffer for zero-allocation octahedral projection.
    private final float[][] laneOctUv;
    /// Sort state revision paired with {@link #projectedIndex}.
    private long projectedSortRevision = -1L;

    /// Bounded workers for one projected draw.
    private final RasterWorkers workers;
    /// True when the projected mesh has a complete set of reusable face chains.
    private boolean tiled;
    /// Per-tile face references in submission order.
    private final SoftwareTriangleBins tiles = new SoftwareTriangleBins();
    /// Mesh shared until every lane finishes the current draw.
    private @Nullable Mesh3D tileMesh;
    /// Material shared until every lane finishes the current draw.
    private @Nullable Material3D tileMaterial;

    /// Uses up to four lanes, including the calling thread.
    public Software3DRasterizer() {
        this(RasterWorkers.recommended());
    }

    /// Uses up to eight lanes. Pass one for calling-thread-only rendering.
    ///
    /// @throws IllegalArgumentException if the requested parallelism is not positive
    public Software3DRasterizer(int parallelism) {
        workers = new RasterWorkers(parallelism, this::paintTiles);
        int laneCount = Math.max(1, workers.parallelism());
        laneScratch = new float[laneCount][16];
        laneIblRgb = new float[laneCount][3];
        laneOctUv = new float[laneCount][2];
    }

    /// Ensures color and depth scratch storage covers {@code width * height} pixels.
    private void ensureBuffers(int width, int height) {
        int total = Math.multiplyExact(width, height);
        if (pixels.length < total) {
            pixels = new int[total];
            zBuffer = new float[total];
        }
    }

    /// Cached wireframe edge meshes reused across {@code WIREFRAME} and {@code SHADED_WIREFRAME} renders.
    private final WireframeMeshCache wireframeCache = new WireframeMeshCache();
    /// Default edge color for {@link Viewport3DShadingMode#WIREFRAME}.
    private static final Color WIREFRAME_COLOR = Color.srgb(0.92f, 0.96f, 1.0f);
    /// Subtle edge color for {@link Viewport3DShadingMode#SHADED_WIREFRAME}.
    private static final Color WIREFRAME_OVERLAY_COLOR = Color.srgb(0.08f, 0.12f, 0.18f, 0.65f);
    /// Active shading mode during the current render call.
    private Viewport3DShadingMode activeShadingMode = Viewport3DShadingMode.SHADED;
    /// Subtle depth bias applied to {@code SHADED_WIREFRAME} edges so they sit cleanly atop shaded faces.
    private float activeLineDepthBias;
    /// Reusable wireframe material template for {@code WIREFRAME} mode.
    private static final Material3D WIREFRAME_MATERIAL = Material3D.builder()
            .lit(false)
            .cullMode(GPUCullMode.NONE)
            .depthState(GPUDepthState.READ_WRITE_LESS)
            .build();
    /// Reusable wireframe overlay material template for {@code SHADED_WIREFRAME} mode.
    private static final Material3D WIREFRAME_OVERLAY_MATERIAL = Material3D.builder()
            .lit(false)
            .transparent(true)
            .cullMode(GPUCullMode.NONE)
            .depthState(GPUDepthState.READ_ONLY_LESS_EQUAL)
            .build();

    /// Renders {@code scene} with default options and returns a fresh {@code width * height} array of
    /// premultiplied {@code 0xRRGGBBAA} pixels.
    public int[] render(Scene3D scene, int width, int height) {
        return render(scene, width, height, RenderOptions3D.DEFAULT);
    }

    /// Renders {@code scene} with {@code options} and returns a fresh {@code width * height} array of
    /// premultiplied {@code 0xRRGGBBAA} pixels.
    public int[] render(Scene3D scene, int width, int height, RenderOptions3D options) {
        Objects.requireNonNull(options, "options");
        renderInternal(scene, width, height, options);
        return Arrays.copyOf(pixels, width * height);
    }

    /// Renders {@code scene} with default options as tightly packed premultiplied sRGB {@code RGBA8} bytes into {@code dst}.
    public void render(Scene3D scene, int width, int height, MemorySegment dst) {
        render(scene, width, height, dst, RenderOptions3D.DEFAULT);
    }

    /// Renders {@code scene} with {@code options} as tightly packed premultiplied sRGB {@code RGBA8} bytes into {@code dst}.
    public void render(Scene3D scene, int width, int height, MemorySegment dst, RenderOptions3D options) {
        Objects.requireNonNull(options, "options");
        long needed = (long) width * height * 4L;
        if (dst.byteSize() < needed) {
            throw new IllegalArgumentException("Destination segment too small: " + dst.byteSize() + " < " + needed);
        }
        renderInternal(scene, width, height, options);
        int count = width * height;
        MemorySegment.copy(pixels, 0, dst, RGBA_BE, 0L, count);
    }

    /// Executes the full software Z-buffer frame into internal scratch arrays.
    private void renderInternal(Scene3D scene, int width, int height, RenderOptions3D options) {
        Objects.requireNonNull(scene);
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid raster dimensions");
        ensureBuffers(width, height);

        int count = width * height;
        Viewport3DShadingMode mode = options.shadingMode();
        activeShadingMode = mode;
        activeLineDepthBias = 0f;
        projectedIndex = -1;

        draws.prepare(scene, (float) width / height);
        renderBackdrop(width, height);
        Arrays.fill(zBuffer, 0, count, 1.0f);
        if (mode == Viewport3DShadingMode.SHADED || mode == Viewport3DShadingMode.SHADED_WIREFRAME) {
            renderShadowPass(scene);
        } else {
            shadowActive = false;
        }

        @Nullable InfiniteGrid3D grid = options.hasVisibleGrid() ? options.infiniteGrid() : null;
        boolean gridRendered = false;
        boolean parallel = workers.parallelism() > 1 && count >= 65536
                && mode != Viewport3DShadingMode.WIREFRAME;

        try {
            if (mode == Viewport3DShadingMode.WIREFRAME) {
                renderWireframeScene(width, height, WIREFRAME_COLOR, WIREFRAME_MATERIAL, 0f);
                if (grid != null) {
                    renderInfiniteGrid(grid, width, height);
                }
            } else {
                for (int i = 0; i < draws.count;) {
                    int slot = (int) draws.order[i];
                    Mesh3D mesh = draws.meshAt(slot);
                    Material3D mat = draws.materialAt(slot);
                    if (grid != null && !gridRendered && mat.transparent()) {
                        renderInfiniteGrid(grid, width, height);
                        gridRendered = true;
                    }
                    @Nullable InstanceBuffer3D inst = draws.instanceBuffers[slot];
                    if (inst != null) {
                        Color tint = Objects.requireNonNull(draws.tints[slot]);
                        projectedIndex = -1;
                        activeIndexOverride = null;
                        drawInstancedOpaque(mesh, mat, draws.modelAt(slot), tint, inst, width, height);
                        i++;
                        continue;
                    }
                    int instances = parallel ? batchSize(i, mesh, mat) : 1;
                    drawNodes(i, instances, mesh, mat, width, height, parallel);
                    i += instances;
                }
                if (mode == Viewport3DShadingMode.SHADED_WIREFRAME) {
                    renderWireframeScene(width, height, WIREFRAME_OVERLAY_COLOR, WIREFRAME_OVERLAY_MATERIAL, -1.5e-4f);
                }
                if (grid != null && !gridRendered) {
                    renderInfiniteGrid(grid, width, height);
                }
            }

            List<Node3D> overlayNodes = options.overlayNodes();
            if (!overlayNodes.isEmpty()) {
                // Depth-cleared overlay pass so transform gizmos remain crisp and unoccluded inside meshes.
                Arrays.fill(zBuffer, 0, count, 1.0f);
                activeShadingMode = Viewport3DShadingMode.SHADED;
                activeLineDepthBias = 0f;
                projectedIndex = -1;
                activeIndexOverride = null;
                renderOverlayNodes(overlayNodes, width, height);
            }
        } finally {
            activeShadingMode = Viewport3DShadingMode.SHADED;
            activeLineDepthBias = 0f;
        }
    }

    /// Renders every visible draw slot as a deduplicated wireframe edge mesh.
    private void renderWireframeScene(int width, int height, Color edgeColor, Material3D lineMat, float depthBias) {
        activeLineDepthBias = depthBias;
        projectedIndex = -1;
        activeIndexOverride = null;
        Mat4 vp = draws.viewProjection;
        float lr = edgeColor.c0(), lg = edgeColor.c1(), lb = edgeColor.c2(), la = edgeColor.alpha();
        try {
            for (int i = 0; i < draws.count; i++) {
                int slot = (int) draws.order[i];
                Mesh3D srcMesh = draws.meshAt(slot);
                if (srcMesh.indexCount() == 0) continue;
                Mesh3D wire = wireframeCache.getOrBuild(srcMesh, edgeColor);
                @Nullable InstanceBuffer3D inst = draws.instanceBuffers[slot];
                if (inst != null) {
                    Mat4 baseWorld = draws.modelAt(slot);
                    int instCount = inst.instanceCount();
                    for (int k = 0; k < instCount; k++) {
                        Mat4 instWorld = baseWorld.multiply(inst.matrixAt(k));
                        if (SoftwareDrawList.isOutsideFrustum(vp, instWorld, srcMesh.bounds())) continue;
                        writeClipProduct(vp, instWorld, instMvp);
                        for (int e = 0; e < wire.indexCount(); e += 2) {
                            loadVertex(instMvp, wire, wire.indexAt(e), 0, false, false, instWorld,
                                    lr, lg, lb, la, polyA, 0);
                            loadVertex(instMvp, wire, wire.indexAt(e + 1), 0, false, false, instWorld,
                                    lr, lg, lb, la, polyA, CLIP_STRIDE);
                            drawClippedLine(lineMat, width, height);
                        }
                    }
                } else {
                    int matrix = slot * 16;
                    for (int e = 0; e < wire.indexCount(); e += 2) {
                        loadVertex(draws.transforms, wire, wire.indexAt(e), matrix, false, false, null,
                                lr, lg, lb, la, polyA, 0);
                        loadVertex(draws.transforms, wire, wire.indexAt(e + 1), matrix, false, false, null,
                                lr, lg, lb, la, polyA, CLIP_STRIDE);
                        drawClippedLine(lineMat, width, height);
                    }
                }
            }
        } finally {
            activeLineDepthBias = 0f;
        }
    }

    /// Evaluates {@link InfiniteGrid3D} analytically per pixel, matching {@code Oruto3DShaders.FS_INFINITE_GRID}.
    private void renderInfiniteGrid(InfiniteGrid3D grid, int width, int height) {
        Mat4 vp = draws.viewProjection;
        @Nullable Mat4 invVP = vp.invert();
        if (invVP == null) return;

        float planeY = grid.planeY();
        float minorStep = grid.minorStep();
        float majorStep = grid.majorStep();
        float fadeRadius = grid.fadeRadius();
        float camX = draws.cameraPosition.x();
        float camZ = draws.cameraPosition.z();

        Color minorLin = grid.minorColor().toLinearSRGB();
        Color majorLin = grid.majorColor().toLinearSRGB();
        Color axisXLin = grid.axisXColor().toLinearSRGB();
        Color axisZLin = grid.axisZColor().toLinearSRGB();

        float minR = minorLin.c0(), minG = minorLin.c1(), minB = minorLin.c2(), minA = minorLin.alpha();
        float majR = majorLin.c0(), majG = majorLin.c1(), majB = majorLin.c2(), majA = majorLin.alpha();
        float axR = axisXLin.c0(), axG = axisXLin.c1(), axB = axisXLin.c2(), axA = axisXLin.alpha();
        float azR = axisZLin.c0(), azG = axisZLin.c1(), azB = axisZLin.c2(), azA = axisZLin.alpha();

        float invW = 2f / width;
        float invH = 2f / height;
        float fadeStart = fadeRadius * 0.2f;
        float invFadeSpan = 1f / (fadeRadius * 0.8f);

        for (int py = 0; py < height; py++) {
            float ndcY = 1f - (py + 0.5f) * invH;
            float ndcYDown = 1f - (py + 1.5f) * invH;
            int row = py * width;
            for (int px = 0; px < width; px++) {
                float ndcX = (px + 0.5f) * invW - 1f;
                Vec4 n0 = invVP.transformVec4(new Vec4(ndcX, ndcY, 0f, 1f));
                Vec4 f0 = invVP.transformVec4(new Vec4(ndcX, ndcY, 1f, 1f));
                if (Math.abs(n0.w()) < 1e-6f || Math.abs(f0.w()) < 1e-6f) continue;
                float ox = n0.x() / n0.w(), oy = n0.y() / n0.w(), oz = n0.z() / n0.w();
                float fx = f0.x() / f0.w(), fy = f0.y() / f0.w(), fz = f0.z() / f0.w();
                float dy = fy - oy;
                if (Math.abs(dy) < 1e-7f) continue;
                float t = (planeY - oy) / dy;
                if (t <= 0f || t > 1f || !Float.isFinite(t)) continue;

                float wx = ox + (fx - ox) * t;
                float wz = oz + (fz - oz) * t;
                if (!Float.isFinite(wx) || !Float.isFinite(wz)) continue;

                // Clip-space depth matching vp (read-only LESS_EQUAL depth test).
                float cz = vp.m20 * wx + vp.m21 * planeY + vp.m22 * wz + vp.m23;
                float cw = vp.m30 * wx + vp.m31 * planeY + vp.m32 * wz + vp.m33;
                if (cw <= 1e-6f) continue;
                float zNdc = cz / cw;
                int idx = row + px;
                if (zNdc < 0f || zNdc > 1f || zNdc > zBuffer[idx]) continue;

                // Distance-based fade rejects distant pixels cheaply before neighbor derivative rays.
                float ddx = wx - camX;
                float ddz = wz - camZ;
                float distXZ = (float) Math.sqrt(ddx * ddx + ddz * ddz);
                if (distXZ >= fadeRadius) continue;

                // Estimate screen-space world footprint (|dP/dx| + |dP/dy|) matching GPU fwidth().
                float ndcXRight = (px + 1.5f) * invW - 1f;
                float dfx = 0f, dfz = 0f;
                float[] rightHit = intersectPlaneRay(invVP, ndcXRight, ndcY, planeY);
                if (rightHit != null) {
                    dfx += Math.abs(rightHit[0] - wx);
                    dfz += Math.abs(rightHit[1] - wz);
                }
                float[] downHit = intersectPlaneRay(invVP, ndcX, ndcYDown, planeY);
                if (downHit != null) {
                    dfx += Math.abs(downHit[0] - wx);
                    dfz += Math.abs(downHit[1] - wz);
                }
                // Fallback derivative when neighbor ray runs parallel to the horizon.
                if (dfx < 1e-6f) dfx = Math.max(1e-4f, distXZ * 0.004f);
                if (dfz < 1e-6f) dfz = Math.max(1e-4f, distXZ * 0.004f);

                float minorLine = evalGridLine(wx, wz, minorStep, dfx, dfz);
                float majorLine = evalGridLine(wx, wz, majorStep, dfx, dfz);
                float axisXw = Math.max(dfz, 1e-5f) * 1.5f;
                float axisXLine = 1f - Math.min(Math.abs(wz) / axisXw, 1f);
                float axisZw = Math.max(dfx, 1e-5f) * 1.5f;
                float axisZLine = 1f - Math.min(Math.abs(wx) / axisZw, 1f);

                // Premultiplied Porter-Duff SRC_OVER layering: minor -> major -> Z-axis -> X-axis.
                float mA = minA * minorLine;
                float jA = majA * majorLine;
                float zA = azA * axisZLine;
                float xA = axA * axisXLine;

                float outR = minR * mA;
                float outG = minG * mA;
                float outB = minB * mA;
                float outA = mA;

                float invJ = 1f - jA;
                outR = majR * jA + outR * invJ;
                outG = majG * jA + outG * invJ;
                outB = majB * jA + outB * invJ;
                outA = jA + outA * invJ;

                float invZ = 1f - zA;
                outR = azR * zA + outR * invZ;
                outG = azG * zA + outG * invZ;
                outB = azB * zA + outB * invZ;
                outA = zA + outA * invZ;

                float invX = 1f - xA;
                outR = axR * xA + outR * invX;
                outG = axG * xA + outG * invX;
                outB = axB * xA + outB * invX;
                outA = xA + outA * invX;

                float fadeT = Math.clamp((distXZ - fadeStart) * invFadeSpan, 0f, 1f);
                float fade = 1f - fadeT * fadeT * (3f - 2f * fadeT);
                outR *= fade;
                outG *= fade;
                outB *= fade;
                outA *= fade;
                if (outA < 0.002f) continue;
                writePixel(idx, outR, outG, outB, outA, true);
            }
        }
    }

    /// Intersects a screen-space NDC ray with horizontal plane {@code y = planeY}, returning {@code [wx, wz]} or {@code null}.
    private static float @Nullable [] intersectPlaneRay(Mat4 invVP, float ndcX, float ndcY, float planeY) {
        Vec4 n = invVP.transformVec4(new Vec4(ndcX, ndcY, 0f, 1f));
        Vec4 f = invVP.transformVec4(new Vec4(ndcX, ndcY, 1f, 1f));
        if (Math.abs(n.w()) < 1e-6f || Math.abs(f.w()) < 1e-6f) return null;
        float ox = n.x() / n.w(), oy = n.y() / n.w(), oz = n.z() / n.w();
        float fx = f.x() / f.w(), fy = f.y() / f.w(), fz = f.z() / f.w();
        float dy = fy - oy;
        if (Math.abs(dy) < 1e-7f) return null;
        float t = (planeY - oy) / dy;
        if (!Float.isFinite(t) || t <= 0f) return null;
        return new float[] {ox + (fx - ox) * t, oz + (fz - oz) * t};
    }

    /// Evaluates anti-aliased grid line coverage with moire fading for spacing {@code step}.
    private static float evalGridLine(float wx, float wz, float step, float dfx, float dfz) {
        float cx = wx / step;
        float cz = wz / step;
        float rdx = dfx / step;
        float rdz = dfz / step;
        float dx = Math.max(rdx, 1e-5f);
        float dz = Math.max(rdz, 1e-5f);
        float fx = (cx - 0.5f) - (float) Math.floor(cx - 0.5f);
        float fz = (cz - 0.5f) - (float) Math.floor(cz - 0.5f);
        float distX = Math.abs(fx - 0.5f) / dx;
        float distZ = Math.abs(fz - 0.5f) / dz;
        float moireFade = Math.clamp(1.5f - Math.max(rdx, rdz), 0f, 1f);
        return (1f - Math.min(Math.min(distX, distZ), 1f)) * moireFade;
    }

    /// Rasterizes depth-cleared overlay nodes (such as {@code TransformGizmo3D} handles) on top of the frame.
    private void renderOverlayNodes(List<Node3D> overlayNodes, int width, int height) {
        Mat4 vp = draws.viewProjection;
        // Render opaque overlay nodes before translucent overlay nodes (e.g., rotation arc sector).
        for (int pass = 0; pass < 2; pass++) {
            boolean wantTransparent = pass == 1;
            for (int n = 0; n < overlayNodes.size(); n++) {
                Node3D node = overlayNodes.get(n);
                if (!node.visible() || node.mesh().indexCount() == 0) continue;
                Material3D mat = node.material();
                if (mat.transparent() != wantTransparent) continue;
                Mesh3D mesh = node.mesh();
                Mat4 world = node.transform();
                writeClipProduct(vp, world, instMvp);
                Color tint = mat.baseColor().toLinearSRGB();
                float tr = tint.c0(), tg = tint.c1(), tb = tint.c2(), ta = tint.alpha();
                if (mesh.topology() == GPUTopology.LINES) {
                    for (int i = 0; i < mesh.indexCount(); i += 2) {
                        loadVertex(instMvp, mesh, mesh.indexAt(i), 0, false, false, world, tr, tg, tb, ta, polyA, 0);
                        loadVertex(instMvp, mesh, mesh.indexAt(i + 1), 0, false, false, world, tr, tg, tb, ta, polyA, CLIP_STRIDE);
                        drawClippedLine(mat, width, height);
                    }
                    continue;
                }
                boolean normals = mat.lit();
                if (normals) {
                    world.writeNormalRows(nrmSeg, 0L);
                }
                for (int i = 0; i < mesh.indexCount(); i += 3) {
                    for (int j = 0; j < 3; j++) {
                        loadVertex(instMvp, mesh, mesh.indexAt(i + j), 0, normals, false, world,
                                tr, tg, tb, ta, polyA, j * CLIP_STRIDE);
                    }
                    boolean a = inFront(polyA, 0), b = inFront(polyA, CLIP_STRIDE), c = inFront(polyA, 2 * CLIP_STRIDE);
                    if (a && b && c) {
                        project(polyA, 3, width, height);
                        rasterTriangle(polyA, 0, CLIP_STRIDE, 2 * CLIP_STRIDE, width, height, mat);
                        continue;
                    }
                    if (!a && !b && !c) continue;
                    int clipped = clipNearPlane(3, polyA, polyB);
                    if (clipped < 3) continue;
                    project(polyB, clipped, width, height);
                    for (int t = 1; t + 1 < clipped; t++) {
                        rasterTriangle(polyB, 0, t * CLIP_STRIDE, (t + 1) * CLIP_STRIDE, width, height, mat);
                    }
                }
            }
        }
    }

    /// Fills the background according to the active {@link EnvironmentBackdrop} policy.
    private void renderBackdrop(int width, int height) {
        int count = width * height;
        @Nullable Environment3D env = draws.environment;
        if (env == null || env.backdrop() == EnvironmentBackdrop.SOLID_COLOR) {
            Arrays.fill(pixels, 0, count, draws.clear);
            return;
        }
        @Nullable Mat4 invVP = draws.viewProjection.invert();
        if (invVP == null) {
            Arrays.fill(pixels, 0, count, draws.clear);
            return;
        }
        boolean envMap = env.backdrop() == EnvironmentBackdrop.ENVIRONMENT_MAP;
        float[] scratch = laneScratch[0];
        float[] rad = new float[3];
        float[] uvTmp = new float[2];
        float[] zenith = new float[3];
        float[] horizon = new float[3];
        float[] ground = new float[3];
        if (!envMap) {
            env.sampleDiffuseIrradianceInto(0f, 1f, 0f, zenith, uvTmp);
            env.sampleDiffuseIrradianceInto(1f, 0f, 0f, horizon, uvTmp);
            env.sampleDiffuseIrradianceInto(0f, -1f, 0f, ground, uvTmp);
        }
        float invW = 2f / width;
        float invH = 2f / height;
        for (int py = 0; py < height; py++) {
            float ndcY = 1f - (py + 0.5f) * invH;
            int row = py * width;
            for (int px = 0; px < width; px++) {
                float ndcX = (px + 0.5f) * invW - 1f;
                Vec3 pNear = invVP.transformPoint(new Vec3(ndcX, ndcY, 0f));
                Vec3 pFar = invVP.transformPoint(new Vec3(ndcX, ndcY, 1f));
                float dx = pFar.x() - pNear.x();
                float dy = pFar.y() - pNear.y();
                float dz = pFar.z() - pNear.z();
                float lenSq = dx * dx + dy * dy + dz * dz;
                if (lenSq > 1e-12f && Float.isFinite(lenSq)) {
                    float invLen = 1f / (float) Math.sqrt(lenSq);
                    dx *= invLen;
                    dy *= invLen;
                    dz *= invLen;
                } else {
                    dx = 0f;
                    dy = 0f;
                    dz = -1f;
                }
                if (envMap) {
                    env.sampleEnvironmentInto(dx, dy, dz, rad, uvTmp);
                } else if (dy >= 0f) {
                    float t = (float) Math.pow(Math.clamp(dy, 0f, 1f), 0.7);
                    rad[0] = horizon[0] + (zenith[0] - horizon[0]) * t;
                    rad[1] = horizon[1] + (zenith[1] - horizon[1]) * t;
                    rad[2] = horizon[2] + (zenith[2] - horizon[2]) * t;
                } else {
                    float t = Math.clamp(-dy, 0f, 1f);
                    rad[0] = horizon[0] + (ground[0] - horizon[0]) * t;
                    rad[1] = horizon[1] + (ground[1] - horizon[1]) * t;
                    rad[2] = horizon[2] + (ground[2] - horizon[2]) * t;
                }
                draws.toneMapping.applyInto(rad[0], rad[1], rad[2], scratch);
                pixels[row + px] = (Color.linearToSRGB8(scratch[0]) << 24)
                        | (Color.linearToSRGB8(scratch[1]) << 16)
                        | (Color.linearToSRGB8(scratch[2]) << 8)
                        | 255;
            }
        }
    }

    /// Rasterizes opaque shadow-casting triangle geometry into {@link #shadowDepth} when a directional light casts shadows.
    private void renderShadowPass(Scene3D scene) {
        shadowActive = false;
        if (draws.shadowLightIndex < 0) return;
        AABB worldBounds = scene.worldBounds();
        if (worldBounds.isEmpty()) return;

        int shadowTexels = SHADOW_MAP_SIZE * SHADOW_MAP_SIZE;
        if (shadowDepth.length < shadowTexels) {
            shadowDepth = new float[shadowTexels];
        }
        Arrays.fill(shadowDepth, 0, shadowTexels, 1.0f);
        shadowVP = ShadowFrustum3D.computeLightViewProjection(worldBounds, draws.shadowLightDir);
        shadowNormalBias = Math.max(0.005f, worldBounds.radius() * 0.004f);
        shadowActive = true;

        for (int i = 0; i < draws.count; i++) {
            int slot = (int) draws.order[i];
            Material3D mat = draws.materialAt(slot);
            if (mat.transparent()) continue;
            Mesh3D mesh = draws.meshAt(slot);
            if (mesh.topology() != GPUTopology.TRIANGLES || mesh.indexCount() == 0) continue;
            Mat4 baseWorld = draws.modelAt(slot);
            @Nullable InstanceBuffer3D inst = draws.instanceBuffers[slot];
            if (inst == null) {
                writeClipProduct(shadowVP, baseWorld, shadowMvp);
                rasterShadowMesh(mesh, shadowMvp, mat.cullMode());
            } else {
                int instCount = inst.instanceCount();
                for (int k = 0; k < instCount; k++) {
                    Mat4 instWorld = baseWorld.multiply(inst.matrixAt(k));
                    writeClipProduct(shadowVP, instWorld, shadowMvp);
                    rasterShadowMesh(mesh, shadowMvp, mat.cullMode());
                }
            }
        }
    }

    /// Rasterizes one triangle mesh into the CPU shadow depth map.
    private void rasterShadowMesh(Mesh3D mesh, float[] mvp, GPUCullMode cull) {
        int idxCount = mesh.indexCount();
        for (int i = 0; i < idxCount; i += 3) {
            int o0 = mesh.indexAt(i) * Mesh3D.FLOATS_PER_VERTEX;
            int o1 = mesh.indexAt(i + 1) * Mesh3D.FLOATS_PER_VERTEX;
            int o2 = mesh.indexAt(i + 2) * Mesh3D.FLOATS_PER_VERTEX;

            float x0 = mesh.vertexFloat(o0), y0 = mesh.vertexFloat(o0 + 1), z0 = mesh.vertexFloat(o0 + 2);
            float x1 = mesh.vertexFloat(o1), y1 = mesh.vertexFloat(o1 + 1), z1 = mesh.vertexFloat(o1 + 2);
            float x2 = mesh.vertexFloat(o2), y2 = mesh.vertexFloat(o2 + 1), z2 = mesh.vertexFloat(o2 + 2);

            float cx0 = mvp[0] * x0 + mvp[1] * y0 + mvp[2] * z0 + mvp[3];
            float cy0 = mvp[4] * x0 + mvp[5] * y0 + mvp[6] * z0 + mvp[7];
            float cz0 = mvp[8] * x0 + mvp[9] * y0 + mvp[10] * z0 + mvp[11];
            float cw0 = mvp[12] * x0 + mvp[13] * y0 + mvp[14] * z0 + mvp[15];

            float cx1 = mvp[0] * x1 + mvp[1] * y1 + mvp[2] * z1 + mvp[3];
            float cy1 = mvp[4] * x1 + mvp[5] * y1 + mvp[6] * z1 + mvp[7];
            float cz1 = mvp[8] * x1 + mvp[9] * y1 + mvp[10] * z1 + mvp[11];
            float cw1 = mvp[12] * x1 + mvp[13] * y1 + mvp[14] * z1 + mvp[15];

            float cx2 = mvp[0] * x2 + mvp[1] * y2 + mvp[2] * z2 + mvp[3];
            float cy2 = mvp[4] * x2 + mvp[5] * y2 + mvp[6] * z2 + mvp[7];
            float cz2 = mvp[8] * x2 + mvp[9] * y2 + mvp[10] * z2 + mvp[11];
            float cw2 = mvp[12] * x2 + mvp[13] * y2 + mvp[14] * z2 + mvp[15];

            if (cw0 <= 1e-5f || cw1 <= 1e-5f || cw2 <= 1e-5f) continue;
            float iw0 = 1f / cw0, iw1 = 1f / cw1, iw2 = 1f / cw2;
            float sx0 = (cx0 * iw0 * 0.5f + 0.5f) * SHADOW_MAP_SIZE;
            float sy0 = (0.5f - cy0 * iw0 * 0.5f) * SHADOW_MAP_SIZE;
            float sz0 = cz0 * iw0;
            float sx1 = (cx1 * iw1 * 0.5f + 0.5f) * SHADOW_MAP_SIZE;
            float sy1 = (0.5f - cy1 * iw1 * 0.5f) * SHADOW_MAP_SIZE;
            float sz1 = cz1 * iw1;
            float sx2 = (cx2 * iw2 * 0.5f + 0.5f) * SHADOW_MAP_SIZE;
            float sy2 = (0.5f - cy2 * iw2 * 0.5f) * SHADOW_MAP_SIZE;
            float sz2 = cz2 * iw2;
            rasterShadowTriangle(sx0, sy0, sz0, sx1, sy1, sz1, sx2, sy2, sz2, cull);
        }
    }

    /// Depth-only triangle rasterizer writing minimum depth into {@link #shadowDepth}.
    private void rasterShadowTriangle(float x0, float y0, float z0,
                                      float x1, float y1, float z1,
                                      float x2, float y2, float z2,
                                      GPUCullMode cull) {
        double area = SoftwareTriangleBins.visibleArea(x0, y0, x1, y1, x2, y2, cull);
        if (area == 0) return;
        float sign = area < 0 ? -1f : 1f;
        double invArea = 1.0 / Math.abs(area);
        boolean inc0 = inclusive(x1, y1, x2, y2, sign);
        boolean inc1 = inclusive(x2, y2, x0, y0, sign);
        boolean inc2 = inclusive(x0, y0, x1, y1, sign);

        int minX = SoftwareTriangleBins.first(x0, x1, x2, 0);
        int maxX = SoftwareTriangleBins.last(x0, x1, x2, SHADOW_MAP_SIZE - 1);
        int minY = SoftwareTriangleBins.first(y0, y1, y2, 0);
        int maxY = SoftwareTriangleBins.last(y0, y1, y2, SHADOW_MAP_SIZE - 1);
        if (minX > maxX || minY > maxY) return;

        double dx0 = ((double) y2 - y1) * sign, dy0 = ((double) x1 - x2) * sign;
        double dx1 = ((double) y0 - y2) * sign, dy1 = ((double) x2 - x0) * sign;
        double dx2 = ((double) y1 - y0) * sign, dy2 = ((double) x0 - x1) * sign;
        double c0 = ((double) x2 * y1 - (double) x1 * y2) * sign + dx0 * (minX + 0.5);
        double c1 = ((double) x0 * y2 - (double) x2 * y0) * sign + dx1 * (minX + 0.5);
        double c2 = ((double) x1 * y0 - (double) x0 * y1) * sign + dx2 * (minX + 0.5);
        for (int py = minY; py <= maxY; py++) {
            double cy = py + 0.5;
            double e0 = c0 + dy0 * cy, e1 = c1 + dy1 * cy, e2 = c2 + dy2 * cy;
            int row = py * SHADOW_MAP_SIZE;
            for (int px = minX; px <= maxX; px++, e0 += dx0, e1 += dx1, e2 += dx2) {
                if (e0 < 0 || e1 < 0 || e2 < 0) continue;
                if ((e0 == 0 && !inc0) || (e1 == 0 && !inc1) || (e2 == 0 && !inc2)) continue;
                float b0 = (float) (e0 * invArea);
                float b1 = (float) (e1 * invArea);
                float b2 = (float) (e2 * invArea);
                float z = b0 * z0 + b1 * z1 + b2 * z2;
                if (z >= 0f && z <= 1f) {
                    int idx = row + px;
                    if (z < shadowDepth[idx]) shadowDepth[idx] = z;
                }
            }
        }
    }

    /// Counts consecutive non-instanced opaque slots that can share a mesh, material and tile pass.
    private int batchSize(int start, Mesh3D mesh, Material3D firstMat) {
        int indices = mesh.indexCount();
        if (firstMat.transparent() || draws.count - start < 8 || mesh.topology() != GPUTopology.TRIANGLES
                || indices > 1024 || indices < mesh.vertexCount()) return 1;
        int limit = Math.min(draws.count - start, INSTANCE_INDEX_LIMIT / indices);
        int n = 1;
        while (n < limit) {
            int nextSlot = (int) draws.order[start + n];
            if (draws.instanceBuffers[nextSlot] != null
                    || draws.meshAt(nextSlot) != mesh
                    || draws.materialAt(nextSlot) != firstMat) break;
            n++;
        }
        return n >= 8 ? n : 1;
    }

    /// Renders an opaque {@link InstancedMeshNode3D} batch with per-instance world matrices and linear color tints.
    private void drawInstancedOpaque(Mesh3D mesh, Material3D mat, Mat4 baseWorld, Color matTint,
                                     InstanceBuffer3D inst, int width, int height) {
        int instCount = inst.instanceCount();
        int idxCount = mesh.indexCount();
        int vCount = mesh.vertexCount();
        boolean normals = mat.lit() || activeShadingMode == Viewport3DShadingMode.NORMALS;
        boolean pbr = mat.pbr() && activeShadingMode != Viewport3DShadingMode.NORMALS;
        activeTangents = pbr ? mesh.rawTangents() : null;
        boolean isLines = mesh.topology() == GPUTopology.LINES;
        Mat4 vp = draws.viewProjection;
        float mr = matTint.c0(), mg = matTint.c1(), mb = matTint.c2(), ma = matTint.alpha();
        boolean hasColors = inst.hasColors();
        boolean indexed = !isLines && vCount <= 262144 && idxCount >= vCount;
        if (indexed && vertices.length < vCount * CLIP_STRIDE) {
            vertices = new float[vCount * CLIP_STRIDE];
        }

        try {
            for (int k = 0; k < instCount; k++) {
                Mat4 instWorld = baseWorld.multiply(inst.matrixAt(k));
                if (SoftwareDrawList.isOutsideFrustum(vp, instWorld, mesh.bounds())) continue;
                writeClipProduct(vp, instWorld, instMvp);
                float tr = hasColors ? mr * inst.colorFloat(k, 0) : mr;
                float tg = hasColors ? mg * inst.colorFloat(k, 1) : mg;
                float tb = hasColors ? mb * inst.colorFloat(k, 2) : mb;
                float ta = hasColors ? ma * inst.colorFloat(k, 3) : ma;

                if (isLines) {
                    for (int i = 0; i < idxCount; i += 2) {
                        loadVertex(instMvp, mesh, mesh.indexAt(i), 0, false, false, instWorld, tr, tg, tb, ta, polyA, 0);
                        loadVertex(instMvp, mesh, mesh.indexAt(i + 1), 0, false, false, instWorld, tr, tg, tb, ta, polyA, CLIP_STRIDE);
                        drawClippedLine(mat, width, height);
                    }
                    continue;
                }
                if (normals) {
                    instWorld.writeNormalRows(nrmSeg, 0L);
                }
                if (indexed) {
                    boolean allFront = true;
                    for (int i = 0; i < vCount; i++) {
                        int p = i * CLIP_STRIDE;
                        loadVertex(instMvp, mesh, i, 0, normals, pbr, instWorld, tr, tg, tb, ta, vertices, p);
                        allFront &= inFront(vertices, p);
                    }
                    if (allFront) {
                        project(vertices, vCount, width, height);
                        for (int i = 0; i < idxCount; i += 3) {
                            rasterTriangle(vertices, mesh.indexAt(i) * CLIP_STRIDE,
                                    mesh.indexAt(i + 1) * CLIP_STRIDE, mesh.indexAt(i + 2) * CLIP_STRIDE,
                                    width, height, mat);
                        }
                        continue;
                    }
                }
                for (int i = 0; i < idxCount; i += 3) {
                    for (int j = 0; j < 3; j++) {
                        int id = mesh.indexAt(i + j);
                        if (indexed) {
                            System.arraycopy(vertices, id * CLIP_STRIDE, polyA, j * CLIP_STRIDE, CLIP_STRIDE);
                        } else {
                            loadVertex(instMvp, mesh, id, 0, normals, pbr, instWorld, tr, tg, tb, ta, polyA, j * CLIP_STRIDE);
                        }
                    }
                    boolean a = inFront(polyA, 0), b = inFront(polyA, CLIP_STRIDE), c = inFront(polyA, 2 * CLIP_STRIDE);
                    if (a && b && c) {
                        project(polyA, 3, width, height);
                        rasterTriangle(polyA, 0, CLIP_STRIDE, 2 * CLIP_STRIDE, width, height, mat);
                        continue;
                    }
                    if (!a && !b && !c) continue;
                    int clipped = clipNearPlane(3, polyA, polyB);
                    if (clipped < 3) continue;
                    project(polyB, clipped, width, height);
                    for (int t = 1; t + 1 < clipped; t++) {
                        rasterTriangle(polyB, 0, t * CLIP_STRIDE, (t + 1) * CLIP_STRIDE, width, height, mat);
                    }
                }
            }
        } finally {
            activeTangents = null;
        }
    }

    /// Writes the product {@code vp * model} into {@code out[0..15]}.
    private static void writeClipProduct(Mat4 vp, Mat4 model, float[] out) {
        out[0] = vp.m00 * model.m00 + vp.m01 * model.m10 + vp.m02 * model.m20 + vp.m03 * model.m30;
        out[1] = vp.m00 * model.m01 + vp.m01 * model.m11 + vp.m02 * model.m21 + vp.m03 * model.m31;
        out[2] = vp.m00 * model.m02 + vp.m01 * model.m12 + vp.m02 * model.m22 + vp.m03 * model.m32;
        out[3] = vp.m00 * model.m03 + vp.m01 * model.m13 + vp.m02 * model.m23 + vp.m03 * model.m33;
        out[4] = vp.m10 * model.m00 + vp.m11 * model.m10 + vp.m12 * model.m20 + vp.m13 * model.m30;
        out[5] = vp.m10 * model.m01 + vp.m11 * model.m11 + vp.m12 * model.m21 + vp.m13 * model.m31;
        out[6] = vp.m10 * model.m02 + vp.m11 * model.m12 + vp.m12 * model.m22 + vp.m13 * model.m32;
        out[7] = vp.m10 * model.m03 + vp.m11 * model.m13 + vp.m12 * model.m23 + vp.m13 * model.m33;
        out[8] = vp.m20 * model.m00 + vp.m21 * model.m10 + vp.m22 * model.m20 + vp.m23 * model.m30;
        out[9] = vp.m20 * model.m01 + vp.m21 * model.m11 + vp.m22 * model.m21 + vp.m23 * model.m31;
        out[10] = vp.m20 * model.m02 + vp.m21 * model.m12 + vp.m22 * model.m22 + vp.m23 * model.m32;
        out[11] = vp.m20 * model.m03 + vp.m21 * model.m13 + vp.m22 * model.m23 + vp.m23 * model.m33;
        out[12] = vp.m30 * model.m00 + vp.m31 * model.m10 + vp.m32 * model.m20 + vp.m33 * model.m30;
        out[13] = vp.m30 * model.m01 + vp.m31 * model.m11 + vp.m32 * model.m21 + vp.m33 * model.m31;
        out[14] = vp.m30 * model.m02 + vp.m31 * model.m12 + vp.m32 * model.m22 + vp.m33 * model.m32;
        out[15] = vp.m30 * model.m03 + vp.m31 * model.m13 + vp.m32 * model.m23 + vp.m33 * model.m33;
    }

    /// Transforms one draw slot or an ordered run of opaque slots sharing a mesh and material.
    private void drawNodes(int start, int instances, Mesh3D mesh, Material3D mat, int width, int height,
                           boolean parallel) {
        int index = (int) draws.order[start];
        int idxCount = mesh.indexCount();
        boolean sortTranslucent = mat.transparent() && mesh.topology() == GPUTopology.TRIANGLES;
        if (sortTranslucent) {
            sortState.sortIfNeeded(mesh, draws.modelAt(index), draws.cameraPosition);
            activeIndexOverride = sortState.sortedIndices();
        } else {
            activeIndexOverride = null;
        }
        long sortRev = sortTranslucent ? sortState.revision() : -1L;

        if (index == projectedIndex && projectedRevision == draws.revision
                && projectedSortRevision == sortRev
                && projectedWidth == width && projectedHeight == height) {
            drawProjected(mesh, mat, instances, width, height);
            return;
        }
        Color tint = Objects.requireNonNull(draws.tints[index]);
        int matrix = index * 16;
        float tr = tint.c0(), tg = tint.c1(), tb = tint.c2(), ta = tint.alpha();

        if (mesh.topology() == GPUTopology.LINES) {
            for (int i = 0; i < idxCount; i += 2) {
                int i0 = mesh.indexAt(i);
                int i1 = mesh.indexAt(i + 1);
                loadVertex(draws.transforms, mesh, i0, matrix, false, false, null, tr, tg, tb, ta, polyA, 0);
                loadVertex(draws.transforms, mesh, i1, matrix, false, false, null, tr, tg, tb, ta, polyA, CLIP_STRIDE);
                drawClippedLine(mat, width, height);
            }
            return;
        }

        boolean normals = mat.lit() || activeShadingMode == Viewport3DShadingMode.NORMALS;
        boolean pbr = mat.pbr() && activeShadingMode != Viewport3DShadingMode.NORMALS;
        activeTangents = pbr ? mesh.rawTangents() : null;
        int count = mesh.vertexCount();
        // Bound persistent storage and keep sparse or unshared meshes on the streaming path.
        boolean indexed = count <= 262144 && idxCount >= count;
        try {
            if (indexed) {
                projectedIndex = -1;
                int total = instances * count;
                if (vertices.length < total * CLIP_STRIDE) vertices = new float[total * CLIP_STRIDE];
                boolean visible = true;
                for (int j = 0; j < instances; j++) {
                    int id = (int) draws.order[start + j];
                    Mat4 model = draws.modelAt(id);
                    if (normals) model.writeNormalRows(nrmSeg, 0L);
                    int base = j * count;
                    for (int i = 0; i < count; i++) {
                        int p = (base + i) * CLIP_STRIDE;
                        loadVertex(draws.transforms, mesh, i, id * 16, normals, pbr, model, tr, tg, tb, ta, vertices, p);
                        visible &= inFront(vertices, p);
                    }
                }
                if (visible) {
                    project(vertices, total, width, height);
                    tiled = parallel && tiles.build(mesh, activeIndexOverride, vertices, CLIP_STRIDE,
                            instances, mat.cullMode(), width, height);
                    projectedIndex = index;
                    projectedRevision = draws.revision;
                    projectedSortRevision = sortRev;
                    projectedWidth = width;
                    projectedHeight = height;
                    drawProjected(mesh, mat, instances, width, height);
                    return;
                }
            } else if (normals) {
                draws.modelAt(index).writeNormalRows(nrmSeg, 0L);
            }
            for (int j = 0; j < instances; j++) {
                drawClipped(mesh, mat, width, height, indexed, j * count, (int) draws.order[start + j], tint);
            }
        } finally {
            activeTangents = null;
        }
    }

    /// Streams one mesh through near clipping from transformed vertices or directly from its source.
    private void drawClipped(Mesh3D mesh, Material3D mat, int width, int height, boolean indexed, int base,
                             int index, Color tint) {
        int @Nullable [] override = activeIndexOverride;
        boolean pbr = mat.pbr();
        Mat4 model = draws.modelAt(index);
        for (int i = 0; i < mesh.indexCount(); i += 3) {
            for (int j = 0; j < 3; j++) {
                int id = override != null ? override[i + j] : mesh.indexAt(i + j);
                if (indexed) System.arraycopy(vertices, (base + id) * CLIP_STRIDE, polyA, j * CLIP_STRIDE, CLIP_STRIDE);
                else loadVertex(draws.transforms, mesh, id, index * 16,
                        mat.lit() || activeShadingMode == Viewport3DShadingMode.NORMALS, pbr, model,
                        tint.c0(), tint.c1(), tint.c2(), tint.alpha(), polyA, j * CLIP_STRIDE);
            }
            boolean a = inFront(polyA, 0), b = inFront(polyA, CLIP_STRIDE), c = inFront(polyA, 2 * CLIP_STRIDE);
            if (a && b && c) {
                project(polyA, 3, width, height);
                rasterTriangle(polyA, 0, CLIP_STRIDE, 2 * CLIP_STRIDE, width, height, mat);
                continue;
            }
            if (!a && !b && !c) continue;
            int clipped = clipNearPlane(3, polyA, polyB);
            if (clipped < 3) continue;
            project(polyB, clipped, width, height);
            for (int t = 1; t + 1 < clipped; t++) {
                rasterTriangle(polyB, 0, t * CLIP_STRIDE, (t + 1) * CLIP_STRIDE, width, height, mat);
            }
        }
    }

    /// Replaces clip coordinates with screen position, normalized depth and reciprocal w.
    private static void project(float[] data, int count, int width, int height) {
        for (int i = 0; i < count * CLIP_STRIDE; i += CLIP_STRIDE) {
            float iw = 1f / data[i + 3];
            data[i] = (data[i] * iw * 0.5f + 0.5f) * width;
            data[i + 1] = (0.5f - data[i + 1] * iw * 0.5f) * height;
            data[i + 2] *= iw;
            data[i + 3] = iw;
        }
    }

    /// Replays prepared face chains or streams the projected triangles in mesh order.
    private void drawProjected(Mesh3D mesh, Material3D mat, int instances, int width, int height) {
        if (tiled) {
            tiles.cursor.set(0);
            tileMesh = mesh;
            tileMaterial = mat;
            try {
                workers.run(Math.ceilDiv(tiles.count, 4));
            } finally {
                tileMesh = null;
                tileMaterial = null;
            }
            return;
        }
        int @Nullable [] override = activeIndexOverride;
        for (int j = 0; j < instances; j++) {
            int base = j * mesh.vertexCount();
            for (int i = 0; i < mesh.indexCount(); i += 3) {
                int i0 = override != null ? override[i] : mesh.indexAt(i);
                int i1 = override != null ? override[i + 1] : mesh.indexAt(i + 1);
                int i2 = override != null ? override[i + 2] : mesh.indexAt(i + 2);
                rasterTriangle(vertices, (base + i0) * CLIP_STRIDE,
                        (base + i1) * CLIP_STRIDE, (base + i2) * CLIP_STRIDE,
                        width, height, mat);
            }
        }
    }

    /// Each lane owns both color and depth for its tiles until the draw completes.
    private void paintTiles(int lane) {
        Mesh3D mesh = Objects.requireNonNull(tileMesh);
        Material3D mat = Objects.requireNonNull(tileMaterial);
        int @Nullable [] override = activeIndexOverride;
        int size = SoftwareTriangleBins.SIZE;
        for (int j; (j = tiles.cursor.getAndIncrement()) < tiles.count;) {
            int tile = tiles.active[j];
            int x = (tile % tiles.pitch) * size, y = (tile / tiles.pitch) * size;
            int right = Math.min(tiles.width - 1, x + size - 1), bottom = Math.min(tiles.height - 1, y + size - 1);
            for (int ref = tiles.head[tile]; ref >= 0; ref = tiles.next[ref]) {
                int i = tiles.face[ref];
                int base = 0;
                if (i >= mesh.indexCount()) {
                    base = (i / mesh.indexCount()) * mesh.vertexCount();
                    i %= mesh.indexCount();
                }
                int i0 = override != null ? override[i] : mesh.indexAt(i);
                int i1 = override != null ? override[i + 1] : mesh.indexAt(i + 1);
                int i2 = override != null ? override[i + 2] : mesh.indexAt(i + 2);
                rasterRegion(vertices, (base + i0) * CLIP_STRIDE,
                        (base + i1) * CLIP_STRIDE, (base + i2) * CLIP_STRIDE,
                        tiles.width, mat, x, y, right, bottom, lane);
            }
        }
    }

    /// Loads one canonical mesh vertex transformed to clip space into {@code dst} at {@code off}.
    private void loadVertex(float[] t, Mesh3D mesh, int index, int matrix, boolean normals, boolean pbr,
                            @Nullable Mat4 model, float tr, float tg, float tb, float ta, float[] dst, int off) {
        int vo = index * Mesh3D.FLOATS_PER_VERTEX;
        float px = mesh.vertexFloat(vo);
        float py = mesh.vertexFloat(vo + 1);
        float pz = mesh.vertexFloat(vo + 2);
        dst[off] = t[matrix] * px + t[matrix + 1] * py + t[matrix + 2] * pz + t[matrix + 3];
        dst[off + 1] = t[matrix + 4] * px + t[matrix + 5] * py + t[matrix + 6] * pz + t[matrix + 7];
        dst[off + 2] = t[matrix + 8] * px + t[matrix + 9] * py + t[matrix + 10] * pz + t[matrix + 11];
        dst[off + 3] = t[matrix + 12] * px + t[matrix + 13] * py + t[matrix + 14] * pz + t[matrix + 15];

        dst[off + 7] = mesh.vertexFloat(vo + 8);
        dst[off + 8] = mesh.vertexFloat(vo + 9);

        dst[off + 9] = mesh.vertexFloat(vo + 12) * tr;
        dst[off + 10] = mesh.vertexFloat(vo + 13) * tg;
        dst[off + 11] = mesh.vertexFloat(vo + 14) * tb;
        dst[off + 12] = mesh.vertexFloat(vo + 15) * ta;

        float wnx = 0f, wny = 0f, wnz = 1f;
        if (normals) {
            float lnx = mesh.vertexFloat(vo + 4);
            float lny = mesh.vertexFloat(vo + 5);
            float lnz = mesh.vertexFloat(vo + 6);
            wnx = nrmBuf[0] * lnx + nrmBuf[1] * lny + nrmBuf[2] * lnz;
            wny = nrmBuf[4] * lnx + nrmBuf[5] * lny + nrmBuf[6] * lnz;
            wnz = nrmBuf[8] * lnx + nrmBuf[9] * lny + nrmBuf[10] * lnz;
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
        }
        if (pbr && model != null) {
            dst[off + 13] = model.m00 * px + model.m01 * py + model.m02 * pz + model.m03;
            dst[off + 14] = model.m10 * px + model.m11 * py + model.m12 * pz + model.m13;
            dst[off + 15] = model.m20 * px + model.m21 * py + model.m22 * pz + model.m23;

            float @Nullable [] tan = activeTangents;
            float tx, ty, tz, hand = 1f;
            if (tan != null) {
                int to = index * 4;
                float ltx = tan[to], lty = tan[to + 1], ltz = tan[to + 2];
                hand = tan[to + 3];
                tx = model.m00 * ltx + model.m01 * lty + model.m02 * ltz;
                ty = model.m10 * ltx + model.m11 * lty + model.m12 * ltz;
                tz = model.m20 * ltx + model.m21 * lty + model.m22 * ltz;
                float det3 = model.m00 * (model.m11 * model.m22 - model.m12 * model.m21)
                        - model.m01 * (model.m10 * model.m22 - model.m12 * model.m20)
                        + model.m02 * (model.m10 * model.m21 - model.m11 * model.m20);
                if (det3 < 0f) hand = -hand;
            } else {
                // Deterministic fallback tangent perpendicular to world normal.
                float rx = Math.abs(wny) < 0.9f ? 0f : 1f;
                float ry = Math.abs(wny) < 0.9f ? 1f : 0f;
                tx = ry * wnz;
                ty = -rx * wnz;
                tz = rx * wny - ry * wnx;
            }
            float tLenSq = tx * tx + ty * ty + tz * tz;
            if (tLenSq < 1e-12f || !Float.isFinite(tLenSq)) {
                tx = 1f;
                ty = 0f;
                tz = 0f;
            } else {
                float invT = 1f / (float) Math.sqrt(tLenSq);
                tx *= invT;
                ty *= invT;
                tz *= invT;
            }
            dst[off + 16] = tx;
            dst[off + 17] = ty;
            dst[off + 18] = tz;
            dst[off + 19] = hand;
        }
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
    private void drawClippedLine(Material3D mat, int width, int height) {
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
        GPUDepthState depth = mat.depthState();
        boolean blend = mat.transparent();

        float r0 = polyA[o0 + 9], g0 = polyA[o0 + 10], b0 = polyA[o0 + 11], a0 = polyA[o0 + 12];
        float dr = polyA[o1 + 9] - r0, dg = polyA[o1 + 10] - g0, db = polyA[o1 + 11] - b0, da = polyA[o1 + 12] - a0;

        int previous = -1;
        for (int s = 0; s <= steps; s++) {
            float f = (float) s / steps;
            int px = (int) Math.floor(x0 + dx * f);
            int py = (int) Math.floor(y0 + dy * f);
            if (px < 0 || py < 0 || px >= width || py >= height) continue;
            float z = Math.clamp(ndcZ0 + (ndcZ1 - ndcZ0) * f + activeLineDepthBias, 0f, 1f);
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

    /// Rasterizes one projected triangle with perspective-correct attribute interpolation and Z-buffering.
    private void rasterTriangle(float[] v, int o0, int o1, int o2, int width, int height, Material3D mat) {
        rasterRegion(v, o0, o1, o2, width, mat, 0, 0, width - 1, height - 1, 0);
    }

    /// Restricts coverage and depth writes to an inclusive pixel rectangle.
    private void rasterRegion(float[] v, int o0, int o1, int o2, int width, Material3D mat,
                              int left, int top, int right, int bottom, int lane) {
        float x0 = v[o0], y0 = v[o0 + 1], z0 = v[o0 + 2], iw0 = v[o0 + 3];
        float x1 = v[o1], y1 = v[o1 + 1], z1 = v[o1 + 2], iw1 = v[o1 + 3];
        float x2 = v[o2], y2 = v[o2 + 1], z2 = v[o2 + 2], iw2 = v[o2 + 3];

        double area = SoftwareTriangleBins.visibleArea(x0, y0, x1, y1, x2, y2, mat.cullMode());
        if (area == 0) return;
        float sign = area < 0f ? -1f : 1f;
        double invArea = 1.0 / Math.abs(area);
        boolean include0 = inclusive(x1, y1, x2, y2, sign);
        boolean include1 = inclusive(x2, y2, x0, y0, sign);
        boolean include2 = inclusive(x0, y0, x1, y1, sign);

        int minX = SoftwareTriangleBins.first(x0, x1, x2, left);
        int maxX = SoftwareTriangleBins.last(x0, x1, x2, right);
        int minY = SoftwareTriangleBins.first(y0, y1, y2, top);
        int maxY = SoftwareTriangleBins.last(y0, y1, y2, bottom);
        if (minX > maxX || minY > maxY) return;

        GPUDepthState depth = mat.depthState();
        boolean blend = mat.transparent(), lit = mat.lit(), pbr = mat.pbr();
        float specStrength = mat.specularStrength(), shininess = mat.shininess(), alphaCutoff = mat.alphaCutoff();
        @Nullable Texture3D tex = mat.albedoTexture();
        float vx = draws.view.x(), vy = draws.view.y(), vz = draws.view.z();
        float lx = draws.light.x(), ly = draws.light.y(), lz = draws.light.z();
        float hx = draws.half.x(), hy = draws.half.y(), hz = draws.half.z();
        float skyR = draws.sky.c0(), skyG = draws.sky.c1(), skyB = draws.sky.c2();
        float gndR = draws.ground.c0(), gndG = draws.ground.c1(), gndB = draws.ground.c2();
        float lkr = draws.keyR, lkg = draws.keyG, lkb = draws.keyB, ambIntensity = draws.ambient;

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

                if (activeShadingMode == Viewport3DShadingMode.NORMALS) {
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
                    if (mat.doubleSided() && (nx * vx + ny * vy + nz * vz < 0f)) {
                        nx = -nx;
                        ny = -ny;
                        nz = -nz;
                    }
                    if (depth.writeEnabled()) zBuffer[idx] = z;
                    int r8 = Math.clamp(Math.round((nx * 0.5f + 0.5f) * 255f), 0, 255);
                    int g8 = Math.clamp(Math.round((ny * 0.5f + 0.5f) * 255f), 0, 255);
                    int b8 = Math.clamp(Math.round((nz * 0.5f + 0.5f) * 255f), 0, 255);
                    pixels[idx] = (r8 << 24) | (g8 << 16) | (b8 << 8) | 255;
                    continue;
                }

                if (pbr) {
                    shadePBRFragment(v, o0, o1, o2, pb0, pb1, pb2, ar, ag, ab, aa, mat, z, idx, depth, blend, lane);
                    continue;
                }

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
                    // Two-sided lighting: match Oruto3DShaders normal flip toward camera ray.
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

    /// Evaluates full Cook-Torrance GGX metallic-roughness PBR shading, multi-light attenuation,
    /// PCF shadow sampling, analytical split-sum octahedral IBL, fog, and tone mapping.
    private void shadePBRFragment(float[] v, int o0, int o1, int o2,
                                  float pb0, float pb1, float pb2,
                                  float ar, float ag, float ab, float aa,
                                  Material3D mat, float z, int idx,
                                  GPUDepthState depth, boolean blend, int lane) {
        // Scratch layout: uv[0..1], rgba[2..5], tone[0..2] reused after UV/texture sampling.
        float[] sc = laneScratch[lane];
        float rawU = pb0 * v[o0 + 7] + pb1 * v[o1 + 7] + pb2 * v[o2 + 7];
        float rawV = pb0 * v[o0 + 8] + pb1 * v[o1 + 8] + pb2 * v[o2 + 8];
        transformUV(rawU, rawV, mat, sc);
        float u = sc[0];
        float tv = sc[1];

        @Nullable Texture3D albedoTex = mat.albedoTexture();
        if (albedoTex != null) {
            sampleTextureRGBA(albedoTex, u, tv, albedoTex.srgb(), sc, 2);
            ar *= sc[2];
            ag *= sc[3];
            ab *= sc[4];
            aa *= sc[5];
        }
        float cutoff = mat.alphaMode() == Material3D.AlphaMode.OPAQUE ? 0f : mat.alphaCutoff();
        if (cutoff > 0f && aa < cutoff) {
            return;
        }

        float metallic = mat.metallic();
        float roughness = mat.roughness();
        @Nullable Texture3D mrTex = mat.metallicRoughnessTexture();
        if (mrTex != null) {
            sampleTextureRGBA(mrTex, u, tv, false, sc, 2);
            // glTF 2.0 channel convention: G = roughness, B = metallic.
            roughness *= sc[3];
            metallic *= sc[4];
        }
        metallic = Math.clamp(metallic, 0f, 1f);
        roughness = Math.clamp(roughness, 0.04f, 1f);

        float ao = 1f;
        @Nullable Texture3D occTex = mat.occlusionTexture();
        if (occTex != null) {
            sampleTextureRGBA(occTex, u, tv, false, sc, 2);
            ao = 1f + (sc[2] - 1f) * mat.occlusionStrength();
        }

        Color emLin = mat.emissiveColor().toLinearSRGB();
        float emR = emLin.c0() * mat.emissiveIntensity();
        float emG = emLin.c1() * mat.emissiveIntensity();
        float emB = emLin.c2() * mat.emissiveIntensity();
        @Nullable Texture3D emTex = mat.emissiveTexture();
        if (emTex != null) {
            sampleTextureRGBA(emTex, u, tv, emTex.srgb(), sc, 2);
            emR *= sc[2];
            emG *= sc[3];
            emB *= sc[4];
        }

        float wx = pb0 * v[o0 + 13] + pb1 * v[o1 + 13] + pb2 * v[o2 + 13];
        float wy = pb0 * v[o0 + 14] + pb1 * v[o1 + 14] + pb2 * v[o2 + 14];
        float wz = pb0 * v[o0 + 15] + pb1 * v[o1 + 15] + pb2 * v[o2 + 15];

        float toCamX = draws.cameraPosition.x() - wx;
        float toCamY = draws.cameraPosition.y() - wy;
        float toCamZ = draws.cameraPosition.z() - wz;
        float viewDist = (float) Math.sqrt(toCamX * toCamX + toCamY * toCamY + toCamZ * toCamZ);
        float vx, vy, vz;
        if (viewDist > 1e-5f && Float.isFinite(viewDist)) {
            float invD = 1f / viewDist;
            vx = toCamX * invD;
            vy = toCamY * invD;
            vz = toCamZ * invD;
        } else {
            vx = draws.view.x();
            vy = draws.view.y();
            vz = draws.view.z();
            viewDist = 0f;
        }

        float nx = pb0 * v[o0 + 4] + pb1 * v[o1 + 4] + pb2 * v[o2 + 4];
        float ny = pb0 * v[o0 + 5] + pb1 * v[o1 + 5] + pb2 * v[o2 + 5];
        float nz = pb0 * v[o0 + 6] + pb1 * v[o1 + 6] + pb2 * v[o2 + 6];
        float nLenSq = nx * nx + ny * ny + nz * nz;
        if (nLenSq < 1e-12f || !Float.isFinite(nLenSq)) {
            nx = 0f;
            ny = 0f;
            nz = 1f;
        } else {
            float invN = 1f / (float) Math.sqrt(nLenSq);
            nx *= invN;
            ny *= invN;
            nz *= invN;
        }

        // Two-sided normal flip toward the camera ray before tangent-space perturbation.
        if (nx * vx + ny * vy + nz * vz < 0f) {
            nx = -nx;
            ny = -ny;
            nz = -nz;
        }

        @Nullable Texture3D normalTex = mat.normalTexture();
        if (normalTex != null) {
            sampleTextureRGBA(normalTex, u, tv, false, sc, 2);
            float ns = mat.normalScale();
            float tsx = (sc[2] * 2f - 1f) * ns;
            float tsy = (sc[3] * 2f - 1f) * ns;
            float tsz = sc[4] * 2f - 1f;

            float tx = pb0 * v[o0 + 16] + pb1 * v[o1 + 16] + pb2 * v[o2 + 16];
            float ty = pb0 * v[o0 + 17] + pb1 * v[o1 + 17] + pb2 * v[o2 + 17];
            float tz = pb0 * v[o0 + 18] + pb1 * v[o1 + 18] + pb2 * v[o2 + 18];
            float hand = pb0 * v[o0 + 19] + pb1 * v[o1 + 19] + pb2 * v[o2 + 19] < 0f ? -1f : 1f;

            // Gram-Schmidt orthogonalize interpolated tangent against world normal.
            float ndott = nx * tx + ny * ty + nz * tz;
            tx -= nx * ndott;
            ty -= ny * ndott;
            tz -= nz * ndott;
            float tLenSq = tx * tx + ty * ty + tz * tz;
            if (tLenSq > 1e-10f && Float.isFinite(tLenSq)) {
                float invT = 1f / (float) Math.sqrt(tLenSq);
                tx *= invT;
                ty *= invT;
                tz *= invT;
                float bx = (ny * tz - nz * ty) * hand;
                float by = (nz * tx - nx * tz) * hand;
                float bz = (nx * ty - ny * tx) * hand;
                float pnx = tx * tsx + bx * tsy + nx * tsz;
                float pny = ty * tsx + by * tsy + ny * tsz;
                float pnz = tz * tsx + bz * tsy + nz * tsz;
                float pLenSq = pnx * pnx + pny * pny + pnz * pnz;
                if (pLenSq > 1e-12f && Float.isFinite(pLenSq)) {
                    float invP = 1f / (float) Math.sqrt(pLenSq);
                    nx = pnx * invP;
                    ny = pny * invP;
                    nz = pnz * invP;
                }
            }
        }

        float nDotV = Math.max(nx * vx + ny * vy + nz * vz, 1e-4f);
        float alpha = roughness * roughness;
        float a2 = alpha * alpha;
        float dF0 = mat.dielectricF0();
        float f0R = dF0 + (ar - dF0) * metallic;
        float f0G = dF0 + (ag - dF0) * metallic;
        float f0B = dF0 + (ab - dF0) * metallic;
        float oneMinusMetal = 1f - metallic;

        float outR = emR;
        float outG = emG;
        float outB = emB;

        // Evaluate up to 4 active punctual lights.
        for (int i = 0; i < draws.lightCount; i++) {
            int o = i * 3;
            int kind = draws.lightKinds[i];
            float lx, ly, lz, att = 1f;
            if (kind == SoftwareDrawList.LIGHT_DIRECTIONAL) {
                lx = draws.lightPosOrDir[o];
                ly = draws.lightPosOrDir[o + 1];
                lz = draws.lightPosOrDir[o + 2];
            } else {
                float dx = draws.lightPosOrDir[o] - wx;
                float dy = draws.lightPosOrDir[o + 1] - wy;
                float dz = draws.lightPosOrDir[o + 2] - wz;
                float distSq = dx * dx + dy * dy + dz * dz;
                float dist = (float) Math.sqrt(distSq);
                float range = draws.lightParams[o];
                if (!(dist > 1e-5f) || dist >= range) continue;
                float invDist = 1f / dist;
                lx = dx * invDist;
                ly = dy * invDist;
                lz = dz * invDist;
                att = Light3D.windowedAttenuation(dist, range);
                if (kind == SoftwareDrawList.LIGHT_SPOT) {
                    // Vector from light toward fragment is (-L).
                    float cosTheta = -(lx * draws.lightSpotDir[o]
                            + ly * draws.lightSpotDir[o + 1]
                            + lz * draws.lightSpotDir[o + 2]);
                    float cosInner = draws.lightParams[o + 1];
                    float cosOuter = draws.lightParams[o + 2];
                    if (cosTheta <= cosOuter) continue;
                    if (cosTheta < cosInner) {
                        float t = Math.clamp((cosTheta - cosOuter) / Math.max(1e-4f, cosInner - cosOuter), 0f, 1f);
                        att *= t * t * (3f - 2f * t);
                    }
                }
                if (att <= 0f) continue;
            }

            float nDotL = nx * lx + ny * ly + nz * lz;
            if (nDotL <= 0f) continue;

            if (shadowActive && i == draws.shadowLightIndex) {
                att *= sampleShadowPCF(wx, wy, wz, nx, ny, nz, nDotL);
                if (att <= 0f) continue;
            }

            float hx = vx + lx;
            float hy = vy + ly;
            float hz = vz + lz;
            float hLenSq = hx * hx + hy * hy + hz * hz;
            if (hLenSq > 1e-12f) {
                float invH = 1f / (float) Math.sqrt(hLenSq);
                hx *= invH;
                hy *= invH;
                hz *= invH;
            }
            float nDotH = Math.max(0f, nx * hx + ny * hy + nz * hz);
            float vDotH = Math.max(0f, vx * hx + vy * hy + vz * hz);

            float denom = nDotH * nDotH * (a2 - 1f) + 1f;
            float ndf = a2 / ((float) Math.PI * denom * denom + 1e-7f);
            float ggxV = nDotL * (nDotV * (1f - alpha) + alpha);
            float ggxL = nDotV * (nDotL * (1f - alpha) + alpha);
            float vis = 0.5f / (ggxV + ggxL + 1e-5f);
            float specTerm = ndf * vis;

            float omv = 1f - vDotH;
            float omv2 = omv * omv;
            float fresnelPow = omv2 * omv2 * omv;
            float fR = f0R + (1f - f0R) * fresnelPow;
            float fG = f0G + (1f - f0G) * fresnelPow;
            float fB = f0B + (1f - f0B) * fresnelPow;

            float radR = draws.lightColor[o] * att * nDotL;
            float radG = draws.lightColor[o + 1] * att * nDotL;
            float radB = draws.lightColor[o + 2] * att * nDotL;

            float diffR = (1f - fR) * oneMinusMetal * ar * INV_PI;
            float diffG = (1f - fG) * oneMinusMetal * ag * INV_PI;
            float diffB = (1f - fB) * oneMinusMetal * ab * INV_PI;

            outR += (diffR + fR * specTerm) * radR;
            outG += (diffG + fG * specTerm) * radG;
            outB += (diffB + fB * specTerm) * radB;
        }

        // Hemisphere ambient fill (energy-conserving diffuse).
        if (draws.ambient > 0f) {
            float hemiT = Math.clamp(ny * 0.5f + 0.5f, 0f, 1f);
            float hr = (draws.ground.c0() + (draws.sky.c0() - draws.ground.c0()) * hemiT) * draws.ambient;
            float hg = (draws.ground.c1() + (draws.sky.c1() - draws.ground.c1()) * hemiT) * draws.ambient;
            float hb = (draws.ground.c2() + (draws.sky.c2() - draws.ground.c2()) * hemiT) * draws.ambient;
            outR += oneMinusMetal * ar * hr * ao;
            outG += oneMinusMetal * ag * hg * ao;
            outB += oneMinusMetal * ab * hb * ao;
        }

        // Analytical split-sum octahedral IBL.
        @Nullable Environment3D env = draws.environment;
        if (env != null && env.intensity() > 0f) {
            float[] octTmp = laneOctUv[lane];
            float[] iblRgb = laneIblRgb[lane];
            env.sampleDiffuseIrradianceInto(nx, ny, nz, iblRgb, octTmp);
            float irrR = iblRgb[0], irrG = iblRgb[1], irrB = iblRgb[2];

            float rdx = 2f * nDotV * nx - vx;
            float rdy = 2f * nDotV * ny - vy;
            float rdz = 2f * nDotV * nz - vz;
            env.sampleSpecularPrefilteredInto(rdx, rdy, rdz, roughness, iblRgb, octTmp);
            float prefR = iblRgb[0], prefG = iblRgb[1], prefB = iblRgb[2];

            // Lazarov/Karis analytical environment BRDF approximation.
            float rr = -roughness + 1f;
            float rg = -0.0275f * roughness + 0.0425f;
            float rb = -0.572f * roughness + 1.04f;
            float ra = 0.022f * roughness - 0.04f;
            float a004 = Math.min(rr * rr, (float) Math.pow(2.0, -9.28 * nDotV)) * rr + rg;
            float abX = Math.max(0f, -1.04f * a004 + rb);
            float abY = Math.max(0f, 1.04f * a004 + ra);

            float omv = 1f - nDotV;
            float omv2 = omv * omv;
            float fPow = omv2 * omv2 * omv;
            float maxR = Math.max(1f - roughness, f0R);
            float maxG = Math.max(1f - roughness, f0G);
            float maxB = Math.max(1f - roughness, f0B);
            float fIblR = f0R + (maxR - f0R) * fPow;
            float fIblG = f0G + (maxG - f0G) * fPow;
            float fIblB = f0B + (maxB - f0B) * fPow;

            float diffIblR = (1f - fIblR) * oneMinusMetal * ar * irrR;
            float diffIblG = (1f - fIblG) * oneMinusMetal * ag * irrG;
            float diffIblB = (1f - fIblB) * oneMinusMetal * ab * irrB;

            float specIblR = prefR * (f0R * abX + abY);
            float specIblG = prefG * (f0G * abX + abY);
            float specIblB = prefB * (f0B * abX + abY);

            outR += (diffIblR + specIblR) * ao;
            outG += (diffIblG + specIblG) * ao;
            outB += (diffIblB + specIblB) * ao;
        }

        // Apply linear distance fog prior to tone mapping.
        float fogWeight = draws.fog.factor(viewDist);
        if (fogWeight > 0f) {
            outR += (draws.fogR - outR) * fogWeight;
            outG += (draws.fogG - outG) * fogWeight;
            outB += (draws.fogB - outB) * fogWeight;
        }

        // Apply tone mapping operator before premultiplied linear-to-sRGB output.
        draws.toneMapping.applyInto(outR, outG, outB, sc);
        if (depth.writeEnabled()) zBuffer[idx] = z;
        writePixel(idx, sc[0] * aa, sc[1] * aa, sc[2] * aa, aa, blend);
    }

    /// Evaluates a 3x3 (9-tap) PCF shadow visibility factor in {@code [0, 1]} with normal-offset and slope-scaled bias.
    private float sampleShadowPCF(float wx, float wy, float wz,
                                  float nx, float ny, float nz, float nDotL) {
        float px = wx + nx * shadowNormalBias;
        float py = wy + ny * shadowNormalBias;
        float pz = wz + nz * shadowNormalBias;

        Mat4 svp = shadowVP;
        float cx = svp.m00 * px + svp.m01 * py + svp.m02 * pz + svp.m03;
        float cy = svp.m10 * px + svp.m11 * py + svp.m12 * pz + svp.m13;
        float cz = svp.m20 * px + svp.m21 * py + svp.m22 * pz + svp.m23;
        float cw = svp.m30 * px + svp.m31 * py + svp.m32 * pz + svp.m33;
        if (cw <= 1e-5f) return 1f;

        float iw = 1f / cw;
        float su = cx * iw * 0.5f + 0.5f;
        float sv = 0.5f - cy * iw * 0.5f;
        float depthRef = cz * iw;
        if (su < 0f || su > 1f || sv < 0f || sv > 1f || depthRef < 0f || depthRef > 1f) {
            return 1f;
        }

        float slopeBias = Math.max(0.0015f, 0.006f * (1f - Math.max(0f, nDotL)));
        float biasedDepth = depthRef - slopeBias;
        int cxTex = Math.round(su * SHADOW_MAP_SIZE - 0.5f);
        int cyTex = Math.round(sv * SHADOW_MAP_SIZE - 0.5f);
        float lit = 0f;
        int maxIdx = SHADOW_MAP_SIZE - 1;
        for (int dy = -1; dy <= 1; dy++) {
            int ty = Math.clamp(cyTex + dy, 0, maxIdx);
            int row = ty * SHADOW_MAP_SIZE;
            for (int dx = -1; dx <= 1; dx++) {
                int tx = Math.clamp(cxTex + dx, 0, maxIdx);
                if (biasedDepth <= shadowDepth[row + tx]) {
                    lit += 1f;
                }
            }
        }
        return lit * (1f / 9f);
    }

    /// Applies {@code KHR_texture_transform} (scale, rotation, offset) writing transformed UV into {@code out[0..1]}.
    private static void transformUV(float u, float v, Material3D mat, float[] out) {
        float su = u * mat.uvScaleX();
        float sv = v * mat.uvScaleY();
        float rot = mat.uvRotation();
        if (rot != 0f) {
            float c = (float) Math.cos(rot);
            float s = (float) Math.sin(rot);
            float ru = su * c - sv * s;
            float rv = su * s + sv * c;
            su = ru;
            sv = rv;
        }
        out[0] = su + mat.uvOffsetX();
        out[1] = sv + mat.uvOffsetY();
    }

    /// Samples a {@link Texture3D} into linear or raw normalized RGBA floats at {@code out[off..off+3]},
    /// honoring sampler wrap modes and nearest/linear filtering.
    private static void sampleTextureRGBA(Texture3D tex, float u, float v, boolean decodeSrgb,
                                          float[] out, int off) {
        GPUSamplerDescriptor sd = tex.samplerDescriptor();
        int w = tex.width(), h = tex.height();
        float fu = applyAddressMode(u, sd.addressU());
        float fv = applyAddressMode(v, sd.addressV());

        if (sd.magFilter() == GPUFilterMode.NEAREST) {
            int tx = Math.clamp((int) (fu * w), 0, w - 1);
            int ty = Math.clamp((int) (fv * h), 0, h - 1);
            int p = (ty * w + tx) * 4;
            int rb = tex.sampleByte(p);
            int gb = tex.sampleByte(p + 1);
            int bb = tex.sampleByte(p + 2);
            int ab = tex.sampleByte(p + 3);
            out[off] = decodeSrgb ? Color.srgb8ToLinear(rb) : rb / 255f;
            out[off + 1] = decodeSrgb ? Color.srgb8ToLinear(gb) : gb / 255f;
            out[off + 2] = decodeSrgb ? Color.srgb8ToLinear(bb) : bb / 255f;
            out[off + 3] = ab / 255f;
            return;
        }

        float sx = fu * w - 0.5f;
        float sy = fv * h - 0.5f;
        int ix = (int) Math.floor(sx);
        int iy = (int) Math.floor(sy);
        float tx = sx - ix;
        float ty = sy - iy;
        int x0 = wrapTexel(ix, w, sd.addressU());
        int x1 = wrapTexel(ix + 1, w, sd.addressU());
        int y0 = wrapTexel(iy, h, sd.addressV());
        int y1 = wrapTexel(iy + 1, h, sd.addressV());
        int o00 = (y0 * w + x0) * 4;
        int o10 = (y0 * w + x1) * 4;
        int o01 = (y1 * w + x0) * 4;
        int o11 = (y1 * w + x1) * 4;
        for (int c = 0; c < 4; c++) {
            float c00 = sampleChannelLinear(tex, o00 + c, decodeSrgb && c < 3);
            float c10 = sampleChannelLinear(tex, o10 + c, decodeSrgb && c < 3);
            float c01 = sampleChannelLinear(tex, o01 + c, decodeSrgb && c < 3);
            float c11 = sampleChannelLinear(tex, o11 + c, decodeSrgb && c < 3);
            float top = c00 + (c10 - c00) * tx;
            float bot = c01 + (c11 - c01) * tx;
            out[off + c] = top + (bot - top) * ty;
        }
    }

    /// Reads one byte channel as linear float (applying sRGB decode when requested).
    private static float sampleChannelLinear(Texture3D tex, int byteIndex, boolean decodeSrgb) {
        int b = tex.sampleByte(byteIndex);
        return decodeSrgb ? Color.srgb8ToLinear(b) : b / 255f;
    }

    /// Reduces a UV coordinate into {@code [0, 1]} according to {@code mode}.
    private static float applyAddressMode(float coord, GPUAddressMode mode) {
        return switch (mode) {
            case CLAMP_TO_EDGE -> Math.clamp(coord, 0f, 1f);
            case REPEAT -> coord - (float) Math.floor(coord);
            case MIRRORED_REPEAT -> {
                double f = Math.floor(coord);
                float frac = (float) (coord - f);
                yield (((long) f) & 1L) != 0L ? 1f - frac : frac;
            }
        };
    }

    /// Wraps a texel index inside {@code [0, size - 1]} according to {@code mode}.
    private static int wrapTexel(int idx, int size, GPUAddressMode mode) {
        return switch (mode) {
            case CLAMP_TO_EDGE -> Math.clamp(idx, 0, size - 1);
            case REPEAT -> Math.floorMod(idx, size);
            case MIRRORED_REPEAT -> {
                int period = size * 2;
                int m = Math.floorMod(idx, period);
                yield m < size ? m : period - 1 - m;
            }
        };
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
    private static boolean passesDepth(float z, float dst, GPUCompareOp op) {
        return switch (op) {
            case ALWAYS -> true;
            case LESS -> z < dst;
            case LESS_EQUAL -> z <= dst;
            case GREATER -> z > dst;
            case GREATER_EQUAL -> z >= dst;
        };
    }

    /// Samples an RGBA8 texture with repeat/clamp wrapping matching default nearest or linear filtering.
    private static int sampleTexture(Texture3D tex, float u, float v) {
        int w = tex.width(), h = tex.height();
        float fu = u - (float) Math.floor(u);
        float fv = v - (float) Math.floor(v);
        if (tex.filterMode() == GPUFilterMode.NEAREST) {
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
        // The fractional UVs have already reduced each coordinate to one texture period.
        int ix = (int) Math.floor(sx), iy = (int) Math.floor(sy);
        int x0 = ix < 0 ? w + ix : ix >= w ? ix - w : ix;
        int y0 = iy < 0 ? h + iy : iy >= h ? iy - h : iy;
        int x1 = x0 + 1 == w ? 0 : x0 + 1;
        int y1 = y0 + 1 == h ? 0 : y0 + 1;
        float tx = sx - ix, ty = sy - iy;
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
    private static int bilerpByte(Texture3D tex, int o00, int o10, int o01, int o11, int ch, float tx, float ty) {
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
                pr += Color.premultipliedSRGB8ToLinear(dst >>> 24, alpha) * remaining;
                pg += Color.premultipliedSRGB8ToLinear(dst >>> 16 & 255, alpha) * remaining;
                pb += Color.premultipliedSRGB8ToLinear(dst >>> 8 & 255, alpha) * remaining;
                a += remaining;
            }
        }
        if (a >= 1) {
            pixels[idx] = (Color.linearToSRGB8(pr) << 24) | (Color.linearToSRGB8(pg) << 16)
                    | (Color.linearToSRGB8(pb) << 8) | 255;
        } else if (a > 0) {
            pixels[idx] = (Color.linearToPremultipliedSRGB8(pr / a, a) << 24)
                    | (Color.linearToPremultipliedSRGB8(pg / a, a) << 16)
                    | (Color.linearToPremultipliedSRGB8(pb / a, a) << 8) | Math.round(a * 255);
        } else {
            pixels[idx] = 0;
        }
    }
}
