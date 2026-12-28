package org.glavo.oruto.shader.ir;

import org.jetbrains.annotations.NotNullByDefault;

/// Separate sampler state.
@NotNullByDefault
public record SamplerBinding(String name, int set, int binding, int hlslRegister) {}
