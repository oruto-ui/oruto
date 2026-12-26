package org.glavo.oruto.shader.ir;

import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;

/// Stage output or render target.
@NotNullByDefault
@SuppressWarnings("exports")
public record StageOutput(String name,
        ShaderType type,
        @Nullable ShaderBuiltIn builtIn,
        int location,
        String semanticName,
        int semanticIndex,
        boolean flat,
        boolean perInstance,
        int blendIndex) {
    public StageOutput(String name, ShaderType type, @Nullable ShaderBuiltIn builtIn, int location,
                       String semanticName, int semanticIndex, boolean flat, boolean perInstance) {
        this(name, type, builtIn, location, semanticName, semanticIndex, flat, perInstance, 0);
    }

    public StageOutput {
        if (blendIndex != 0 && (blendIndex != 1 || builtIn != ShaderBuiltIn.FRAG_COLOR || location != 0))
            throw new IllegalArgumentException("Expected secondary fragment color at location zero");
    }
}
