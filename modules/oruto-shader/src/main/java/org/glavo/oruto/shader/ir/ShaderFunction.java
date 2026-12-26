package org.glavo.oruto.shader.ir;

import java.util.List;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;

/// Entry or helper. A null stage denotes a helper and a null result denotes void.
@NotNullByDefault
@SuppressWarnings("exports")
public record ShaderFunction(String name,
        @Nullable ShaderStage stage,
        @Unmodifiable List<Parameter> parameters,
        @Nullable ShaderType returnType,
        @Unmodifiable List<StageInput> inputs,
        @Unmodifiable List<StageOutput> outputs,
        @Unmodifiable List<Stmt> body) {
    /// Takes a snapshot in declaration order.
    public ShaderFunction {
        parameters = List.copyOf(parameters);
        inputs = List.copyOf(inputs);
        outputs = List.copyOf(outputs);
        body = List.copyOf(body);
    }
}
