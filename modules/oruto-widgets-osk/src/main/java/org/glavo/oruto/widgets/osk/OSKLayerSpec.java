package org.glavo.oruto.widgets.osk;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Named layer of rows inside an {@link OSKLayout}.
@NotNullByDefault
public record OSKLayerSpec(String id, @Unmodifiable List<OSKRowSpec> rows) {
    /// Validates the layer identifier and copies the rows.
    public OSKLayerSpec {
        Objects.requireNonNull(id);
        if (id.isBlank()) {
            throw new IllegalArgumentException("Layer id must not be blank");
        }
        rows = List.copyOf(rows);
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("Layer must contain at least one row");
        }
    }

    /// Convenience factory wrapping varargs rows.
    public static OSKLayerSpec of(String id, OSKRowSpec... rows) {
        return new OSKLayerSpec(id, List.of(rows));
    }
}
