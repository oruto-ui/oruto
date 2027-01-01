package org.glavo.oruto.theme;

import org.jetbrains.annotations.NotNullByDefault;

/// Service-provider interface contributing default control skins for neutral theme presets.
///
/// Modules that define default visual skins for controls whose concrete types reside outside
/// {@code oruto-theme} register an implementation via {@code provides org.glavo.oruto.theme.DefaultSkinProvider}.
@NotNullByDefault
public interface DefaultSkinProvider {
    /// Returns the immutable skin registry contributed by this provider.
    SkinRegistry skins();
}
