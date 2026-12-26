package org.glavo.oruto.shader.ir;

import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;

/// Stage input or hardware built-in.
@NotNullByDefault
@SuppressWarnings("exports")
public record StageInput(String name,
        ShaderType type,
        @Nullable ShaderBuiltIn builtIn,
        int location,
        String semanticName,
        int semanticIndex,
        boolean flat,
        boolean perInstance) {}
