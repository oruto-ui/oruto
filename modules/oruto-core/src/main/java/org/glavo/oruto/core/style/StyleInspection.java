package org.glavo.oruto.core.style;

import org.jetbrains.annotations.NotNullByDefault;

/// Cached cascade and transition values at the most recent style resolution.
@SuppressWarnings("exports")
@NotNullByDefault
public record StyleInspection(StyleKey<?> key, StyleOrigin origin, boolean dynamic, boolean animating,
                              Object targetValue, Object presentedValue) {}
