package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;

/// Stable notification identity within a controller.
@NotNullByDefault
@SuppressWarnings("exports")
public record ToastEntry(long id, ToastRequest request) {}
