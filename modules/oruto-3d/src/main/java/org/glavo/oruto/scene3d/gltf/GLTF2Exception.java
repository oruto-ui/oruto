package org.glavo.oruto.scene3d.gltf;

import org.jetbrains.annotations.NotNullByDefault;

/// Checked exception thrown when a glTF 2.0 or GLB asset is malformed, unsupported, violates security constraints,
/// or exceeds configured {@link GLTF2LoadOptions} resource limits.
@NotNullByDefault
public final class GLTF2Exception extends Exception {
    /// Creates an exception describing a glTF 2.0 loading failure.
    public GLTF2Exception(String message) {
        super(message);
    }

    /// Creates an exception describing a glTF 2.0 loading failure with an underlying cause.
    public GLTF2Exception(String message, Throwable cause) {
        super(message, cause);
    }
}
