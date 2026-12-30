package org.glavo.oruto.charts.scene3d;

import org.glavo.oruto.charts.scale.AxisRange;
import org.glavo.oruto.charts.scale.AxisScale;
import org.glavo.oruto.scene3d.math.Vec3;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Bidirectional mapping between 3D scientific data coordinates {@code (x, y, z)} and Oruto's
/// normalized right-handed Y-up scene cube ({@code sceneX = x}, {@code sceneY = z} vertical up, {@code sceneZ = -y}).
@NotNullByDefault
public record Plot3DSpace(AxisRange xRange, AxisRange yRange, AxisRange zRange,
                          AxisScale xScale, AxisScale yScale, AxisScale zScale,
                          float halfX, float halfY, float halfZ) {
    /// Validates non-null axes and strictly positive box half-extents.
    public Plot3DSpace {
        Objects.requireNonNull(xRange, "xRange");
        Objects.requireNonNull(yRange, "yRange");
        Objects.requireNonNull(zRange, "zRange");
        Objects.requireNonNull(xScale, "xScale");
        Objects.requireNonNull(yScale, "yScale");
        Objects.requireNonNull(zScale, "zScale");
        if (!(halfX > 0f && halfY > 0f && halfZ > 0f)) {
            throw new IllegalArgumentException("Plot3dSpace half-extents must be positive");
        }
    }

    /// Maps data coordinate {@code (dx, dy, dz)} into normalized 3D scene space.
    public Vec3 dataToWorld(double dx, double dy, double dz) {
        double tx = xScale.toNormalized(dx, xRange);
        double ty = yScale.toNormalized(dy, yRange);
        double tz = zScale.toNormalized(dz, zRange);
        float wx = (float) (-halfX + 2.0 * halfX * tx);
        float wy = (float) (-halfZ + 2.0 * halfZ * tz);
        float wz = (float) (halfY - 2.0 * halfY * ty);
        return new Vec3(wx, wy, wz);
    }

    /// Inverse-maps a 3D scene point back into data coordinates {@code {dataX, dataY, dataZ}}.
    public double[] worldToData(Vec3 world) {
        double tx = (world.x() + halfX) / (2.0 * halfX);
        double ty = (halfY - world.z()) / (2.0 * halfY);
        double tz = (world.y() + halfZ) / (2.0 * halfZ);
        return new double[] {
                xScale.fromNormalized(tx, xRange),
                yScale.fromNormalized(ty, yRange),
                zScale.fromNormalized(tz, zRange)
        };
    }

    /// Computes adaptive back-wall coordinates {@code {backSceneX, backSceneY, backSceneZ}}
    /// placing the 3 grid walls behind the data relative to {@code cameraPosition}.
    public float[] backWallCoords(Vec3 cameraPosition) {
        float backX = cameraPosition.x() >= 0f ? -halfX : halfX;
        float backY = cameraPosition.y() >= 0f ? -halfZ : halfZ;
        float backZ = cameraPosition.z() >= 0f ? -halfY : halfY;
        return new float[] {backX, backY, backZ};
    }
}
