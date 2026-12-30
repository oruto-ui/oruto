package org.glavo.oruto.widgets.osk;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable multi-layer virtual keyboard layout.
@NotNullByDefault
public record OSKLayout(String id, String defaultLayerId, @Unmodifiable List<OSKLayerSpec> layers) {
    /// Validates layer uniqueness and default layer existence.
    public OSKLayout {
        Objects.requireNonNull(id);
        Objects.requireNonNull(defaultLayerId);
        layers = List.copyOf(layers);
        if (layers.isEmpty()) {
            throw new IllegalArgumentException("Layout must contain at least one layer");
        }
        Map<String, OSKLayerSpec> seen = new LinkedHashMap<>();
        for (var layer : layers) {
            if (seen.put(layer.id(), layer) != null) {
                throw new IllegalArgumentException("Duplicate layer id: " + layer.id());
            }
        }
        if (!seen.containsKey(defaultLayerId)) {
            throw new IllegalArgumentException("Unknown default layer id: " + defaultLayerId);
        }
    }

    /// Looks up a layer by identifier, or returns `null` if absent.
    public @Nullable OSKLayerSpec layer(String layerId) {
        for (var layer : layers) {
            if (layer.id().equals(layerId)) {
                return layer;
            }
        }
        return null;
    }

    /// Returns the default initial layer.
    public OSKLayerSpec defaultLayer() {
        return Objects.requireNonNull(layer(defaultLayerId));
    }
}
