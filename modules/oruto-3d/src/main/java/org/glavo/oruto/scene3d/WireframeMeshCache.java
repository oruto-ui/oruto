package org.glavo.oruto.scene3d;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.spi.gpu.GPUTopology;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Builds and caches deduplicated {@link GPUTopology#LINES} wireframe meshes derived from triangle {@link Mesh3D}s.
@NotNullByDefault
public final class WireframeMeshCache {
    /// Cache key pairing immutable mesh revision identity with packed sRGB line color.
    private record Key(long meshRevisionId, int argb8) {}

    /// Cached wireframe meshes keyed by source revision and line color.
    private final Map<Key, Mesh3D> cache = new HashMap<>();

    /// Creates an empty wireframe mesh cache.
    public WireframeMeshCache() {}

    /// Returns a cached deduplicated wireframe mesh for {@code source} tinted with {@code lineColor}.
    public Mesh3D getOrBuild(Mesh3D source, Color lineColor) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(lineColor, "lineColor");
        Key key = new Key(source.revisionId(), lineColor.toARGB8());
        @Nullable Mesh3D cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        Mesh3D built = toWireframeMesh(source, lineColor);
        cache.put(key, built);
        return built;
    }

    /// Number of wireframe meshes currently retained in this cache.
    public int size() {
        return cache.size();
    }

    /// Clears all cached wireframe meshes.
    public void clear() {
        cache.clear();
    }

    /// Generates a deduplicated {@link GPUTopology#LINES} mesh containing every unique undirected edge of {@code source}.
    ///
    /// For {@link GPUTopology#LINES} inputs, preserves all source edges tinted with {@code lineColor}.
    public static Mesh3D toWireframeMesh(Mesh3D source, Color lineColor) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(lineColor, "lineColor");

        int vCount = source.vertexCount();
        Mesh3D.Builder builder = Mesh3D.builder(GPUTopology.LINES);
        for (int i = 0; i < vCount; i++) {
            int o = i * Mesh3D.FLOATS_PER_VERTEX;
            Vec3 pos = new Vec3(source.vertexFloat(o), source.vertexFloat(o + 1), source.vertexFloat(o + 2));
            Vec3 nrm = new Vec3(source.vertexFloat(o + 4), source.vertexFloat(o + 5), source.vertexFloat(o + 6));
            float u = source.vertexFloat(o + 8);
            float v = source.vertexFloat(o + 9);
            builder.vertex(pos, nrm, u, v, lineColor);
        }

        int idxCount = source.indexCount();
        if (source.topology() == GPUTopology.LINES) {
            for (int i = 0; i < idxCount; i += 2) {
                builder.line(source.indexAt(i), source.indexAt(i + 1));
            }
            return builder.build();
        }

        Set<Long> seenEdges = new HashSet<>(Math.max(16, idxCount));
        for (int t = 0; t < idxCount; t += 3) {
            int i0 = source.indexAt(t);
            int i1 = source.indexAt(t + 1);
            int i2 = source.indexAt(t + 2);
            addEdge(builder, seenEdges, i0, i1);
            addEdge(builder, seenEdges, i1, i2);
            addEdge(builder, seenEdges, i2, i0);
        }
        return builder.build();
    }

    /// Emits an undirected edge {@code (a, b)} when it has not already been recorded.
    private static void addEdge(Mesh3D.Builder builder, Set<Long> seenEdges, int a, int b) {
        if (a == b) return;
        int lo = Math.min(a, b);
        int hi = Math.max(a, b);
        long key = ((long) lo << 32) | (hi & 0xFFFF_FFFFL);
        if (seenEdges.add(key)) {
            builder.line(lo, hi);
        }
    }
}
