package org.glavo.oruto.scene3d.math;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable TRS (translation, rotation, scale) 3D transform.
///
/// Matrices are composed in {@code T * R * S} order, matching {@link Mat4#trs(Vec3, Quat, Vec3)}.
@NotNullByDefault
public record Transform3D(Vec3 position, Quat rotation, Vec3 scale) {
    /// Identity transform with zero translation, identity rotation, and unit scale.
    public static final Transform3D IDENTITY = new Transform3D(Vec3.ZERO, Quat.IDENTITY, Vec3.ONE);

    /// Validates non-null transform components.
    public Transform3D {
        Objects.requireNonNull(position);
        Objects.requireNonNull(rotation);
        Objects.requireNonNull(scale);
    }

    /// Creates a pure translation transform.
    public static Transform3D ofTranslation(Vec3 position) {
        return new Transform3D(position, Quat.IDENTITY, Vec3.ONE);
    }

    /// Creates a pure rotation transform.
    public static Transform3D ofRotation(Quat rotation) {
        return new Transform3D(Vec3.ZERO, rotation, Vec3.ONE);
    }

    /// Creates a non-uniform scale transform.
    public static Transform3D ofScale(Vec3 scale) {
        return new Transform3D(Vec3.ZERO, Quat.IDENTITY, scale);
    }

    /// Creates a uniform scale transform.
    public static Transform3D ofScale(float uniformScale) {
        return new Transform3D(Vec3.ZERO, Quat.IDENTITY, new Vec3(uniformScale, uniformScale, uniformScale));
    }

    /// Converts this TRS transform into a row-major {@code T * R * S} matrix.
    public Mat4 toMatrix() {
        return Mat4.trs(position, rotation, scale);
    }

    /// Decomposes an affine 4x4 matrix into translation, unit rotation quaternion, and signed scale.
    ///
    /// Negative-determinant upper-3x3 matrices flip the X scale sign to extract a proper right-handed rotation.
    /// Sheared inputs are orthonormalized via modified Gram-Schmidt, and rotation extraction uses Shepperd's method
    /// for numerical stability across all angles.
    public static Transform3D fromMatrix(Mat4 matrix) {
        Objects.requireNonNull(matrix);
        Vec3 pos = new Vec3(matrix.m03, matrix.m13, matrix.m23);

        double c0x = matrix.m00, c0y = matrix.m10, c0z = matrix.m20;
        double c1x = matrix.m01, c1y = matrix.m11, c1z = matrix.m21;
        double c2x = matrix.m02, c2y = matrix.m12, c2z = matrix.m22;

        double sx = Math.sqrt(c0x * c0x + c0y * c0y + c0z * c0z);
        double sy = Math.sqrt(c1x * c1x + c1y * c1y + c1z * c1z);
        double sz = Math.sqrt(c2x * c2x + c2y * c2y + c2z * c2z);

        // Reflect X scale when the upper 3x3 determinant is negative so the extracted basis stays right-handed.
        double det = c0x * (c1y * c2z - c1z * c2y)
                - c1x * (c0y * c2z - c0z * c2y)
                + c2x * (c0y * c1z - c0z * c1y);
        if (det < 0.0) {
            sx = -sx;
        }

        double r0x = 1.0, r0y = 0.0, r0z = 0.0;
        double r1x = 0.0, r1y = 1.0, r1z = 0.0;
        double r2x = 0.0, r2y = 0.0, r2z = 1.0;

        boolean has0 = Math.abs(sx) > 1e-12;
        boolean has1 = Math.abs(sy) > 1e-12;
        boolean has2 = Math.abs(sz) > 1e-12;

        if (has0) {
            double inv = 1.0 / sx;
            r0x = c0x * inv;
            r0y = c0y * inv;
            r0z = c0z * inv;
        }
        if (has1) {
            double inv = 1.0 / sy;
            r1x = c1x * inv;
            r1y = c1y * inv;
            r1z = c1z * inv;
        }
        if (has2) {
            double inv = 1.0 / sz;
            r2x = c2x * inv;
            r2y = c2y * inv;
            r2z = c2z * inv;
        }

        // Orthonormalize via modified Gram-Schmidt to handle mild shear and degenerate axes.
        if (has0 && has1) {
            double d01 = r0x * r1x + r0y * r1y + r0z * r1z;
            r1x -= d01 * r0x;
            r1y -= d01 * r0y;
            r1z -= d01 * r0z;
            double len1 = Math.sqrt(r1x * r1x + r1y * r1y + r1z * r1z);
            if (len1 > 1e-12) {
                double inv = 1.0 / len1;
                r1x *= inv;
                r1y *= inv;
                r1z *= inv;
            } else {
                double[] perp = orthogonalAxis(r0x, r0y, r0z);
                r1x = perp[0];
                r1y = perp[1];
                r1z = perp[2];
            }
            // Enforce right-handed third axis.
            r2x = r0y * r1z - r0z * r1y;
            r2y = r0z * r1x - r0x * r1z;
            r2z = r0x * r1y - r0y * r1x;
        } else if (has0 && has2) {
            double d02 = r0x * r2x + r0y * r2y + r0z * r2z;
            r2x -= d02 * r0x;
            r2y -= d02 * r0y;
            r2z -= d02 * r0z;
            double len2 = Math.sqrt(r2x * r2x + r2y * r2y + r2z * r2z);
            if (len2 > 1e-12) {
                double inv = 1.0 / len2;
                r2x *= inv;
                r2y *= inv;
                r2z *= inv;
            } else {
                double[] perp = orthogonalAxis(r0x, r0y, r0z);
                r2x = perp[0];
                r2y = perp[1];
                r2z = perp[2];
            }
            r1x = r2y * r0z - r2z * r0y;
            r1y = r2z * r0x - r2x * r0z;
            r1z = r2x * r0y - r2y * r0x;
        } else if (has1 && has2) {
            double d12 = r1x * r2x + r1y * r2y + r1z * r2z;
            r2x -= d12 * r1x;
            r2y -= d12 * r1y;
            r2z -= d12 * r1z;
            double len2 = Math.sqrt(r2x * r2x + r2y * r2y + r2z * r2z);
            if (len2 > 1e-12) {
                double inv = 1.0 / len2;
                r2x *= inv;
                r2y *= inv;
                r2z *= inv;
            } else {
                double[] perp = orthogonalAxis(r1x, r1y, r1z);
                r2x = perp[0];
                r2y = perp[1];
                r2z = perp[2];
            }
            r0x = r1y * r2z - r1z * r2y;
            r0y = r1z * r2x - r1x * r2z;
            r0z = r1x * r2y - r1y * r2x;
        } else if (has0) {
            double[] perp = orthogonalAxis(r0x, r0y, r0z);
            r1x = perp[0];
            r1y = perp[1];
            r1z = perp[2];
            r2x = r0y * r1z - r0z * r1y;
            r2y = r0z * r1x - r0x * r1z;
            r2z = r0x * r1y - r0y * r1x;
        } else if (has1) {
            double[] perp = orthogonalAxis(r1x, r1y, r1z);
            r2x = perp[0];
            r2y = perp[1];
            r2z = perp[2];
            r0x = r1y * r2z - r1z * r2y;
            r0y = r1z * r2x - r1x * r2z;
            r0z = r1x * r2y - r1y * r2x;
        } else if (has2) {
            double[] perp = orthogonalAxis(r2x, r2y, r2z);
            r0x = perp[0];
            r0y = perp[1];
            r0z = perp[2];
            r1x = r2y * r0z - r2z * r0y;
            r1y = r2z * r0x - r2x * r0z;
            r1z = r2x * r0y - r2y * r0x;
        }

        // Row-major entries of orthonormal 3x3 rotation matrix R = [r0 | r1 | r2].
        double m00 = r0x, m01 = r1x, m02 = r2x;
        double m10 = r0y, m11 = r1y, m12 = r2y;
        double m20 = r0z, m21 = r1z, m22 = r2z;

        // Shepperd's method: always divides by the largest diagonal combination.
        double qx, qy, qz, qw;
        double trace = m00 + m11 + m22;
        if (trace > 0.0) {
            double s = Math.sqrt(trace + 1.0) * 2.0;
            qw = 0.25 * s;
            qx = (m21 - m12) / s;
            qy = (m02 - m20) / s;
            qz = (m10 - m01) / s;
        } else if (m00 > m11 && m00 > m22) {
            double s = Math.sqrt(1.0 + m00 - m11 - m22) * 2.0;
            qw = (m21 - m12) / s;
            qx = 0.25 * s;
            qy = (m01 + m10) / s;
            qz = (m02 + m20) / s;
        } else if (m11 > m22) {
            double s = Math.sqrt(1.0 + m11 - m00 - m22) * 2.0;
            qw = (m02 - m20) / s;
            qx = (m01 + m10) / s;
            qy = 0.25 * s;
            qz = (m12 + m21) / s;
        } else {
            double s = Math.sqrt(1.0 + m22 - m00 - m11) * 2.0;
            qw = (m10 - m01) / s;
            qx = (m02 + m20) / s;
            qy = (m12 + m21) / s;
            qz = 0.25 * s;
        }

        Quat rot = new Quat((float) qx, (float) qy, (float) qz, (float) qw).normalized();
        Vec3 scl = new Vec3((float) sx, (float) sy, (float) sz);
        return new Transform3D(pos, rot, scl);
    }

    /// Returns a unit vector orthogonal to unit vector {@code (ax, ay, az)}.
    private static double[] orthogonalAxis(double ax, double ay, double az) {
        double ux = Math.abs(ay) < 0.9 ? 0.0 : 1.0;
        double uy = Math.abs(ay) < 0.9 ? 1.0 : 0.0;
        double px = uy * az;
        double py = -ux * az;
        double pz = ux * ay - uy * ax;
        double inv = 1.0 / Math.sqrt(px * px + py * py + pz * pz);
        return new double[] {px * inv, py * inv, pz * inv};
    }

    /// Interpolates linearly for position and scale and spherically along the shortest arc for rotation.
    public Transform3D lerp(Transform3D other, float t) {
        Objects.requireNonNull(other);
        return new Transform3D(
                position.lerp(other.position, t),
                rotation.slerp(other.rotation, t),
                scale.lerp(other.scale, t));
    }
}
