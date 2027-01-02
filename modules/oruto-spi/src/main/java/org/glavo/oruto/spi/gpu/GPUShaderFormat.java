package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Target shader binary or source representation carried inside a {@link GPUShaderProgram}.
@NotNullByDefault
public enum GPUShaderFormat {
    /// SPIR-V 1.3 binary bytecode for Vulkan.
    SPIRV_1_3,
    /// Direct3D Shader Model 5.0 DXBC bytecode.
    DXBC_5_0,
    /// HLSL Shader Model 5.0 source text.
    HLSL_SM_5_0,
    /// Metal Shading Language 2.1 source text.
    MSL_2_1,
    /// WebGPU Shading Language source text.
    WGSL,
    /// OpenGL 3.3 Core GLSL source text.
    GLSL_330,
    /// OpenGL 4.3 Core GLSL source text.
    GLSL_430,
    /// OpenGL ES 3.0 / WebGL2 ESSL source text.
    ESSL_3_0
}
