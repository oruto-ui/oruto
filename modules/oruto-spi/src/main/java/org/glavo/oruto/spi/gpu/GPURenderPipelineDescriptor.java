package org.glavo.oruto.spi.gpu;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable description of a programmable graphics pipeline.
/// Depth-only passes (for example shadow maps) omit {@code fragmentShader} and supply empty {@code colorFormats}
/// together with a {@link GPUTextureFormat#DEPTH32_FLOAT} {@code depthFormat}.
@NotNullByDefault
public record GPURenderPipelineDescriptor(
        String label,
        GPUShaderProgram vertexShader,
        @Nullable GPUShaderProgram fragmentShader,
        @Unmodifiable List<GPUVertexBufferLayout> vertexLayouts,
        @Unmodifiable List<GPUBindGroupLayout> bindGroupLayouts,
        GPUTopology topology,
        GPUCullMode cullMode,
        GPUDepthState depthState,
        @Unmodifiable List<GPUTextureFormat> colorFormats,
        @Nullable GPUTextureFormat depthFormat,
        GPUBlendState blendState
) {
    /// Validates shader stage pairings, depth-only rules, attachment formats, and unique vertex locations.
    public GPURenderPipelineDescriptor {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(vertexShader, "vertexShader");
        Objects.requireNonNull(vertexLayouts, "vertexLayouts");
        Objects.requireNonNull(bindGroupLayouts, "bindGroupLayouts");
        Objects.requireNonNull(topology, "topology");
        Objects.requireNonNull(cullMode, "cullMode");
        Objects.requireNonNull(depthState, "depthState");
        Objects.requireNonNull(colorFormats, "colorFormats");
        Objects.requireNonNull(blendState, "blendState");

        vertexLayouts = List.copyOf(vertexLayouts);
        bindGroupLayouts = List.copyOf(bindGroupLayouts);
        colorFormats = List.copyOf(colorFormats);

        if (vertexShader.stage() != GPUShaderStage.VERTEX) {
            throw new IllegalArgumentException("vertexShader stage must be VERTEX, got " + vertexShader.stage());
        }
        if (fragmentShader != null && fragmentShader.stage() != GPUShaderStage.FRAGMENT) {
            throw new IllegalArgumentException("fragmentShader stage must be FRAGMENT, got " + fragmentShader.stage());
        }
        if (fragmentShader == null) {
            if (!colorFormats.isEmpty()) {
                throw new IllegalArgumentException("Depth-only pipeline (null fragmentShader) must have empty colorFormats");
            }
            if (depthFormat == null) {
                throw new IllegalArgumentException("Depth-only pipeline (null fragmentShader) requires a depthFormat");
            }
        }
        if (colorFormats.isEmpty() && depthFormat == null) {
            throw new IllegalArgumentException("Pipeline must declare at least one color format or a depth format");
        }
        for (var format : colorFormats) {
            if (format == GPUTextureFormat.DEPTH32_FLOAT) {
                throw new IllegalArgumentException("colorFormats must not contain DEPTH32_FLOAT");
            }
        }
        if (depthFormat != null && depthFormat != GPUTextureFormat.DEPTH32_FLOAT) {
            throw new IllegalArgumentException("depthFormat must be DEPTH32_FLOAT, got " + depthFormat);
        }
        if ((depthState.testEnabled() || depthState.writeEnabled()) && depthFormat == null) {
            throw new IllegalArgumentException("Depth test or write requires a non-null depthFormat");
        }
        var seenLocations = new HashSet<Integer>();
        for (var layout : vertexLayouts) {
            for (var attr : layout.attributes()) {
                if (!seenLocations.add(attr.location())) {
                    throw new IllegalArgumentException(
                            "Duplicate vertex attribute location across vertexLayouts: " + attr.location());
                }
            }
        }
    }

    /// Computes a deterministic SHA-256 hex cache key covering shader cache keys, layouts, and fixed-function state.
    public String stateCacheKey() {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        updateString(digest, vertexShader.cacheKey());
        updateString(digest, vertexShader.entryPoint());
        if (fragmentShader != null) {
            updateInt(digest, 1);
            updateString(digest, fragmentShader.cacheKey());
            updateString(digest, fragmentShader.entryPoint());
        } else {
            updateInt(digest, 0);
        }
        updateInt(digest, vertexLayouts.size());
        for (var layout : vertexLayouts) {
            updateInt(digest, layout.strideBytes());
            updateInt(digest, layout.stepMode().ordinal());
            updateInt(digest, layout.attributes().size());
            for (var attr : layout.attributes()) {
                updateInt(digest, attr.location());
                updateInt(digest, attr.offsetBytes());
                updateInt(digest, attr.format().ordinal());
                updateString(digest, attr.semanticName());
                updateInt(digest, attr.semanticIndex());
            }
        }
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
        updateInt(digest, topology.ordinal());
        updateInt(digest, cullMode.ordinal());
        updateInt(digest, depthState.testEnabled() ? 1 : 0);
        updateInt(digest, depthState.writeEnabled() ? 1 : 0);
        updateInt(digest, depthState.compareOp().ordinal());
        updateInt(digest, colorFormats.size());
        for (var format : colorFormats) {
            updateInt(digest, format.ordinal());
        }
        updateInt(digest, depthFormat == null ? -1 : depthFormat.ordinal());
        updateInt(digest, blendState.ordinal());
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
