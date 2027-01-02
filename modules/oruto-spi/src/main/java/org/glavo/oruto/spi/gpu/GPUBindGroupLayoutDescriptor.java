package org.glavo.oruto.spi.gpu;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable description of a descriptor set / bind group layout.
@NotNullByDefault
public record GPUBindGroupLayoutDescriptor(
        String label,
        @Unmodifiable List<GPUBindGroupLayoutEntry> entries
) {
    /// Defensively copies entries and enforces unique binding indices.
    public GPUBindGroupLayoutDescriptor {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(entries, "entries");
        entries = List.copyOf(entries);
        var seenBindings = new HashSet<Integer>(entries.size() * 2);
        for (var entry : entries) {
            if (!seenBindings.add(entry.binding())) {
                throw new IllegalArgumentException("Duplicate binding index in layout '" + label + "': "
                        + entry.binding());
            }
        }
    }

    /// Number of {@link GPUBindingType#DYNAMIC_UNIFORM_BUFFER} entries declared by this layout.
    public int dynamicUniformCount() {
        int count = 0;
        for (var entry : entries) {
            if (entry.type() == GPUBindingType.DYNAMIC_UNIFORM_BUFFER) {
                count++;
            }
        }
        return count;
    }

    /// Returns the entry for {@code binding}, or {@code null} when absent.
    public @Nullable GPUBindGroupLayoutEntry entry(int binding) {
        for (var entry : entries) {
            if (entry.binding() == binding) {
                return entry;
            }
        }
        return null;
    }
}
