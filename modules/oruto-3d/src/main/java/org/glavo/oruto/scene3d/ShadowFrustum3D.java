package org.glavo.oruto.scene3d;

import java.util.Objects;
import org.glavo.oruto.scene3d.math.AABB;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.jetbrains.annotations.NotNullByDefault;

/// Computes tight orthographic shadow-map view-projection matrices fitted around a scene's world bounds.
///
/// Shared by both {@link Software3DRasterizer} and GPU shadow-depth passes so CPU and GPU shadows align identically.
@NotNullByDefault
public final class ShadowFrustum3D {
    /// Utility class.
    private ShadowFrustum3D() {}

    /// Fits a tight right-handed orthographic light view-projection matrix mapping canonical shadow depth to {@code [0, 1]}.
    ///
    /// @param worldBounds world-space bounding box of shadow-receiving/casting geometry
    /// @param lightDirTowardLight unit direction pointing from the scene toward the directional light source
    /// @return light-space {@code P * V} matrix, or {@link Mat4#IDENTITY} when {@code worldBounds} is empty
    public static Mat4 computeLightViewProjection(AABB worldBounds, Vec3 lightDirTowardLight) {
        Objects.requireNonNull(worldBounds, "worldBounds");
        Objects.requireNonNull(lightDirTowardLight, "lightDirTowardLight");
        if (worldBounds.isEmpty()) {
            return Mat4.IDENTITY;
        }
        Vec3 lightDir = Light3D.normalizeOrDefault(lightDirTowardLight, Vec3.UNIT_Y);
        Vec3 center = worldBounds.center();
        float radius = Math.max(0.5f, worldBounds.radius());
        Vec3 up = Math.abs(lightDir.y()) > 0.95f ? Vec3.UNIT_Z : Vec3.UNIT_Y;
        Vec3 eye = center.add(lightDir.scale(radius * 2.5f));
        Mat4 view = Mat4.lookAt(eye, center, up);

        Vec3 lo = worldBounds.min();
        Vec3 hi = worldBounds.max();
        float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        float minZ = Float.POSITIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < 8; i++) {
            float x = (i & 1) == 0 ? lo.x() : hi.x();
            float y = (i & 2) == 0 ? lo.y() : hi.y();
            float z = (i & 4) == 0 ? lo.z() : hi.z();
            Vec3 lv = view.transformPoint(new Vec3(x, y, z));
            if (lv.x() < minX) minX = lv.x();
            if (lv.x() > maxX) maxX = lv.x();
            if (lv.y() < minY) minY = lv.y();
            if (lv.y() > maxY) maxY = lv.y();
            if (lv.z() < minZ) minZ = lv.z();
            if (lv.z() > maxZ) maxZ = lv.z();
        }
        float xyPad = Math.max(0.05f, radius * 0.05f);
        float zPad = Math.max(0.25f, radius * 0.25f);
        // Right-handed lookAt looks down -Z, so visible objects lie at negative view-space Z.
        float near = Math.max(0.01f, -maxZ - zPad);
        float far = Math.max(near + 0.1f, -minZ + zPad);
        Mat4 proj = Mat4.orthographic(minX - xyPad, maxX + xyPad, minY - xyPad, maxY + xyPad, near, far);
        return proj.multiply(view);
    }
}
