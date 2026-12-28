package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;

/// Stable notification identity within a controller.
@NotNullByDefault
public record ToastEntry(long id, ToastRequest request) {}
