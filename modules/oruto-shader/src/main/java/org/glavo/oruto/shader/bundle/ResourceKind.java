package org.glavo.oruto.shader.bundle;

import org.jetbrains.annotations.NotNullByDefault;

/// Descriptor class in the binding table.
@NotNullByDefault
@SuppressWarnings("exports")
public enum ResourceKind {
    UNIFORM_BUFFER, SAMPLED_IMAGE, SAMPLER
}
