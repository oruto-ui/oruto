package org.glavo.oruto.scene3d;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.math.AABB;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.spi.gpu.GPUDepthState;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reusable visibility and shading data for one immutable scene and viewport aspect.
///
/// Flattens both legacy {@link Scene3D#nodes()} and hierarchical {@link Scene3D#root()} via {@link Scene3DFlattener}.
/// Opaque {@link InstancedMeshNode3D} entries remain batched as one draw slot; translucent instanced entries are
/// expanded per visible instance so they depth-sort accurately against all other translucent draws.
@NotNullByDefault
final class SoftwareDrawList {
    /// The renderer does not own the meshes, textures or user data of a previous frame.
    private @Nullable WeakReference<Scene3D> prepared;
    /// Camera projection aspect used by the cached matrices.
    private float preparedAspect;
    /// Only immutable camera and lighting values survive a scene change.
    private @Nullable Camera3D preparedCamera;
    /// Light rig for the cached shading constants.
    private @Nullable LightRig3D preparedLights;
    /// Reusable scene flattener.
    private final Scene3DFlattener flattener = new Scene3DFlattener();
    /// Combined projection and view for the cached camera and aspect.
    Mat4 viewProjection = Mat4.IDENTITY;
    /// World-space camera eye position matching {@link #viewProjection}.
    Vec3 cameraPosition = Vec3.UNIT_Z;
    /// Changes when a new immutable scene or camera projection is prepared.
    long revision;
    /// Number of visible ordered draw slots.
    int count;
    /// Packed premultiplied sRGB clear color.
    int clear;
    /// Frame-invariant linear lighting colors.
    Color sky = Color.BLACK, ground = Color.BLACK;
    /// Linear key irradiance and ambient intensity for all fragments.
    float keyR, keyG, keyB, ambient;
    /// Directions used by two-sided shading and specular lighting.
    Vec3 view = Vec3.UNIT_Z, half = Vec3.UNIT_Z, light = Vec3.UNIT_Z;
    /// Light kind constant for {@link DirectionalLight3D}.
    static final int LIGHT_DIRECTIONAL = 0;
    /// Light kind constant for {@link PointLight3D}.
    static final int LIGHT_POINT = 1;
    /// Light kind constant for {@link SpotLight3D}.
    static final int LIGHT_SPOT = 2;
    /// Number of active punctual lights (0..{@link LightRig3D#MAX_PUNCTUAL_LIGHTS}).
    int lightCount;
    /// Packed light kind array aligned with punctual lights.
    final int[] lightKinds = new int[LightRig3D.MAX_PUNCTUAL_LIGHTS];
    /// Packed light direction (toward light) for directional or world position for point/spot.
    final float[] lightPosOrDir = new float[LightRig3D.MAX_PUNCTUAL_LIGHTS * 3];
    /// Packed spot light emission direction (rays travel along this unit vector).
    final float[] lightSpotDir = new float[LightRig3D.MAX_PUNCTUAL_LIGHTS * 3];
    /// Packed linear RGB radiance multiplied by intensity.
    final float[] lightColor = new float[LightRig3D.MAX_PUNCTUAL_LIGHTS * 3];
    /// Packed attenuation parameters: {@code [range, cosInner, cosOuter]} per light.
    final float[] lightParams = new float[LightRig3D.MAX_PUNCTUAL_LIGHTS * 3];
    /// Index of the shadow-casting directional light in the punctual array, or {@code -1} when none.
    int shadowLightIndex = -1;
    /// Normalized direction toward the active shadow-casting directional light.
    Vec3 shadowLightDir = Vec3.UNIT_Y;
    /// Active optional prefiltered IBL environment.
    @Nullable Environment3D environment;
    /// Active distance fog configuration.
    Fog3D fog = Fog3D.NONE;
    /// Pre-converted linear fog RGB components.
    float fogR, fogG, fogB;
    /// Active tone-mapping operator.
    ToneMapping3D toneMapping = ToneMapping3D.NONE;

    /// Per-slot mesh geometry.
    @Nullable Mesh3D[] meshes = new Mesh3D[16];
    /// Per-slot material.
    @Nullable Material3D[] materials = new Material3D[16];
    /// Per-slot world transform.
    @Nullable Mat4[] models = new Mat4[16];
    /// Per-slot optional instance buffer (set only for opaque batched {@link InstancedMeshNode3D} draws).
    @Nullable InstanceBuffer3D[] instanceBuffers = new InstanceBuffer3D[16];
    /// Linear tint color indexed by draw slot.
    @Nullable Color[] tints = new Color[16];
    /// Opaque indices at the front and depth-sorted translucent indices at the back.
    long[] order = new long[16];
    /// Row-major clip transforms with 16 coefficients per draw slot.
    float[] transforms = new float[16 * 16];
    /// Conservative normalized depth intervals for reorderable opaque slots.
    private float[] near = new float[16], far = new float[16];

    /// Ensures all parallel slot arrays hold at least {@code required} elements.
    private void ensureCapacity(int required) {
        if (order.length >= required) return;
        int next = Math.max(order.length * 2, required);
        meshes = Arrays.copyOf(meshes, next);
        materials = Arrays.copyOf(materials, next);
        models = Arrays.copyOf(models, next);
        instanceBuffers = Arrays.copyOf(instanceBuffers, next);
        tints = Arrays.copyOf(tints, next);
        order = Arrays.copyOf(order, next);
        transforms = Arrays.copyOf(transforms, Math.multiplyExact(next, 16));
        near = Arrays.copyOf(near, next);
        far = Arrays.copyOf(far, next);
    }

    /// Rebuilds only when the scene snapshot or projection changes.
    void prepare(Scene3D scene, float aspect) {
        if (prepared != null && prepared.refersTo(scene) && preparedAspect == aspect) return;
        prepared = null;
        revision++;
        clear = scene.backgroundColor().toPremultipliedRGBA8();
        Camera3D camera = scene.camera();
        boolean sameCamera = camera == preparedCamera;
        Mat4 vp = sameCamera && preparedAspect == aspect ? viewProjection : camera.viewProjectionMatrix(aspect);
        Vec3 camPos = camera.position();

        int flatCount = flattener.flatten(scene, vp);
        // Count total slots needed (expanding only translucent instanced nodes for accurate blending order).
        int totalSlots = 0;
        for (int i = 0; i < flatCount; i++) {
            Scene3DFlattener.FlattenedDraw d = flattener.drawAt(i);
            @Nullable InstanceBuffer3D inst = d.instances();
            if (inst != null && d.material().transparent()) {
                totalSlots += inst.instanceCount();
            } else {
                totalSlots++;
            }
        }
        ensureCapacity(totalSlots);

        int slot = 0;
        int opaque = 0;
        int translucent = totalSlots;
        for (int i = 0; i < flatCount; i++) {
            Scene3DFlattener.FlattenedDraw d = flattener.drawAt(i);
            Mesh3D mesh = d.mesh();
            Material3D mat = d.material();
            Mat4 baseWorld = d.worldTransform();
            Color matLin = mat.baseColor().toLinearSRGB();
            @Nullable InstanceBuffer3D inst = d.instances();

            if (inst != null && mat.transparent()) {
                int instCount = inst.instanceCount();
                AABB meshBounds = mesh.bounds();
                for (int k = 0; k < instCount; k++) {
                    Mat4 instWorld = baseWorld.multiply(inst.matrixAt(k));
                    transform(slot, vp, instWorld);
                    if (outside(meshBounds, slot)) continue;
                    Color tint = inst.hasColors()
                            ? Color.linearSRGB(
                                    matLin.c0() * inst.colorFloat(k, 0),
                                    matLin.c1() * inst.colorFloat(k, 1),
                                    matLin.c2() * inst.colorFloat(k, 2),
                                    matLin.alpha() * inst.colorFloat(k, 3))
                            : matLin;
                    meshes[slot] = mesh;
                    materials[slot] = mat;
                    models[slot] = instWorld;
                    instanceBuffers[slot] = null;
                    tints[slot] = tint;
                    float distance = distanceSquared(instWorld, meshBounds, camPos);
                    order[--translucent] = ((long) ~Float.floatToIntBits(distance) << 32) | slot;
                    slot++;
                }
            } else {
                AABB cullBounds = d.localBounds();
                transform(slot, vp, baseWorld);
                if (outside(cullBounds, slot)) continue;
                meshes[slot] = mesh;
                materials[slot] = mat;
                models[slot] = baseWorld;
                instanceBuffers[slot] = inst;
                tints[slot] = matLin;
                if (mat.transparent()) {
                    float distance = distanceSquared(baseWorld, cullBounds, camPos);
                    // Nonnegative float bits sort by distance. The slot index breaks ties stably.
                    order[--translucent] = ((long) ~Float.floatToIntBits(distance) << 32) | slot;
                } else {
                    int at = opaque;
                    if (inst == null && GPUDepthState.READ_WRITE_LESS.equals(mat.depthState())) {
                        // A bounded insertion window avoids quadratic sorting on large node lists.
                        int start = Math.max(0, opaque - 64);
                        while (at > start && far[slot] + 1e-5f < near[(int) order[at - 1]]) {
                            order[at] = order[at - 1];
                            at--;
                        }
                    } else {
                        // Disabled testing, overlays, custom comparisons, and batched instanced nodes are barriers.
                        near[slot] = Float.NEGATIVE_INFINITY;
                    }
                    order[at] = slot;
                    opaque++;
                }
                slot++;
            }
        }

        int translucentCount = totalSlots - translucent;
        Arrays.sort(order, translucent, totalSlots);
        System.arraycopy(order, translucent, order, opaque, translucentCount);
        count = opaque + translucentCount;

        LightRig3D effectiveLights = scene.root() != null
                ? scene.lights().withSceneLights(scene.root())
                : scene.lights();
        if (!sameCamera || !Objects.equals(preparedLights, effectiveLights)) {
            prepareLighting(camera, effectiveLights);
        }
        viewProjection = vp;
        cameraPosition = camPos;
        preparedCamera = camera;
        preparedAspect = aspect;
        prepared = new WeakReference<>(scene);
        flattener.clear();
    }

    /// Releases references to the previous frame's assets while retaining array capacity.
    void releaseSlotReferences(int previousCount) {
        Arrays.fill(meshes, 0, Math.min(previousCount, meshes.length), null);
        Arrays.fill(materials, 0, Math.min(previousCount, materials.length), null);
        Arrays.fill(models, 0, Math.min(previousCount, models.length), null);
        Arrays.fill(instanceBuffers, 0, Math.min(previousCount, instanceBuffers.length), null);
    }

    /// The lighting half vector depends on the view direction, independently of viewport aspect.
    private void prepareLighting(Camera3D camera, LightRig3D lights) {
        Color key = lights.keyColor().toLinearSRGB();
        keyR = key.c0() * lights.keyIntensity();
        keyG = key.c1() * lights.keyIntensity();
        keyB = key.c2() * lights.keyIntensity();
        ambient = lights.ambientIntensity();
        sky = lights.ambientSky().toLinearSRGB();
        ground = lights.ambientGround().toLinearSRGB();
        light = lights.keyDirection();
        Vec3 vdRaw = camera.position().sub(camera.target()).normalized();
        view = vdRaw.lengthSquared() < 0.5f ? Vec3.UNIT_Z : vdRaw;
        half = light.add(view).normalized();

        environment = lights.environment();
        fog = lights.fog();
        Color fogLin = fog.color().toLinearSRGB();
        fogR = fogLin.c0();
        fogG = fogLin.c1();
        fogB = fogLin.c2();
        toneMapping = lights.toneMapping();

        var punctual = lights.punctualLights();
        lightCount = Math.min(punctual.size(), LightRig3D.MAX_PUNCTUAL_LIGHTS);
        shadowLightIndex = -1;
        shadowLightDir = Vec3.UNIT_Y;
        for (int i = 0; i < lightCount; i++) {
            int o = i * 3;
            Light3D entry = punctual.get(i);
            switch (entry) {
                case DirectionalLight3D d -> {
                    Color lin = d.color().toLinearSRGB();
                    lightKinds[i] = LIGHT_DIRECTIONAL;
                    lightPosOrDir[o] = d.direction().x();
                    lightPosOrDir[o + 1] = d.direction().y();
                    lightPosOrDir[o + 2] = d.direction().z();
                    lightColor[o] = lin.c0() * d.intensity();
                    lightColor[o + 1] = lin.c1() * d.intensity();
                    lightColor[o + 2] = lin.c2() * d.intensity();
                    lightParams[o] = 0f;
                    lightParams[o + 1] = 0f;
                    lightParams[o + 2] = 0f;
                    if (d.castShadow() && d.intensity() > 0f && shadowLightIndex < 0) {
                        shadowLightIndex = i;
                        shadowLightDir = d.direction();
                    }
                }
                case PointLight3D p -> {
                    Color lin = p.color().toLinearSRGB();
                    lightKinds[i] = LIGHT_POINT;
                    lightPosOrDir[o] = p.position().x();
                    lightPosOrDir[o + 1] = p.position().y();
                    lightPosOrDir[o + 2] = p.position().z();
                    lightColor[o] = lin.c0() * p.intensity();
                    lightColor[o + 1] = lin.c1() * p.intensity();
                    lightColor[o + 2] = lin.c2() * p.intensity();
                    lightParams[o] = p.range();
                    lightParams[o + 1] = 0f;
                    lightParams[o + 2] = 0f;
                }
                case SpotLight3D s -> {
                    Color lin = s.color().toLinearSRGB();
                    lightKinds[i] = LIGHT_SPOT;
                    lightPosOrDir[o] = s.position().x();
                    lightPosOrDir[o + 1] = s.position().y();
                    lightPosOrDir[o + 2] = s.position().z();
                    lightSpotDir[o] = s.direction().x();
                    lightSpotDir[o + 1] = s.direction().y();
                    lightSpotDir[o + 2] = s.direction().z();
                    lightColor[o] = lin.c0() * s.intensity();
                    lightColor[o + 1] = lin.c1() * s.intensity();
                    lightColor[o + 2] = lin.c2() * s.intensity();
                    lightParams[o] = s.range();
                    lightParams[o + 1] = (float) Math.cos(s.innerConeRadians());
                    lightParams[o + 2] = (float) Math.cos(s.outerConeRadians());
                }
                case HemisphereLight3D ignored -> throw new IllegalStateException("Unexpected hemisphere in punctual list");
            }
        }
        preparedLights = lights;
    }

    /// Combines the current camera and model directly into the draw list.
    private void transform(int i, Mat4 vp, Mat4 model) {
        int p = 16 * i;
        productRow(p, vp.m00, vp.m01, vp.m02, vp.m03, model);
        productRow(p + 4, vp.m10, vp.m11, vp.m12, vp.m13, model);
        productRow(p + 8, vp.m20, vp.m21, vp.m22, vp.m23, model);
        productRow(p + 12, vp.m30, vp.m31, vp.m32, vp.m33, model);
    }

    /// Writes one matrix product row in the same order as [Mat4#multiply].
    private void productRow(int p, float a, float b, float c, float d, Mat4 model) {
        transforms[p] = a * model.m00 + b * model.m10 + c * model.m20 + d * model.m30;
        transforms[p + 1] = a * model.m01 + b * model.m11 + c * model.m21 + d * model.m31;
        transforms[p + 2] = a * model.m02 + b * model.m12 + c * model.m22 + d * model.m32;
        transforms[p + 3] = a * model.m03 + b * model.m13 + c * model.m23 + d * model.m33;
    }

    /// Bounds one row of a stored clip transform.
    private float bound(AABB box, int p, boolean high) {
        return bound(box, transforms[p], transforms[p + 1], transforms[p + 2], transforms[p + 3], high);
    }

    /// Bounds a clip-space coordinate over an axis-aligned mesh box.
    private static float bound(AABB box, float a, float b, float c, float d, boolean high) {
        Vec3 lo = box.min(), hi = box.max();
        return a * ((a >= 0) == high ? hi.x() : lo.x())
                + b * ((b >= 0) == high ? hi.y() : lo.y())
                + c * ((c >= 0) == high ? hi.z() : lo.z()) + d;
    }

    /// Matches world-box center sorting without constructing intermediate boxes for affine transforms.
    static float distanceSquared(Node3D node, Vec3 eye) {
        return distanceSquared(node.transform(), node.mesh().bounds(), eye);
    }

    /// Matches world-box center sorting for arbitrary transform + local bounding box pairs.
    static float distanceSquared(Mat4 m, AABB b, Vec3 eye) {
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
        return b.transformed(m).center().sub(eye).lengthSquared();
    }

    /// Rejects a local-space box wholly outside the canonical clip volume without allocating.
    static boolean isOutsideFrustum(Mat4 vp, Mat4 model, AABB box) {
        if (box.isEmpty()) return false;
        float w0 = vp.m30 * model.m00 + vp.m31 * model.m10 + vp.m32 * model.m20 + vp.m33 * model.m30;
        float w1 = vp.m30 * model.m01 + vp.m31 * model.m11 + vp.m32 * model.m21 + vp.m33 * model.m31;
        float w2 = vp.m30 * model.m02 + vp.m31 * model.m12 + vp.m32 * model.m22 + vp.m33 * model.m32;
        float w3 = vp.m30 * model.m03 + vp.m31 * model.m13 + vp.m32 * model.m23 + vp.m33 * model.m33;
        float maxW = bound(box, w0, w1, w2, w3, true);
        if (maxW <= 1e-5f) return true;
        float limit = maxW + 8 * Math.ulp(maxW);
        float z0 = vp.m20 * model.m00 + vp.m21 * model.m10 + vp.m22 * model.m20 + vp.m23 * model.m30;
        float z1 = vp.m20 * model.m01 + vp.m21 * model.m11 + vp.m22 * model.m21 + vp.m23 * model.m31;
        float z2 = vp.m20 * model.m02 + vp.m21 * model.m12 + vp.m22 * model.m22 + vp.m23 * model.m32;
        float z3 = vp.m20 * model.m03 + vp.m21 * model.m13 + vp.m22 * model.m23 + vp.m23 * model.m33;
        if (bound(box, z0, z1, z2, z3, true) < 0 || bound(box, z0, z1, z2, z3, false) > limit) return true;
        float x0 = vp.m00 * model.m00 + vp.m01 * model.m10 + vp.m02 * model.m20 + vp.m03 * model.m30;
        float x1 = vp.m00 * model.m01 + vp.m01 * model.m11 + vp.m02 * model.m21 + vp.m03 * model.m31;
        float x2 = vp.m00 * model.m02 + vp.m01 * model.m12 + vp.m02 * model.m22 + vp.m03 * model.m32;
        float x3 = vp.m00 * model.m03 + vp.m01 * model.m13 + vp.m02 * model.m23 + vp.m03 * model.m33;
        if (bound(box, x0, x1, x2, x3, true) < -limit || bound(box, x0, x1, x2, x3, false) > limit) return true;
        float y0 = vp.m10 * model.m00 + vp.m11 * model.m10 + vp.m12 * model.m20 + vp.m13 * model.m30;
        float y1 = vp.m10 * model.m01 + vp.m11 * model.m11 + vp.m12 * model.m21 + vp.m13 * model.m31;
        float y2 = vp.m10 * model.m02 + vp.m11 * model.m12 + vp.m12 * model.m22 + vp.m13 * model.m32;
        float y3 = vp.m10 * model.m03 + vp.m11 * model.m13 + vp.m12 * model.m23 + vp.m13 * model.m33;
        return bound(box, y0, y1, y2, y3, true) < -limit || bound(box, y0, y1, y2, y3, false) > limit;
    }

    /// Rejects boxes wholly outside the canonical clip volume, including nodes behind the eye.
    private boolean outside(AABB box, int i) {
        int p = 16 * i;
        float w = bound(box, p + 12, true);
        if (w <= 1e-5f) return true;
        // Leave contacts and rounding-sensitive cases to per-primitive clipping.
        float limit = w + 8 * Math.ulp(w);
        float maxZ = bound(box, p + 8, true);
        float minZ = bound(box, p + 8, false);
        if (maxZ < 0 || minZ > limit
                || bound(box, p, true) < -limit
                || bound(box, p, false) > limit
                || bound(box, p + 4, true) < -limit
                || bound(box, p + 4, false) > limit) return true;
        float minW = bound(box, p + 12, false);
        near[i] = minZ <= 0 ? 0 : minZ / w;
        far[i] = minW <= 1e-5f ? 1 : Math.min(1, maxZ / minW);
        if (minW > 1e-5f && minW < w) refineDepth(box, i, minW, w);
        return false;
    }

    /// Bounds 1 - z / w using the much smaller variation of w - z under perspective.
    private void refineDepth(AABB box, int i, float minW, float maxW) {
        float[] t = transforms;
        int z = 16 * i + 8, w = z + 4;
        float a = t[w] - t[z], b = t[w + 1] - t[z + 1];
        float c = t[w + 2] - t[z + 2], d = t[w + 3] - t[z + 3];
        // Bound cancellation in the two independently rounded clip-space coordinates.
        Vec3 lo = box.min(), hi = box.max();
        float size = (Math.abs(t[z]) + Math.abs(t[w])) * Math.max(Math.abs(lo.x()), Math.abs(hi.x()))
                + (Math.abs(t[z + 1]) + Math.abs(t[w + 1])) * Math.max(Math.abs(lo.y()), Math.abs(hi.y()))
                + (Math.abs(t[z + 2]) + Math.abs(t[w + 2])) * Math.max(Math.abs(lo.z()), Math.abs(hi.z()))
                + Math.abs(t[z + 3]) + Math.abs(t[w + 3]);
        float slack = 16 * Math.ulp(size);
        float low = Math.max(0, bound(box, a, b, c, d, false) - slack);
        float high = Math.max(0, bound(box, a, b, c, d, true) + slack);
        near[i] = Math.max(near[i], 1 - high / minW);
        far[i] = Math.min(far[i], 1 - low / maxW);
    }

    /// Non-null mesh accessor for slot {@code i}.
    Mesh3D meshAt(int i) {
        return Objects.requireNonNull(meshes[i]);
    }

    /// Non-null material accessor for slot {@code i}.
    Material3D materialAt(int i) {
        return Objects.requireNonNull(materials[i]);
    }

    /// Non-null model matrix accessor for slot {@code i}.
    Mat4 modelAt(int i) {
        return Objects.requireNonNull(models[i]);
    }
}
