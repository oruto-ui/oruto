package org.glavo.oruto.core.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Immutable UI description that materializes a fresh retained {@link Widget} on every invocation.
/// Structural immutability does not imply concurrent multi-mount safety if the spec captures a
/// single-target controller.
@NotNullByDefault
public non-sealed interface WidgetSpec extends WidgetSource {
}
