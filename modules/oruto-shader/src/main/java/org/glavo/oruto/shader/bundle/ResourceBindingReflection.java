package org.glavo.oruto.shader.bundle;

import org.glavo.oruto.shader.ir.*;
import org.jetbrains.annotations.NotNullByDefault;

/// Portable descriptor and its corresponding Direct3D register.
@NotNullByDefault
@SuppressWarnings("exports")
public record ResourceBindingReflection(String name, ResourceKind kind, int set, int binding, int hlslRegister) {}
