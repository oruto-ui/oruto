package org.glavo.oruto.widgets;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable tile definition placed inside a 2D {@link TileView} topology.
///
/// {@code allowedExits} restricts which cardinal directions may be exited from this tile; by default
/// all four directions are permitted wherever a neighboring tile exists in the topology map.
@NotNullByDefault
public record TileSpec<K>(
        K key,
        TileCoord coord,
        Supplier<? extends WidgetSpec> contentBuilder,
        @Unmodifiable Set<TileDirection> allowedExits
) {
    /// Default set permitting exits in every cardinal direction where a neighbor exists.
    public static final @Unmodifiable Set<TileDirection> ALL_EXITS =
            Set.copyOf(EnumSet.allOf(TileDirection.class));

    /// Validates non-null fields and snapshots {@code allowedExits} into an immutable set.
    public TileSpec {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(coord, "coord");
        Objects.requireNonNull(contentBuilder, "contentBuilder");
        allowedExits = Set.copyOf(Objects.requireNonNull(allowedExits, "allowedExits"));
    }

    /// Creates a tile allowing exits in any cardinal direction that has an adjacent tile.
    public static <K> TileSpec<K> of(K key, TileCoord coord, Supplier<? extends WidgetSpec> contentBuilder) {
        return new TileSpec<>(key, coord, contentBuilder, ALL_EXITS);
    }

    /// Creates a tile restricting exits to the specified {@code allowedExits} subset.
    public static <K> TileSpec<K> of(K key, TileCoord coord, Supplier<? extends WidgetSpec> contentBuilder,
                                     Set<TileDirection> allowedExits) {
        return new TileSpec<>(key, coord, contentBuilder, allowedExits);
    }
}
