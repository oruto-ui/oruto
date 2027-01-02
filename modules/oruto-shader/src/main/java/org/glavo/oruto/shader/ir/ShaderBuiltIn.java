package org.glavo.oruto.shader.ir;

import org.jetbrains.annotations.NotNullByDefault;

/// System-provided stage interface semantic.
@NotNullByDefault
public enum ShaderBuiltIn {
    VERTEX_INDEX, POSITION, FRAG_COORD, FRAG_COLOR,
    GLOBAL_INVOCATION_ID, LOCAL_INVOCATION_ID, WORKGROUP_ID, LOCAL_INVOCATION_INDEX
}
