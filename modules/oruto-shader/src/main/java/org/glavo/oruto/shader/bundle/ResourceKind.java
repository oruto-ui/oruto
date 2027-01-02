package org.glavo.oruto.shader.bundle;

import org.jetbrains.annotations.NotNullByDefault;

/// Descriptor class in the binding table.
@NotNullByDefault
public enum ResourceKind {
    UNIFORM_BUFFER, SAMPLED_IMAGE, SAMPLER,
    READ_ONLY_STORAGE_BUFFER, STORAGE_BUFFER, STORAGE_IMAGE,
    DEPTH_IMAGE, COMPARISON_SAMPLER
}
