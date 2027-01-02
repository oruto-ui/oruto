package org.glavo.oruto.scene3d;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.math.AABB;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Transform3D;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable buffer of per-instance row-major 4x4 transforms and optional linear RGBA tint colors.
///
/// Packs cleanly into 80 bytes per instance ({@code 4 x vec4} matrix rows + {@code vec4} linear color tint)
/// matching {@code Oruto3DShaders} instanced vertex attribute locations 4..8.
@NotNullByDefault
public final class InstanceBuffer3D {
    /// Float components per packed GPU instance record ({@code 16} matrix + {@code 4} linear color).
    public static final int INSTANCE_STRIDE_FLOATS = 20;
    /// Byte stride per packed GPU instance record ({@code 80} bytes).
    public static final int INSTANCE_STRIDE_BYTES = INSTANCE_STRIDE_FLOATS * Float.BYTES;
    /// Process-wide monotonic revision counter for GPU buffer upload caching.
    private static final AtomicLong REVISIONS = new AtomicLong();

    /// Unique revision identifier for this immutable instance buffer.
    private final long revisionId;
    /// Number of instances stored in this buffer.
    private final int instanceCount;
    /// Row-major 4x4 matrices ({@code 16 * instanceCount} floats).
    private final float[] matrices16;
    /// Optional linear RGBA tint colors ({@code 4 * instanceCount} floats), or {@code null} for uniform white.
    private final float @Nullable [] linearColors4;

    /// Constructs a validated immutable buffer taking ownership of internal arrays.
    private InstanceBuffer3D(float[] matrices16, float @Nullable [] linearColors4) {
        if (matrices16.length % 16 != 0) {
            throw new IllegalArgumentException("matrices16 length must be a multiple of 16, got " + matrices16.length);
        }
        int count = matrices16.length / 16;
        if (linearColors4 != null && linearColors4.length != count * 4) {
            throw new IllegalArgumentException("linearColors4 length must equal instanceCount * 4 (" + (count * 4) + ")");
        }
        this.revisionId = REVISIONS.incrementAndGet();
        this.instanceCount = count;
        this.matrices16 = matrices16;
        this.linearColors4 = linearColors4;
    }

    /// Creates an instance buffer from defensive copies of row-major 4x4 matrices and optional linear RGBA colors.
    public static InstanceBuffer3D of(float[] matrices16, float @Nullable [] linearColors4) {
        Objects.requireNonNull(matrices16);
        return new InstanceBuffer3D(matrices16.clone(), linearColors4 != null ? linearColors4.clone() : null);
    }

    /// Creates a new builder with default initial capacity.
    public static Builder builder() {
        return new Builder(16);
    }

    /// Creates a new builder pre-sized for {@code initialCapacity} instances.
    public static Builder builder(int initialCapacity) {
        return new Builder(Math.max(1, initialCapacity));
    }

    /// Unique monotonic ID used by GPU renderers to cache uploaded instance buffers.
    public long revisionId() {
        return revisionId;
    }

    /// Number of instances stored in this buffer.
    public int instanceCount() {
        return instanceCount;
    }

    /// Whether explicit per-instance linear RGBA tint colors are stored.
    public boolean hasColors() {
        return linearColors4 != null;
    }

    /// Returns a defensive copy of the row-major 4x4 matrices ({@code 16} floats per instance).
    public float[] matrices16() {
        return matrices16.clone();
    }

    /// Returns a defensive copy of the linear RGBA tint colors, or {@code null} when defaulting to white.
    public float @Nullable [] linearColors4() {
        return linearColors4 != null ? linearColors4.clone() : null;
    }

    /// Reads one raw matrix coefficient without copying.
    public float matrixFloat(int floatIndex) {
        return matrices16[floatIndex];
    }

    /// Reads one linear RGBA tint channel ({@code 0..3}) for {@code instanceIndex}, returning {@code 1.0f} when uncolored.
    public float colorFloat(int instanceIndex, int channel) {
        Objects.checkIndex(instanceIndex, instanceCount);
        Objects.checkIndex(channel, 4);
        float @Nullable [] colors = linearColors4;
        return colors != null ? colors[instanceIndex * 4 + channel] : 1f;
    }

    /// Returns the row-major transform matrix for {@code instanceIndex}.
    public Mat4 matrixAt(int instanceIndex) {
        Objects.checkIndex(instanceIndex, instanceCount);
        int o = instanceIndex * 16;
        return new Mat4(
                matrices16[o], matrices16[o + 1], matrices16[o + 2], matrices16[o + 3],
                matrices16[o + 4], matrices16[o + 5], matrices16[o + 6], matrices16[o + 7],
                matrices16[o + 8], matrices16[o + 9], matrices16[o + 10], matrices16[o + 11],
                matrices16[o + 12], matrices16[o + 13], matrices16[o + 14], matrices16[o + 15]);
    }

    /// Returns the linear RGBA tint color for {@code instanceIndex} ({@code (1, 1, 1, 1)} when uncolored).
    public Color linearColorAt(int instanceIndex) {
        Objects.checkIndex(instanceIndex, instanceCount);
        float @Nullable [] colors = linearColors4;
        if (colors == null) return Color.WHITE;
        int o = instanceIndex * 4;
        return Color.linearSRGB(colors[o], colors[o + 1], colors[o + 2], colors[o + 3]);
    }

    /// Computes the union of {@code meshLocalBounds} transformed by every instance matrix in this buffer.
    public AABB aggregateBoundsFor(AABB meshLocalBounds) {
        Objects.requireNonNull(meshLocalBounds);
        if (meshLocalBounds.isEmpty() || instanceCount == 0) return AABB.EMPTY;
        AABB union = AABB.EMPTY;
        for (int i = 0; i < instanceCount; i++) {
            union = union.union(meshLocalBounds.transformed(matrixAt(i)));
        }
        return union;
    }

    /// Byte size required by {@link #writePacked80(MemorySegment, long)}.
    public long packedByteSize() {
        return (long) instanceCount * INSTANCE_STRIDE_BYTES;
    }

    /// Packs all instances into {@code dst} at {@code byteOffset} with 80-byte stride:
    /// 4 row-major {@code vec4} matrix rows followed by 1 linear RGBA {@code vec4} tint color.
    public void writePacked80(MemorySegment dst, long byteOffset) {
        Objects.requireNonNull(dst);
        long needed = packedByteSize();
        if (needed == 0L) return;
        if (byteOffset < 0L || dst.byteSize() - byteOffset < needed) {
            throw new IllegalArgumentException("Destination segment too small for packed instances: need " + needed);
        }
        float @Nullable [] colors = linearColors4;
        long cursor = byteOffset;
        for (int i = 0; i < instanceCount; i++) {
            int mo = i * 16;
            for (int k = 0; k < 16; k++) {
                dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, cursor + k * 4L, matrices16[mo + k]);
            }
            if (colors != null) {
                int co = i * 4;
                dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, cursor + 64L, colors[co]);
                dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, cursor + 68L, colors[co + 1]);
                dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, cursor + 72L, colors[co + 2]);
                dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, cursor + 76L, colors[co + 3]);
            } else {
                dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, cursor + 64L, 1f);
                dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, cursor + 68L, 1f);
                dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, cursor + 72L, 1f);
                dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, cursor + 76L, 1f);
            }
            cursor += INSTANCE_STRIDE_BYTES;
        }
    }

    /// Fluent builder producing immutable {@link InstanceBuffer3D} instances.
    @NotNullByDefault
    public static final class Builder {
        /// Growing row-major matrix storage.
        private float[] matrices;
        /// Optional growing linear RGBA color storage (allocated lazily on first colored instance).
        private float @Nullable [] colors;
        /// Number of appended instances.
        private int count;

        /// Starts a builder pre-allocated for {@code initialCapacity} instances.
        private Builder(int initialCapacity) {
            this.matrices = new float[initialCapacity * 16];
        }

        /// Ensures capacity for one additional instance.
        private void ensureCapacity(int nextCount) {
            if (nextCount * 16 > matrices.length) {
                int cap = Math.max((matrices.length / 16) * 2, nextCount);
                matrices = Arrays.copyOf(matrices, cap * 16);
                if (colors != null) {
                    colors = Arrays.copyOf(colors, cap * 4);
                }
            }
        }

        /// Lazily allocates the per-instance color array, defaulting prior instances to linear white.
        private float[] ensureColors() {
            float @Nullable [] c = colors;
            if (c == null) {
                c = new float[(matrices.length / 16) * 4];
                Arrays.fill(c, 0, count * 4, 1f);
                colors = c;
            }
            return c;
        }

        /// Appends an instance matrix with default white tint.
        public Builder add(Mat4 matrix) {
            Objects.requireNonNull(matrix);
            ensureCapacity(count + 1);
            writeMatrix(count, matrix);
            if (colors != null) {
                int co = count * 4;
                colors[co] = 1f;
                colors[co + 1] = 1f;
                colors[co + 2] = 1f;
                colors[co + 3] = 1f;
            }
            count++;
            return this;
        }

        /// Appends an instance matrix with a tint color (converted to linear sRGB).
        public Builder add(Mat4 matrix, Color color) {
            Objects.requireNonNull(matrix);
            Objects.requireNonNull(color);
            ensureCapacity(count + 1);
            writeMatrix(count, matrix);
            Color lin = color.toLinearSRGB();
            float[] c = ensureColors();
            int co = count * 4;
            c[co] = lin.c0();
            c[co + 1] = lin.c1();
            c[co + 2] = lin.c2();
            c[co + 3] = lin.alpha();
            count++;
            return this;
        }

        /// Appends an instance from a TRS transform with default white tint.
        public Builder add(Transform3D transform) {
            return add(Objects.requireNonNull(transform).toMatrix());
        }

        /// Appends an instance from a TRS transform with a tint color (converted to linear sRGB).
        public Builder add(Transform3D transform, Color color) {
            return add(Objects.requireNonNull(transform).toMatrix(), color);
        }

        /// Writes one row-major matrix at slot {@code index}.
        private void writeMatrix(int index, Mat4 m) {
            int o = index * 16;
            matrices[o] = m.m00; matrices[o + 1] = m.m01; matrices[o + 2] = m.m02; matrices[o + 3] = m.m03;
            matrices[o + 4] = m.m10; matrices[o + 5] = m.m11; matrices[o + 6] = m.m12; matrices[o + 7] = m.m13;
            matrices[o + 8] = m.m20; matrices[o + 9] = m.m21; matrices[o + 10] = m.m22; matrices[o + 11] = m.m23;
            matrices[o + 12] = m.m30; matrices[o + 13] = m.m31; matrices[o + 14] = m.m32; matrices[o + 15] = m.m33;
        }

        /// Returns the number of instances appended so far.
        public int count() {
            return count;
        }

        /// Builds the immutable {@link InstanceBuffer3D}.
        public InstanceBuffer3D build() {
            return new InstanceBuffer3D(
                    Arrays.copyOf(matrices, count * 16),
                    colors != null ? Arrays.copyOf(colors, count * 4) : null);
        }
    }
}
