package org.glavo.oruto.scene3d.mesh;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.spi.gpu.GpuTopology;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import org.jetbrains.annotations.NotNullByDefault;

/// Pure-Java Wavefront {@code .obj} mesh parser supporting {@code v}, {@code vt}, {@code vn},
/// negative relative indices, and fan triangulation for convex N-gons.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ObjLoader {
    /// Static utility class.
    private ObjLoader() {}

    /// Parses Wavefront {@code .obj} source text into an immutable {@link Mesh3d}.
    public static Mesh3d parse(String objSource) {
        try {
            return parse(new StringReader(objSource));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /// Parses Wavefront {@code .obj} geometry from a {@link Reader}.
    public static Mesh3d parse(Reader reader) throws IOException {
        var positions = new ArrayList<Vec3>();
        var uvs = new ArrayList<float[]>();
        var normals = new ArrayList<Vec3>();
        var builder = Mesh3d.builder(GpuTopology.TRIANGLES);
        var dedup = new HashMap<FaceKey, Integer>();
        boolean hasAnyFace = false;
        boolean hasAllNormals = true;

        try (var br = reader instanceof BufferedReader b ? b : new BufferedReader(reader)) {
            String line;
            while ((line = br.readLine()) != null) {
                int comment = line.indexOf('#');
                if (comment >= 0) line = line.substring(0, comment);
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                String[] parts = trimmed.split("\\s+");
                switch (parts[0]) {
                    case "v" -> {
                        if (parts.length < 4) throw new IllegalArgumentException("Invalid OBJ vertex: " + trimmed);
                        positions.add(new Vec3(
                                Float.parseFloat(parts[1]),
                                Float.parseFloat(parts[2]),
                                Float.parseFloat(parts[3])));
                    }
                    case "vt" -> {
                        if (parts.length < 3) throw new IllegalArgumentException("Invalid OBJ texcoord: " + trimmed);
                        uvs.add(new float[] {Float.parseFloat(parts[1]), Float.parseFloat(parts[2])});
                    }
                    case "vn" -> {
                        if (parts.length < 4) throw new IllegalArgumentException("Invalid OBJ normal: " + trimmed);
                        normals.add(new Vec3(
                                Float.parseFloat(parts[1]),
                                Float.parseFloat(parts[2]),
                                Float.parseFloat(parts[3])).normalized());
                    }
                    case "f" -> {
                        if (parts.length < 4) continue;
                        hasAnyFace = true;
                        int n = parts.length - 1;
                        int[] faceVerts = new int[n];
                        for (int i = 0; i < n; i++) {
                            FaceKey key = parseFaceVertex(parts[i + 1], positions.size(), uvs.size(), normals.size());
                            if (key.vn() < 0) hasAllNormals = false;
                            Integer existing = dedup.get(key);
                            if (existing != null) {
                                faceVerts[i] = existing;
                            } else {
                                Vec3 pos = positions.get(key.v());
                                float u = 0f, v = 0f;
                                if (key.vt() >= 0) {
                                    float[] uv = uvs.get(key.vt());
                                    u = uv[0];
                                    v = 1f - uv[1];
                                }
                                Vec3 nrm = key.vn() >= 0 ? normals.get(key.vn()) : Vec3.UNIT_Y;
                                int idx = builder.vertex(pos, nrm, u, v, Color.WHITE);
                                dedup.put(key, idx);
                                faceVerts[i] = idx;
                            }
                        }
                        for (int i = 1; i + 1 < n; i++) {
                            builder.triangle(faceVerts[0], faceVerts[i], faceVerts[i + 1]);
                        }
                    }
                    default -> {
                        // Ignore unsupported directives (o, g, s, usemtl, mtllib, etc.).
                    }
                }
            }
        }
        if (hasAnyFace && !hasAllNormals) {
            builder.recomputeSmoothNormals();
        }
        return builder.build();
    }

    /// Parses a single {@code v}, {@code v/vt}, {@code v//vn}, or {@code v/vt/vn} token with negative-index support.
    private static FaceKey parseFaceVertex(String token, int posCount, int uvCount, int nrmCount) {
        String[] idx = token.split("/", -1);
        int v = resolveIndex(idx[0], posCount);
        int vt = (idx.length > 1 && !idx[1].isEmpty()) ? resolveIndex(idx[1], uvCount) : -1;
        int vn = (idx.length > 2 && !idx[2].isEmpty()) ? resolveIndex(idx[2], nrmCount) : -1;
        return new FaceKey(v, vt, vn);
    }

    /// Resolves 1-based positive or negative relative OBJ index into a 0-based index.
    private static int resolveIndex(String raw, int size) {
        int parsed = Integer.parseInt(raw);
        int zeroBased = parsed > 0 ? parsed - 1 : size + parsed;
        if (zeroBased < 0 || zeroBased >= size) {
            throw new IllegalArgumentException("OBJ index out of bounds: " + raw + " (size=" + size + ")");
        }
        return zeroBased;
    }

    /// Deduplication tuple for OBJ face corner attribute combinations.
    @NotNullByDefault
    private record FaceKey(int v, int vt, int vn) {}
}
