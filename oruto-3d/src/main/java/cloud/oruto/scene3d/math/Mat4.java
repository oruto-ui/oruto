package cloud.oruto.scene3d.math;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable row-major 4x4 float matrix aligned directly with {@code Oruto3dShaders}'s row-packed uniform slots.
///
/// Projection matrices follow right-handed Y-up coordinates and map canonical clip-space depth to {@code [0, 1]}
/// ({@code -near -> 0.0}, {@code -far -> 1.0}).
@SuppressWarnings("exports")
@NotNullByDefault
public final class Mat4 {
    /// Multiplicative identity matrix.
    public static final Mat4 IDENTITY = new Mat4(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f);

    /// Row 0 entries.
    public final float m00, m01, m02, m03;
    /// Row 1 entries.
    public final float m10, m11, m12, m13;
    /// Row 2 entries.
    public final float m20, m21, m22, m23;
    /// Row 3 entries.
    public final float m30, m31, m32, m33;

    /// Constructs a row-major 4x4 matrix.
    public Mat4(float m00, float m01, float m02, float m03,
                float m10, float m11, float m12, float m13,
                float m20, float m21, float m22, float m23,
                float m30, float m31, float m32, float m33) {
        this.m00 = m00; this.m01 = m01; this.m02 = m02; this.m03 = m03;
        this.m10 = m10; this.m11 = m11; this.m12 = m12; this.m13 = m13;
        this.m20 = m20; this.m21 = m21; this.m22 = m22; this.m23 = m23;
        this.m30 = m30; this.m31 = m31; this.m32 = m32; this.m33 = m33;
    }

    /// Translation matrix moving points by {@code (x, y, z)}.
    public static Mat4 translation(float x, float y, float z) {
        return new Mat4(
                1f, 0f, 0f, x,
                0f, 1f, 0f, y,
                0f, 0f, 1f, z,
                0f, 0f, 0f, 1f);
    }

    /// Translation matrix moving points by {@code t}.
    public static Mat4 translation(Vec3 t) {
        return translation(t.x(), t.y(), t.z());
    }

    /// Non-uniform scale matrix.
    public static Mat4 scale(float sx, float sy, float sz) {
        return new Mat4(
                sx, 0f, 0f, 0f,
                0f, sy, 0f, 0f,
                0f, 0f, sz, 0f,
                0f, 0f, 0f, 1f);
    }

    /// Uniform scale matrix.
    public static Mat4 scale(float s) {
        return scale(s, s, s);
    }

    /// Rotation around the +X axis.
    public static Mat4 rotationX(float rad) {
        float c = (float) Math.cos(rad);
        float s = (float) Math.sin(rad);
        return new Mat4(
                1f, 0f, 0f, 0f,
                0f, c, -s, 0f,
                0f, s, c, 0f,
                0f, 0f, 0f, 1f);
    }

    /// Rotation around the +Y axis.
    public static Mat4 rotationY(float rad) {
        float c = (float) Math.cos(rad);
        float s = (float) Math.sin(rad);
        return new Mat4(
                c, 0f, s, 0f,
                0f, 1f, 0f, 0f,
                -s, 0f, c, 0f,
                0f, 0f, 0f, 1f);
    }

    /// Rotation around the +Z axis.
    public static Mat4 rotationZ(float rad) {
        float c = (float) Math.cos(rad);
        float s = (float) Math.sin(rad);
        return new Mat4(
                c, -s, 0f, 0f,
                s, c, 0f, 0f,
                0f, 0f, 1f, 0f,
                0f, 0f, 0f, 1f);
    }

    /// Rotation around an arbitrary axis.
    public static Mat4 rotationAxis(Vec3 axis, float rad) {
        return fromQuaternion(Quat.fromAxisAngle(axis, rad));
    }

    /// Converts a quaternion into a rotation matrix.
    public static Mat4 fromQuaternion(Quat q) {
        Quat n = q.normalized();
        float x = n.x(), y = n.y(), z = n.z(), w = n.w();
        float xx = x * x, yy = y * y, zz = z * z;
        float xy = x * y, xz = x * z, yz = y * z;
        float wx = w * x, wy = w * y, wz = w * z;
        return new Mat4(
                1f - 2f * (yy + zz), 2f * (xy - wz), 2f * (xz + wy), 0f,
                2f * (xy + wz), 1f - 2f * (xx + zz), 2f * (yz - wx), 0f,
                2f * (xz - wy), 2f * (yz + wx), 1f - 2f * (xx + yy), 0f,
                0f, 0f, 0f, 1f);
    }

    /// Builds a {@code T * R * S} affine transform matrix.
    public static Mat4 trs(Vec3 translation, Quat rotation, Vec3 scale) {
        Mat4 r = fromQuaternion(rotation);
        return new Mat4(
                r.m00 * scale.x(), r.m01 * scale.y(), r.m02 * scale.z(), translation.x(),
                r.m10 * scale.x(), r.m11 * scale.y(), r.m12 * scale.z(), translation.y(),
                r.m20 * scale.x(), r.m21 * scale.y(), r.m22 * scale.z(), translation.z(),
                0f, 0f, 0f, 1f);
    }

    /// Right-handed Y-up view matrix placing the camera at {@code eye} looking toward {@code target}.
    public static Mat4 lookAt(Vec3 eye, Vec3 target, Vec3 up) {
        Vec3 z = eye.sub(target).normalized();
        if (z.lengthSquared() < 0.5f) z = Vec3.UNIT_Z;
        Vec3 x = up.cross(z).normalized();
        if (x.lengthSquared() < 0.5f) {
            Vec3 fallback = Math.abs(z.y()) > 0.9f ? Vec3.UNIT_X : Vec3.UNIT_Y;
            x = fallback.cross(z).normalized();
        }
        Vec3 y = z.cross(x);
        return new Mat4(
                x.x(), x.y(), x.z(), -x.dot(eye),
                y.x(), y.y(), y.z(), -y.dot(eye),
                z.x(), z.y(), z.z(), -z.dot(eye),
                0f, 0f, 0f, 1f);
    }

    /// Right-handed Y-up perspective matrix mapping camera {@code -near -> z_ndc 0.0} and {@code -far -> z_ndc 1.0}.
    public static Mat4 perspective(float fovYRadians, float aspect, float near, float far) {
        if (!(fovYRadians > 0f && fovYRadians < (float) Math.PI)) {
            throw new IllegalArgumentException("fovYRadians must be in (0, PI)");
        }
        if (!(aspect > 0f) || !Float.isFinite(aspect)) {
            throw new IllegalArgumentException("aspect must be positive and finite");
        }
        if (!(near > 0f && far > near)) {
            throw new IllegalArgumentException("Require 0 < near < far");
        }
        float f = 1f / (float) Math.tan(fovYRadians * 0.5);
        float invRange = 1f / (near - far);
        return new Mat4(
                f / aspect, 0f, 0f, 0f,
                0f, f, 0f, 0f,
                0f, 0f, far * invRange, far * near * invRange,
                0f, 0f, -1f, 0f);
    }

    /// Right-handed orthographic matrix mapping camera {@code -near -> z_ndc 0.0} and {@code -far -> z_ndc 1.0}.
    public static Mat4 orthographic(float left, float right, float bottom, float top, float near, float far) {
        float rl = right - left;
        float tb = top - bottom;
        float fn = far - near;
        if (rl == 0f || tb == 0f || fn == 0f) {
            throw new IllegalArgumentException("Degenerate orthographic volume");
        }
        return new Mat4(
                2f / rl, 0f, 0f, -(right + left) / rl,
                0f, 2f / tb, 0f, -(top + bottom) / tb,
                0f, 0f, -1f / fn, -near / fn,
                0f, 0f, 0f, 1f);
    }

    /// Returns {@code this * o}.
    public Mat4 multiply(Mat4 o) {
        return new Mat4(
                m00 * o.m00 + m01 * o.m10 + m02 * o.m20 + m03 * o.m30,
                m00 * o.m01 + m01 * o.m11 + m02 * o.m21 + m03 * o.m31,
                m00 * o.m02 + m01 * o.m12 + m02 * o.m22 + m03 * o.m32,
                m00 * o.m03 + m01 * o.m13 + m02 * o.m23 + m03 * o.m33,

                m10 * o.m00 + m11 * o.m10 + m12 * o.m20 + m13 * o.m30,
                m10 * o.m01 + m11 * o.m11 + m12 * o.m21 + m13 * o.m31,
                m10 * o.m02 + m11 * o.m12 + m12 * o.m22 + m13 * o.m32,
                m10 * o.m03 + m11 * o.m13 + m12 * o.m23 + m13 * o.m33,

                m20 * o.m00 + m21 * o.m10 + m22 * o.m20 + m23 * o.m30,
                m20 * o.m01 + m21 * o.m11 + m22 * o.m21 + m23 * o.m31,
                m20 * o.m02 + m21 * o.m12 + m22 * o.m22 + m23 * o.m32,
                m20 * o.m03 + m21 * o.m13 + m22 * o.m23 + m23 * o.m33,

                m30 * o.m00 + m31 * o.m10 + m32 * o.m20 + m33 * o.m30,
                m30 * o.m01 + m31 * o.m11 + m32 * o.m21 + m33 * o.m31,
                m30 * o.m02 + m31 * o.m12 + m32 * o.m22 + m33 * o.m32,
                m30 * o.m03 + m31 * o.m13 + m32 * o.m23 + m33 * o.m33);
    }

    /// Transforms a 4D column vector {@code this * v}.
    public Vec4 transformVec4(Vec4 v) {
        return new Vec4(
                m00 * v.x() + m01 * v.y() + m02 * v.z() + m03 * v.w(),
                m10 * v.x() + m11 * v.y() + m12 * v.z() + m13 * v.w(),
                m20 * v.x() + m21 * v.y() + m22 * v.z() + m23 * v.w(),
                m30 * v.x() + m31 * v.y() + m32 * v.z() + m33 * v.w());
    }

    /// Transforms a 3D point with perspective divide by {@code w}.
    public Vec3 transformPoint(Vec3 p) {
        float x = m00 * p.x() + m01 * p.y() + m02 * p.z() + m03;
        float y = m10 * p.x() + m11 * p.y() + m12 * p.z() + m13;
        float z = m20 * p.x() + m21 * p.y() + m22 * p.z() + m23;
        float w = m30 * p.x() + m31 * p.y() + m32 * p.z() + m33;
        if (Math.abs(w) < 1e-12f) return new Vec3(x, y, z);
        float inv = 1f / w;
        return new Vec3(x * inv, y * inv, z * inv);
    }

    /// Transforms a 3D direction vector using the upper-left 3x3 submatrix.
    public Vec3 transformDirection(Vec3 d) {
        return new Vec3(
                m00 * d.x() + m01 * d.y() + m02 * d.z(),
                m10 * d.x() + m11 * d.y() + m12 * d.z(),
                m20 * d.x() + m21 * d.y() + m22 * d.z());
    }

    /// Returns the transposed matrix.
    public Mat4 transpose() {
        return new Mat4(
                m00, m10, m20, m30,
                m01, m11, m21, m31,
                m02, m12, m22, m32,
                m03, m13, m23, m33);
    }

    /// Returns the inverse matrix, or {@code null} if singular.
    public @Nullable Mat4 invert() {
        double a00 = m00, a01 = m01, a02 = m02, a03 = m03;
        double a10 = m10, a11 = m11, a12 = m12, a13 = m13;
        double a20 = m20, a21 = m21, a22 = m22, a23 = m23;
        double a30 = m30, a31 = m31, a32 = m32, a33 = m33;

        double b00 = a00 * a11 - a01 * a10;
        double b01 = a00 * a12 - a02 * a10;
        double b02 = a00 * a13 - a03 * a10;
        double b03 = a01 * a12 - a02 * a11;
        double b04 = a01 * a13 - a03 * a11;
        double b05 = a02 * a13 - a03 * a12;
        double b06 = a20 * a31 - a21 * a30;
        double b07 = a20 * a32 - a22 * a30;
        double b08 = a20 * a33 - a23 * a30;
        double b09 = a21 * a32 - a22 * a31;
        double b10 = a21 * a33 - a23 * a31;
        double b11 = a22 * a33 - a23 * a32;

        double det = b00 * b11 - b01 * b10 + b02 * b09 + b03 * b08 - b04 * b07 + b05 * b06;
        if (Math.abs(det) < 1e-18 || !Double.isFinite(det)) return null;
        double inv = 1.0 / det;

        return new Mat4(
                (float) ((a11 * b11 - a12 * b10 + a13 * b09) * inv),
                (float) ((a02 * b10 - a01 * b11 - a03 * b09) * inv),
                (float) ((a31 * b05 - a32 * b04 + a33 * b03) * inv),
                (float) ((a22 * b04 - a21 * b05 - a23 * b03) * inv),

                (float) ((a12 * b08 - a10 * b11 - a13 * b07) * inv),
                (float) ((a00 * b11 - a02 * b08 + a03 * b07) * inv),
                (float) ((a32 * b02 - a30 * b05 - a33 * b01) * inv),
                (float) ((a20 * b05 - a22 * b02 + a23 * b01) * inv),

                (float) ((a10 * b10 - a11 * b08 + a13 * b06) * inv),
                (float) ((a01 * b08 - a00 * b10 - a03 * b06) * inv),
                (float) ((a30 * b04 - a31 * b02 + a33 * b00) * inv),
                (float) ((a21 * b02 - a20 * b04 - a23 * b00) * inv),

                (float) ((a11 * b07 - a10 * b09 - a12 * b06) * inv),
                (float) ((a00 * b09 - a01 * b07 + a02 * b06) * inv),
                (float) ((a31 * b01 - a30 * b03 - a32 * b00) * inv),
                (float) ((a20 * b03 - a21 * b01 + a22 * b00) * inv));
    }

    /// Computes the inverse-transpose of the upper-left 3x3 matrix packed into three {@link Vec4} rows
    /// for {@code normalMat0..normalMat2}. Falls back to identity rows if singular.
    public @Unmodifiable Vec4[] normalMatrixRows() {
        double c00 = (double) m11 * m22 - (double) m12 * m21;
        double c01 = (double) m12 * m20 - (double) m10 * m22;
        double c02 = (double) m10 * m21 - (double) m11 * m20;
        double c10 = (double) m02 * m21 - (double) m01 * m22;
        double c11 = (double) m00 * m22 - (double) m02 * m20;
        double c12 = (double) m01 * m20 - (double) m00 * m21;
        double c20 = (double) m01 * m12 - (double) m02 * m11;
        double c21 = (double) m02 * m10 - (double) m00 * m12;
        double c22 = (double) m00 * m11 - (double) m01 * m10;
        double det = m00 * c00 + m01 * c01 + m02 * c02;
        if (Math.abs(det) < 1e-18 || !Double.isFinite(det)) {
            return new Vec4[] {
                    new Vec4(1f, 0f, 0f, 0f),
                    new Vec4(0f, 1f, 0f, 0f),
                    new Vec4(0f, 0f, 1f, 0f)
            };
        }
        double inv = 1.0 / det;
        // Cofactor matrix divided by det is already the inverse-transpose!
        return new Vec4[] {
                new Vec4((float) (c00 * inv), (float) (c01 * inv), (float) (c02 * inv), 0f),
                new Vec4((float) (c10 * inv), (float) (c11 * inv), (float) (c12 * inv), 0f),
                new Vec4((float) (c20 * inv), (float) (c21 * inv), (float) (c22 * inv), 0f)
        };
    }

    /// Writes the 3x3 inverse-transpose normal matrix rows directly into a native/heap segment (48 bytes).
    public void writeNormalRows(MemorySegment dst, long byteOffset) {
        double c00 = (double) m11 * m22 - (double) m12 * m21;
        double c01 = (double) m12 * m20 - (double) m10 * m22;
        double c02 = (double) m10 * m21 - (double) m11 * m20;
        double c10 = (double) m02 * m21 - (double) m01 * m22;
        double c11 = (double) m00 * m22 - (double) m02 * m20;
        double c12 = (double) m01 * m20 - (double) m00 * m21;
        double c20 = (double) m01 * m12 - (double) m02 * m11;
        double c21 = (double) m02 * m10 - (double) m00 * m12;
        double c22 = (double) m00 * m11 - (double) m01 * m10;
        double det = m00 * c00 + m01 * c01 + m02 * c02;
        if (Math.abs(det) < 1e-18 || !Double.isFinite(det)) {
            writeVec4(dst, byteOffset, 1f, 0f, 0f, 0f);
            writeVec4(dst, byteOffset + 16, 0f, 1f, 0f, 0f);
            writeVec4(dst, byteOffset + 32, 0f, 0f, 1f, 0f);
            return;
        }
        double inv = 1.0 / det;
        writeVec4(dst, byteOffset, (float) (c00 * inv), (float) (c01 * inv), (float) (c02 * inv), 0f);
        writeVec4(dst, byteOffset + 16, (float) (c10 * inv), (float) (c11 * inv), (float) (c12 * inv), 0f);
        writeVec4(dst, byteOffset + 32, (float) (c20 * inv), (float) (c21 * inv), (float) (c22 * inv), 0f);
    }

    /// Writes a packed {@code vec4} at {@code byteOffset}.
    private static void writeVec4(MemorySegment dst, long byteOffset, float x, float y, float z, float w) {
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, byteOffset, x);
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, byteOffset + 4, y);
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, byteOffset + 8, z);
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, byteOffset + 12, w);
    }

    /// Returns row {@code r} (0..3) as a {@link Vec4}.
    public Vec4 row(int r) {
        return switch (r) {
            case 0 -> new Vec4(m00, m01, m02, m03);
            case 1 -> new Vec4(m10, m11, m12, m13);
            case 2 -> new Vec4(m20, m21, m22, m23);
            case 3 -> new Vec4(m30, m31, m32, m33);
            default -> throw new IndexOutOfBoundsException("Row index out of range: " + r);
        };
    }

    /// Writes all 4 rows (64 bytes) directly into {@code dst} at {@code byteOffset}.
    public void writeRows(MemorySegment dst, long byteOffset) {
        writeVec4(dst, byteOffset, m00, m01, m02, m03);
        writeVec4(dst, byteOffset + 16, m10, m11, m12, m13);
        writeVec4(dst, byteOffset + 32, m20, m21, m22, m23);
        writeVec4(dst, byteOffset + 48, m30, m31, m32, m33);
    }
}
