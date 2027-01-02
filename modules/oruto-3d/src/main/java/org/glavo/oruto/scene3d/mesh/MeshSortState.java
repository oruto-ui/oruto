package org.glavo.oruto.scene3d.mesh;

import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.spi.gpu.GPUTopology;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reusable camera-relative back-to-front triangle index sorter for translucent {@link Mesh3D} instances.
///
/// Reorders only a separate {@code int[]} index buffer using {@link Mesh3D#triangleCentroids3()}, leaving the
/// source mesh's vertex data and {@link Mesh3D#revisionId()} completely untouched. Redundant sorts are skipped when
/// the local camera position has not moved beyond the configured distance and angular epsilons.
@NotNullByDefault
public final class MeshSortState {
    /// Default local-space movement tolerance before re-sorting.
    public static final float DEFAULT_DISTANCE_EPSILON = 1e-3f;
    /// Default angular movement tolerance (in radians) around the mesh center before re-sorting.
    public static final float DEFAULT_ANGLE_EPSILON_RADIANS = (float) Math.toRadians(0.5);

    /// Squared distance movement threshold.
    private final float distanceEpsilonSq;
    /// Cosine of angular movement threshold.
    private final float angleEpsilonCos;
    /// Reusable sorted index buffer; only indices {@code [0, indexCount)} are live.
    private int[] sortedIndices = new int[0];
    /// Scratch packed sort keys: {@code (~floatBits(distSq) << 32) | triIndex}.
    private long[] sortKeys = new long[0];
    /// Live index count in {@link #sortedIndices}.
    private int indexCount;
    /// Revision ID of the last sorted {@link Mesh3D}.
    private long meshRevision = -1L;
    /// Monotonic counter incremented each time {@link #sortedIndices} is updated.
    private long revision;
    /// Whether {@link #lastCamX}/{@link #lastCamY}/{@link #lastCamZ} holds a valid previous camera position.
    private boolean hasLastCamera;
    /// Previous local-space camera position used for epsilon checks.
    private float lastCamX, lastCamY, lastCamZ;

    /// Creates a sort state using {@link #DEFAULT_DISTANCE_EPSILON} and {@link #DEFAULT_ANGLE_EPSILON_RADIANS}.
    public MeshSortState() {
        this(DEFAULT_DISTANCE_EPSILON, DEFAULT_ANGLE_EPSILON_RADIANS);
    }

    /// Creates a sort state with custom local-space distance and angular epsilons.
    public MeshSortState(float distanceEpsilon, float angleEpsilonRadians) {
        if (distanceEpsilon < 0f || !Float.isFinite(distanceEpsilon)) {
            throw new IllegalArgumentException("distanceEpsilon must be non-negative and finite");
        }
        if (angleEpsilonRadians < 0f || !Float.isFinite(angleEpsilonRadians)) {
            throw new IllegalArgumentException("angleEpsilonRadians must be non-negative and finite");
        }
        this.distanceEpsilonSq = distanceEpsilon * distanceEpsilon;
        this.angleEpsilonCos = (float) Math.cos(Math.min(angleEpsilonRadians, Math.PI));
    }

    /// Clears cached camera position and mesh revision so the next {@code sortIfNeeded} always re-sorts.
    public void reset() {
        meshRevision = -1L;
        hasLastCamera = false;
    }

    /// Transforms {@code worldCameraPos} into {@code mesh} local space via {@code worldMatrix.invert()} and sorts if needed.
    ///
    /// Returns {@code true} if the sorted index buffer was updated.
    public boolean sortIfNeeded(Mesh3D mesh, Mat4 worldMatrix, Vec3 worldCameraPos) {
        Objects.requireNonNull(mesh);
        Objects.requireNonNull(worldMatrix);
        Objects.requireNonNull(worldCameraPos);
        @Nullable Mat4 inv = worldMatrix.invert();
        Vec3 localCam = inv != null ? inv.transformPoint(worldCameraPos) : worldCameraPos;
        return sortIfNeeded(mesh, localCam);
    }

    /// Sorts {@code mesh}'s triangle indices back-to-front relative to {@code localCameraPos} when the mesh changed
    /// or the camera moved beyond the distance and angular epsilons.
    ///
    /// Returns {@code true} if {@link #sortedIndices()} was rebuilt.
    public boolean sortIfNeeded(Mesh3D mesh, Vec3 localCameraPos) {
        Objects.requireNonNull(mesh);
        Objects.requireNonNull(localCameraPos);

        int count = mesh.indexCount();
        boolean sameMesh = mesh.revisionId() == meshRevision && indexCount == count;
        if (mesh.topology() != GPUTopology.TRIANGLES || count == 0) {
            if (sameMesh) return false;
            ensureCapacity(count, 0);
            for (int i = 0; i < count; i++) {
                sortedIndices[i] = mesh.indexAt(i);
            }
            indexCount = count;
            meshRevision = mesh.revisionId();
            hasLastCamera = true;
            lastCamX = localCameraPos.x();
            lastCamY = localCameraPos.y();
            lastCamZ = localCameraPos.z();
            revision++;
            return true;
        }

        float cx = localCameraPos.x(), cy = localCameraPos.y(), cz = localCameraPos.z();
        if (sameMesh && hasLastCamera && !movedPastEpsilon(mesh, cx, cy, cz)) {
            return false;
        }

        int triCount = count / 3;
        ensureCapacity(count, triCount);
        float[] centroids = mesh.triangleCentroidsRaw();

        for (int t = 0; t < triCount; t++) {
            int co = t * 3;
            float dx = centroids[co] - cx;
            float dy = centroids[co + 1] - cy;
            float dz = centroids[co + 2] - cz;
            float distSq = dx * dx + dy * dy + dz * dz;
            if (!Float.isFinite(distSq)) {
                distSq = Float.MAX_VALUE;
            } else if (distSq <= 0f) {
                distSq = 0f;
            }
            // Bitwise-inverted nonnegative float bits sort descending as signed long (back-to-front).
            sortKeys[t] = ((long) ~Float.floatToRawIntBits(distSq) << 32) | (t & 0xFFFF_FFFFL);
        }

        Arrays.sort(sortKeys, 0, triCount);

        for (int i = 0; i < triCount; i++) {
            int tri = (int) sortKeys[i];
            int src = tri * 3;
            int dst = i * 3;
            sortedIndices[dst] = mesh.indexAt(src);
            sortedIndices[dst + 1] = mesh.indexAt(src + 1);
            sortedIndices[dst + 2] = mesh.indexAt(src + 2);
        }

        indexCount = count;
        meshRevision = mesh.revisionId();
        hasLastCamera = true;
        lastCamX = cx;
        lastCamY = cy;
        lastCamZ = cz;
        revision++;
        return true;
    }

    /// Returns {@code true} when the camera moved farther than either the distance or angular threshold.
    private boolean movedPastEpsilon(Mesh3D mesh, float cx, float cy, float cz) {
        float dx = cx - lastCamX;
        float dy = cy - lastCamY;
        float dz = cz - lastCamZ;
        float movedSq = dx * dx + dy * dy + dz * dz;
        if (movedSq > distanceEpsilonSq) return true;

        Vec3 center = mesh.bounds().center();
        float ax = lastCamX - center.x(), ay = lastCamY - center.y(), az = lastCamZ - center.z();
        float bx = cx - center.x(), by = cy - center.y(), bz = cz - center.z();
        float la = ax * ax + ay * ay + az * az;
        float lb = bx * bx + by * by + bz * bz;
        if (la < 1e-12f || lb < 1e-12f) return movedSq > 0f;
        float cos = (ax * bx + ay * by + az * bz) / (float) Math.sqrt((double) la * lb);
        return cos < angleEpsilonCos;
    }

    /// Grows reusable backing buffers only when needed.
    private void ensureCapacity(int indicesNeeded, int trisNeeded) {
        if (sortedIndices.length < indicesNeeded) {
            sortedIndices = new int[indicesNeeded];
        }
        if (sortKeys.length < trisNeeded) {
            sortKeys = new long[trisNeeded];
        }
    }

    /// Returns the reusable sorted index array. Only elements {@code [0, indexCount())} belong to the latest sort.
    public int[] sortedIndices() {
        return sortedIndices;
    }

    /// Reads one sorted vertex index at {@code i}.
    public int indexAt(int i) {
        Objects.checkIndex(i, indexCount);
        return sortedIndices[i];
    }

    /// Returns the number of valid indices in {@link #sortedIndices()}.
    public int indexCount() {
        return indexCount;
    }

    /// Returns the monotonic revision incremented each time {@link #sortedIndices()} is re-sorted.
    public long revision() {
        return revision;
    }

    /// Bulk-copies the {@link #indexCount()} sorted uint32 indices into {@code dst} at {@code byteOffset}.
    public void copyIndicesTo(MemorySegment dst, long byteOffset) {
        if (indexCount == 0) return;
        MemorySegment.copy(sortedIndices, 0, dst, ValueLayout.JAVA_INT_UNALIGNED, byteOffset, indexCount);
    }
}
