package org.glavo.oruto.scene3d;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.math.Aabb;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Ray;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3d;
import org.glavo.oruto.spi.gpu.GpuCullMode;
import org.glavo.oruto.spi.gpu.GpuTopology;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable snapshot of a complete 3D scene ready for rendering and ray picking.
@SuppressWarnings("exports")
@NotNullByDefault
public record Scene3d(Camera3d camera, LightRig3d lights, Color backgroundColor,
                      @Unmodifiable List<Node3d> nodes) {
    /// Copies node list immutably and validates non-null members.
    public Scene3d {
        Objects.requireNonNull(camera);
        Objects.requireNonNull(lights);
        Objects.requireNonNull(backgroundColor);
        nodes = List.copyOf(nodes);
    }

    /// Computes the union of world-space bounding boxes across all visible nodes.
    public Aabb worldBounds() {
        Aabb box = Aabb.EMPTY;
        for (int i = 0; i < nodes.size(); i++) {
            Node3d node = nodes.get(i);
            if (node.visible()) {
                box = box.union(node.worldBounds());
            }
        }
        return box;
    }

    /// Casts {@code ray} against all visible pickable triangle nodes and returns the closest hit, or {@code null}.
    public @Nullable PickHit3d pick(Ray ray) {
        Objects.requireNonNull(ray);
        @Nullable PickHit3d best = null;
        float bestDist = Float.POSITIVE_INFINITY;

        for (int n = 0; n < nodes.size(); n++) {
            Node3d node = nodes.get(n);
            if (!node.visible() || !node.pickable()) continue;
            Mesh3d mesh = node.mesh();
            if (mesh.topology() != GpuTopology.TRIANGLES) continue;
            float boxT = ray.intersectAabb(node.worldBounds());
            if (!Float.isFinite(boxT) || boxT > bestDist) continue;

            Mat4 model = node.transform();
            GpuCullMode cull = node.material().cullMode();
            double det3 = model.m00 * ((double) model.m11 * model.m22 - (double) model.m12 * model.m21)
                    - model.m01 * ((double) model.m10 * model.m22 - (double) model.m12 * model.m20)
                    + model.m02 * ((double) model.m10 * model.m21 - (double) model.m11 * model.m20);
            boolean flipWinding = det3 < 0.0;
            boolean cullFace = cull != GpuCullMode.NONE;
            boolean swapForTest = (cull == GpuCullMode.FRONT) ^ flipWinding;
            int idxCount = mesh.indexCount();
            for (int t = 0; t < idxCount; t += 3) {
                int o0 = mesh.indexAt(t) * Mesh3d.FLOATS_PER_VERTEX;
                int o1 = mesh.indexAt(t + 1) * Mesh3d.FLOATS_PER_VERTEX;
                int o2 = mesh.indexAt(t + 2) * Mesh3d.FLOATS_PER_VERTEX;
                Vec3 v0 = model.transformPoint(new Vec3(mesh.vertexFloat(o0), mesh.vertexFloat(o0 + 1), mesh.vertexFloat(o0 + 2)));
                Vec3 v1 = model.transformPoint(new Vec3(mesh.vertexFloat(o1), mesh.vertexFloat(o1 + 1), mesh.vertexFloat(o1 + 2)));
                Vec3 v2 = model.transformPoint(new Vec3(mesh.vertexFloat(o2), mesh.vertexFloat(o2 + 1), mesh.vertexFloat(o2 + 2)));
                float hitT = swapForTest
                        ? ray.intersectTriangle(v0, v2, v1, cullFace)
                        : ray.intersectTriangle(v0, v1, v2, cullFace);
                if (hitT > 0f && Float.isFinite(hitT) && hitT < bestDist) {
                    bestDist = hitT;
                    Vec3 point = ray.pointAt(hitT);
                    Vec3 normal = v1.sub(v0).cross(v2.sub(v0)).normalized();
                    if (normal.lengthSquared() < 0.5f) normal = Vec3.UNIT_Y;
                    if (normal.dot(ray.direction()) > 0f) {
                        normal = normal.negate();
                    }
                    best = new PickHit3d(node, t / 3, hitT, point, normal);
                }
            }
        }
        return best;
    }
}
