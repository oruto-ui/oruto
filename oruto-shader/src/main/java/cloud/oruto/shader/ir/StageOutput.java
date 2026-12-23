package cloud.oruto.shader.ir;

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
        boolean perInstance) {}
