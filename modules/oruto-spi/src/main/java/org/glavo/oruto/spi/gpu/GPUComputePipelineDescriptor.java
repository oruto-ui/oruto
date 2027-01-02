package org.glavo.oruto.spi.gpu;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable description of a programmable compute pipeline.
@NotNullByDefault
public record GPUComputePipelineDescriptor(
        String label,
        GPUShaderProgram computeShader,
        @Unmodifiable List<GPUBindGroupLayout> bindGroupLayouts,
        int workgroupSizeX,
        int workgroupSizeY,
        int workgroupSizeZ
) {
    /// Validates non-null fields, enforces {@link GPUShaderStage#COMPUTE}, validates positive workgroup sizes,
    /// and defensively copies layouts.
    public GPUComputePipelineDescriptor {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(computeShader, "computeShader");
        Objects.requireNonNull(bindGroupLayouts, "bindGroupLayouts");
        bindGroupLayouts = List.copyOf(bindGroupLayouts);
        if (computeShader.stage() != GPUShaderStage.COMPUTE) {
            throw new IllegalArgumentException(
                    "computeShader stage must be COMPUTE, got " + computeShader.stage());
        }
        if (workgroupSizeX < 1 || workgroupSizeY < 1 || workgroupSizeZ < 1) {
            throw new IllegalArgumentException(
                    "Workgroup sizes must be >= 1, got ("
                            + workgroupSizeX + ", " + workgroupSizeY + ", " + workgroupSizeZ + ")");
        }
    }

    /// Convenience constructor defaulting the workgroup size to {@code (1, 1, 1)}.
    public GPUComputePipelineDescriptor(
            String label,
            GPUShaderProgram computeShader,
            @Unmodifiable List<GPUBindGroupLayout> bindGroupLayouts
    ) {
        this(label, computeShader, bindGroupLayouts, 1, 1, 1);
    }

    /// Computes a deterministic SHA-256 hex cache key covering the compute shader key, entry point,
    /// workgroup size, and bind-group layouts.
    public String stateCacheKey() {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        updateString(digest, computeShader.cacheKey());
        updateString(digest, computeShader.entryPoint());
        updateInt(digest, workgroupSizeX);
        updateInt(digest, workgroupSizeY);
        updateInt(digest, workgroupSizeZ);
        updateInt(digest, bindGroupLayouts.size());
        for (var groupLayout : bindGroupLayouts) {
            var entries = groupLayout.descriptor().entries();
            updateInt(digest, entries.size());
            for (var entry : entries) {
                updateInt(digest, entry.binding());
                updateInt(digest, entry.stageMask());
                updateInt(digest, entry.type().ordinal());
                updateString(digest, entry.name());
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /// Feeds a big-endian 32-bit integer into {@code digest}.
    private static void updateInt(MessageDigest digest, int value) {
        digest.update((byte) (value >>> 24));
        digest.update((byte) (value >>> 16));
        digest.update((byte) (value >>> 8));
        digest.update((byte) value);
    }

    /// Feeds a length-prefixed UTF-8 string into {@code digest}.
    private static void updateString(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        updateInt(digest, bytes.length);
        digest.update(bytes);
    }
}
