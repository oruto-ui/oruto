package org.glavo.oruto.theme.fluent2.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Material and elevation surface families defined by Microsoft Fluent 2 / WinUI 3.
@NotNullByDefault
public enum Fluent2SurfaceKind {
    /// Base window neutral Mica tint (`canvas`).
    MICA,
    /// Secondary tabbed/titlebar Mica Alt neutral tint (`surfaceSubtle`).
    MICA_ALT,
    /// Standard frosted in-app Acrylic card or flyout (`24dp` blur, automatic opaque fallback).
    ACRYLIC_DEFAULT,
    /// Lighter translucent overlay Acrylic (`16dp` blur, automatic opaque fallback).
    ACRYLIC_THIN,
    /// Accent-tinted Acrylic (`24dp` blur, automatic opaque fallback to `accent`).
    ACRYLIC_ACCENT,
    /// Default elevated card surface (`surface` with 1px elevation border).
    CARD,
    /// Subtle secondary card surface (`surfaceSubtle` with subtle hairline border).
    CARD_SECONDARY,
    /// Nested content layer surface (`surfaceElevated` with subtle hairline border).
    LAYER
}
