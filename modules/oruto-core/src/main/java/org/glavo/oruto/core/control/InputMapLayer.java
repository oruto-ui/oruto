package org.glavo.oruto.core.control;

import org.jetbrains.annotations.NotNullByDefault;

/// Precedence layers consulted when resolving a control {@link InputMap} binding.
@NotNullByDefault
public enum InputMapLayer {
    /// Highest precedence: application or user customization attached to a control.
    USER_OVERRIDE,
    /// Middle precedence: platform or editor preset resolved from {@link KeymapPreset#KEY}.
    PLATFORM_PRESET,
    /// Lowest precedence: built-in control defaults.
    CONTROL_DEFAULT
}
