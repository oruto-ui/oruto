package org.glavo.oruto.shader.emit;

import org.jetbrains.annotations.NotNullByDefault;

/// Target GLSL dialect for desktop OpenGL 3.3 Core, OpenGL 4.3 Core, or OpenGL ES 3.0.
@NotNullByDefault
public enum GLSLProfile {
    /// Desktop OpenGL 3.3 Core (`#version 330 core`) with native dual-source blending.
    GLSL_330,
    /// OpenGL ES 3.0 (`#version 300 es`) with `GL_EXT_blend_func_extended` for dual-source stages.
    ESSL_300,
    /// Desktop OpenGL 4.3 Core (`#version 430 core`) supporting compute shaders, SSBOs, and images.
    GLSL_430
}
