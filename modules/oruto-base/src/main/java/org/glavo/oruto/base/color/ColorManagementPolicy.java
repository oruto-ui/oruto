package org.glavo.oruto.base.color;

import org.jetbrains.annotations.NotNullByDefault;

/// Policy governing color-space gamut mapping and HDR tone mapping at output resolution.
@NotNullByDefault
public enum ColorManagementPolicy {
    /// Applies automatic HDR tone mapping and gamut mapping to match the active display target.
    MANAGED,
    /// Passes numeric channel values straight through without gamut or tone transforms.
    EXACT_BYPASS
}
