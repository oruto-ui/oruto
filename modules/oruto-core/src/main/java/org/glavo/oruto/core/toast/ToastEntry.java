package org.glavo.oruto.core.toast;

import org.jetbrains.annotations.*;

/// Stable notification identity within a controller.
@NotNullByDefault
public record ToastEntry(long id, ToastRequest request) {}
