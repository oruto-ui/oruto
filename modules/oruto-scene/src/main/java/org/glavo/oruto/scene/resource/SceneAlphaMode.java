package org.glavo.oruto.scene.resource;

import org.jetbrains.annotations.NotNullByDefault;

/// Alpha storage convention shared across software and GPU renderers.
@NotNullByDefault
public enum SceneAlphaMode {
    /// Ignore stored alpha and treat pixels as fully opaque.
    OPAQUE,
    /// Encoded color channels are premultiplied by alpha.
    PREMULTIPLIED,
    /// Encoded color channels are independent of alpha.
    STRAIGHT
}
