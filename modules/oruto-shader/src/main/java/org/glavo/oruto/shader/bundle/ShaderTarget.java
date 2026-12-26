package org.glavo.oruto.shader.bundle;

import org.jetbrains.annotations.NotNullByDefault;

/// Stable payload tags in bundle version one.
@NotNullByDefault
@SuppressWarnings("exports")
public enum ShaderTarget {
    HLSL_SM_5_0, SPIRV_1_3, MSL_2_1, WGSL, ESSL_3_0, GLSL_330
}
