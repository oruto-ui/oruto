package org.glavo.oruto.widgets.osk;

import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable horizontal row of virtual keycaps.
@NotNullByDefault
public record OSKRowSpec(@Unmodifiable List<OSKKeySpec> keys) {
    /// Copies and validates the key sequence.
    public OSKRowSpec {
        keys = List.copyOf(keys);
        if (keys.isEmpty()) {
            throw new IllegalArgumentException("Keyboard row must contain at least one key");
        }
    }

    /// Convenience factory wrapping varargs key specifications.
    public static OSKRowSpec of(OSKKeySpec... keys) {
        return new OSKRowSpec(List.of(keys));
    }

    /// Sum of width weights across all keys in this row.
    public float totalWeight() {
        float sum = 0f;
        for (var key : keys) {
            sum += key.widthWeight();
        }
        return sum;
    }
}
