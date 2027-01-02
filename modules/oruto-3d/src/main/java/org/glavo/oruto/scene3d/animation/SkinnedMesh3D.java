package org.glavo.oruto.scene3d.animation;

import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable linear-blend vertex skinning payload binding a rest-pose {@link Mesh3D} to a {@link Skeleton3D}.
///
/// Each vertex stores up to 4 joint indices and normalized influence weights.
@NotNullByDefault
public final class SkinnedMesh3D {
    /// Rest-pose mesh geometry before skeletal deformation.
    private final Mesh3D restMesh;
    /// Skeleton providing ordered joint node identifiers and inverse-bind matrices.
    private final Skeleton3D skeleton;
    /// Packed 4 joint indices per vertex ({@code 4 * vertexCount}).
    private final int @Unmodifiable [] jointIndices4;
    /// Packed normalized 4 joint weights per vertex ({@code 4 * vertexCount}).
    private final float @Unmodifiable [] jointWeights4;

    /// Validates influence arrays, copies them defensively, and normalizes positive weight rows to sum to {@code 1}.
    public SkinnedMesh3D(Mesh3D restMesh, Skeleton3D skeleton, int[] jointIndices4, float[] jointWeights4) {
        this.restMesh = Objects.requireNonNull(restMesh, "restMesh");
        this.skeleton = Objects.requireNonNull(skeleton, "skeleton");
        Objects.requireNonNull(jointIndices4, "jointIndices4");
        Objects.requireNonNull(jointWeights4, "jointWeights4");
        int vertexCount = restMesh.vertexCount();
        int expected = Math.multiplyExact(vertexCount, 4);
        if (jointIndices4.length != expected) {
            throw new IllegalArgumentException(
                    "jointIndices4 length (" + jointIndices4.length + ") must equal vertexCount * 4 (" + expected + ")");
        }
        if (jointWeights4.length != expected) {
            throw new IllegalArgumentException(
                    "jointWeights4 length (" + jointWeights4.length + ") must equal vertexCount * 4 (" + expected + ")");
        }

        int jointCount = skeleton.jointCount();
        int[] indicesCopy = jointIndices4.clone();
        float[] weightsCopy = jointWeights4.clone();
        for (int v = 0; v < vertexCount; v++) {
            int base = v * 4;
            float sum = 0f;
            for (int k = 0; k < 4; k++) {
                int j = indicesCopy[base + k];
                if (j < 0 || j >= jointCount) {
                    throw new IllegalArgumentException(
                            "Joint index out of bounds at vertex " + v + " slot " + k + ": " + j
                                    + " (jointCount=" + jointCount + ")");
                }
                float w = weightsCopy[base + k];
                if (!Float.isFinite(w) || w < 0f) {
                    w = 0f;
                    weightsCopy[base + k] = 0f;
                }
                sum += w;
            }
            if (sum > 0f) {
                float inv = 1f / sum;
                weightsCopy[base] *= inv;
                weightsCopy[base + 1] *= inv;
                weightsCopy[base + 2] *= inv;
                weightsCopy[base + 3] *= inv;
            }
        }
        this.jointIndices4 = indicesCopy;
        this.jointWeights4 = weightsCopy;
    }

    /// Rest-pose geometry prior to skin deformation.
    public Mesh3D restMesh() {
        return restMesh;
    }

    /// Skeleton associated with this skinned mesh.
    public Skeleton3D skeleton() {
        return skeleton;
    }

    /// Returns a defensive copy of the packed {@code 4 * vertexCount} joint indices.
    public int[] copyJointIndices4() {
        return jointIndices4.clone();
    }

    /// Returns a defensive copy of the packed normalized {@code 4 * vertexCount} joint weights.
    public float[] copyJointWeights4() {
        return jointWeights4.clone();
    }

    /// Evaluates CPU linear-blend skinning using resolved world matrices and returns a new deformed {@link Mesh3D}.
    ///
    /// Joint skinning matrices are computed as {@code inverse(meshWorldMatrix) * jointWorld * inverseBindMatrix},
    /// falling back to identity when {@code meshWorldMatrix} is singular or a joint ID is absent from the map.
    /// UVs, vertex colors, indices, and topology are preserved unchanged.
    public Mesh3D deform(Map<String, Mat4> worldMatricesByNodeId, Mat4 meshWorldMatrix) {
        Objects.requireNonNull(worldMatricesByNodeId, "worldMatricesByNodeId");
        Objects.requireNonNull(meshWorldMatrix, "meshWorldMatrix");

        @Nullable Mat4 inv = meshWorldMatrix.invert();
        Mat4 meshInv = inv != null ? inv : Mat4.IDENTITY;

        int jointCount = skeleton.jointCount();
        // Pack upper 3x4 rows of each skin matrix into a flat float buffer for cache-friendly blending.
        float[] skinRows = new float[jointCount * 12];
        for (int j = 0; j < jointCount; j++) {
            String jointId = skeleton.jointNodeIds().get(j);
            Mat4 jointWorld = worldMatricesByNodeId.getOrDefault(jointId, Mat4.IDENTITY);
            Mat4 skin = meshInv.multiply(jointWorld).multiply(skeleton.inverseBindMatrices().get(j));
            int s = j * 12;
            skinRows[s] = skin.m00;
            skinRows[s + 1] = skin.m01;
            skinRows[s + 2] = skin.m02;
            skinRows[s + 3] = skin.m03;
            skinRows[s + 4] = skin.m10;
            skinRows[s + 5] = skin.m11;
            skinRows[s + 6] = skin.m12;
            skinRows[s + 7] = skin.m13;
            skinRows[s + 8] = skin.m20;
            skinRows[s + 9] = skin.m21;
            skinRows[s + 10] = skin.m22;
            skinRows[s + 11] = skin.m23;
        }

        float[] outVerts = restMesh.vertexData();
        int vertexCount = restMesh.vertexCount();
        for (int v = 0; v < vertexCount; v++) {
            int jb = v * 4;
            float w0 = jointWeights4[jb];
            float w1 = jointWeights4[jb + 1];
            float w2 = jointWeights4[jb + 2];
            float w3 = jointWeights4[jb + 3];
            float wSum = w0 + w1 + w2 + w3;
            if (wSum <= 0f) {
                continue;
            }

            int s0 = jointIndices4[jb] * 12;
            int s1 = jointIndices4[jb + 1] * 12;
            int s2 = jointIndices4[jb + 2] * 12;
            int s3 = jointIndices4[jb + 3] * 12;

            float m00 = w0 * skinRows[s0] + w1 * skinRows[s1] + w2 * skinRows[s2] + w3 * skinRows[s3];
            float m01 = w0 * skinRows[s0 + 1] + w1 * skinRows[s1 + 1] + w2 * skinRows[s2 + 1] + w3 * skinRows[s3 + 1];
            float m02 = w0 * skinRows[s0 + 2] + w1 * skinRows[s1 + 2] + w2 * skinRows[s2 + 2] + w3 * skinRows[s3 + 2];
            float m03 = w0 * skinRows[s0 + 3] + w1 * skinRows[s1 + 3] + w2 * skinRows[s2 + 3] + w3 * skinRows[s3 + 3];

            float m10 = w0 * skinRows[s0 + 4] + w1 * skinRows[s1 + 4] + w2 * skinRows[s2 + 4] + w3 * skinRows[s3 + 4];
            float m11 = w0 * skinRows[s0 + 5] + w1 * skinRows[s1 + 5] + w2 * skinRows[s2 + 5] + w3 * skinRows[s3 + 5];
            float m12 = w0 * skinRows[s0 + 6] + w1 * skinRows[s1 + 6] + w2 * skinRows[s2 + 6] + w3 * skinRows[s3 + 6];
            float m13 = w0 * skinRows[s0 + 7] + w1 * skinRows[s1 + 7] + w2 * skinRows[s2 + 7] + w3 * skinRows[s3 + 7];

            float m20 = w0 * skinRows[s0 + 8] + w1 * skinRows[s1 + 8] + w2 * skinRows[s2 + 8] + w3 * skinRows[s3 + 8];
            float m21 = w0 * skinRows[s0 + 9] + w1 * skinRows[s1 + 9] + w2 * skinRows[s2 + 9] + w3 * skinRows[s3 + 9];
            float m22 = w0 * skinRows[s0 + 10] + w1 * skinRows[s1 + 10] + w2 * skinRows[s2 + 10] + w3 * skinRows[s3 + 10];
            float m23 = w0 * skinRows[s0 + 11] + w1 * skinRows[s1 + 11] + w2 * skinRows[s2 + 11] + w3 * skinRows[s3 + 11];

            int vo = v * Mesh3D.FLOATS_PER_VERTEX;
            float px = outVerts[vo];
            float py = outVerts[vo + 1];
            float pz = outVerts[vo + 2];
            outVerts[vo] = m00 * px + m01 * py + m02 * pz + m03;
            outVerts[vo + 1] = m10 * px + m11 * py + m12 * pz + m13;
            outVerts[vo + 2] = m20 * px + m21 * py + m22 * pz + m23;
            outVerts[vo + 3] = 1f;

            float nx = outVerts[vo + 4];
            float ny = outVerts[vo + 5];
            float nz = outVerts[vo + 6];
            float tnx = m00 * nx + m01 * ny + m02 * nz;
            float tny = m10 * nx + m11 * ny + m12 * nz;
            float tnz = m20 * nx + m21 * ny + m22 * nz;
            float lenSq = tnx * tnx + tny * tny + tnz * tnz;
            if (lenSq > 1e-12f && Float.isFinite(lenSq)) {
                float invLen = 1f / (float) Math.sqrt(lenSq);
                outVerts[vo + 4] = tnx * invLen;
                outVerts[vo + 5] = tny * invLen;
                outVerts[vo + 6] = tnz * invLen;
            }
            outVerts[vo + 7] = 0f;
        }
        return Mesh3D.ofRaw(outVerts, restMesh.indices(), restMesh.topology());
    }
}
