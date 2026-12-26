package org.glavo.oruto.gpu.gl;

import org.jetbrains.annotations.NotNullByDefault;

/// OpenGL API dialect selected for a backend instance.
@NotNullByDefault
@SuppressWarnings("exports")
public enum GlApi {
    /// Desktop OpenGL 3.3 Core Profile (`#version 330 core`).
    OPENGL_3_3,
    /// OpenGL ES 3.0 (`#version 300 es`).
    GLES_3_0
}
