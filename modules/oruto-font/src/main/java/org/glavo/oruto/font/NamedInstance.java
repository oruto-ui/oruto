package org.glavo.oruto.font;

import org.jetbrains.annotations.*;
import java.util.*;

/// Named design position in fvar axis order.
@SuppressWarnings("exports")
@NotNullByDefault
public record NamedInstance(int subfamilyNameId, @Nullable Integer postScriptNameId, float @Unmodifiable [] coordinates) {
    /// Copies all coordinates.
    public NamedInstance { coordinates = coordinates.clone(); }
    /// Returns a defensive snapshot.
    @Override public float @Unmodifiable [] coordinates() { return coordinates.clone(); }
    /// Compares names and axis values.
    @Override public boolean equals(@Nullable Object other) {
        return other instanceof NamedInstance n && subfamilyNameId == n.subfamilyNameId
                && Objects.equals(postScriptNameId, n.postScriptNameId) && Arrays.equals(coordinates, n.coordinates);
    }
    /// Hashes the design position and names.
    @Override public int hashCode() { return Objects.hash(subfamilyNameId, postScriptNameId, Arrays.hashCode(coordinates)); }
}
