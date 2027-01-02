package org.glavo.oruto.spi.gpu;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable compiled shader stage carrying target-indexed binary or source payloads.
@NotNullByDefault
public record GPUShaderProgram(
        String label,
        String cacheKey,
        GPUShaderStage stage,
        String entryPoint,
        @Unmodifiable Map<GPUShaderFormat, byte @Unmodifiable []> payloads
) {
    /// Defensively copies the payload map and every payload array, rejecting blank identifiers or empty payloads.
    public GPUShaderProgram {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(cacheKey, "cacheKey");
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(entryPoint, "entryPoint");
        Objects.requireNonNull(payloads, "payloads");
        if (label.isBlank()) {
            throw new IllegalArgumentException("Shader label must not be blank");
        }
        if (cacheKey.isBlank()) {
            throw new IllegalArgumentException("Shader cacheKey must not be blank");
        }
        if (entryPoint.isBlank()) {
            throw new IllegalArgumentException("Shader entryPoint must not be blank");
        }
        if (payloads.isEmpty()) {
            throw new IllegalArgumentException("Shader payloads must not be empty");
        }
        var copy = new EnumMap<GPUShaderFormat, byte[]>(GPUShaderFormat.class);
        for (var entry : payloads.entrySet()) {
            @Nullable GPUShaderFormat format = entry.getKey();
            byte @Nullable [] bytes = entry.getValue();
            if (format == null) {
                throw new NullPointerException("Shader format key must not be null");
            }
            if (bytes == null) {
                throw new NullPointerException("Shader payload for " + format + " must not be null");
            }
            if (bytes.length == 0) {
                throw new IllegalArgumentException("Shader payload for " + format + " must not be empty");
            }
            copy.put(format, bytes.clone());
        }
        payloads = Collections.unmodifiableMap(copy);
    }

    /// Returns whether this program contains a payload for {@code format}.
    public boolean hasPayload(GPUShaderFormat format) {
        Objects.requireNonNull(format, "format");
        return payloads.containsKey(format);
    }

    /// Returns a defensive copy of the payload for {@code format}, or {@code null} when absent.
    public byte @Nullable [] payload(GPUShaderFormat format) {
        Objects.requireNonNull(format, "format");
        byte @Nullable [] bytes = payloads.get(format);
        return bytes == null ? null : bytes.clone();
    }

    /// Compares metadata and payload contents byte-for-byte.
    @Override
    public boolean equals(@Nullable Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof GPUShaderProgram other)) return false;
        if (!label.equals(other.label)
                || !cacheKey.equals(other.cacheKey)
                || stage != other.stage
                || !entryPoint.equals(other.entryPoint)
                || payloads.size() != other.payloads.size()) {
            return false;
        }
        for (var entry : payloads.entrySet()) {
            byte @Nullable [] otherBytes = other.payloads.get(entry.getKey());
            if (otherBytes == null || !Arrays.equals(entry.getValue(), otherBytes)) {
                return false;
            }
        }
        return true;
    }

    /// Computes a content-based hash code consistent with {@link #equals(Object)}.
    @Override
    public int hashCode() {
        int result = Objects.hash(label, cacheKey, stage, entryPoint);
        int mapHash = 0;
        for (var entry : payloads.entrySet()) {
            mapHash += entry.getKey().hashCode() ^ Arrays.hashCode(entry.getValue());
        }
        return 31 * result + mapHash;
    }
}
