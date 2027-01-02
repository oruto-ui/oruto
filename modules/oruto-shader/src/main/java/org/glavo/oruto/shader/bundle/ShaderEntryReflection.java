package org.glavo.oruto.shader.bundle;

import org.glavo.oruto.shader.ir.*;
import java.util.List;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.NotNullByDefault;

/// Complete host binding contract for one named entry.
@NotNullByDefault
public record ShaderEntryReflection(String name,
        ShaderStage stage,
        int uniformSizeBytes,
        @Unmodifiable List<UniformFieldReflection> uniforms,
        @Unmodifiable List<ResourceBindingReflection> bindings,
        @Unmodifiable List<VertexAttributeReflection> vertexInputs) {
    /// Takes a snapshot in declaration order.
    public ShaderEntryReflection {
        uniforms = List.copyOf(uniforms);
        bindings = List.copyOf(bindings);
        vertexInputs = List.copyOf(vertexInputs);
    }

    /// Reflects the module-wide descriptor layout, including unused compatible slots.
    public static ShaderEntryReflection of(ShaderModule module, ShaderFunction entry) {
        var fields = new java.util.ArrayList<UniformFieldReflection>();
        var resources = new java.util.ArrayList<ResourceBindingReflection>();
        var attributes = new java.util.ArrayList<VertexAttributeReflection>();
        int size = 0;
        for (var block : module.uniforms()) {
            resources.add(new ResourceBindingReflection(block.name(), ResourceKind.UNIFORM_BUFFER,
                    block.set(), block.binding(), block.hlslRegister()));
            for (int i = 0; i < block.fields().size(); i++) {
                var f = block.fields().get(i);
                fields.add(new UniformFieldReflection(f.name(), f.type(), size + block.offsetBytes(i), f.type().std140Size()));
            }
            size = Math.addExact(size, block.sizeBytes());
        }
        for (var t : module.textures()) resources.add(new ResourceBindingReflection(t.name(),
                t.depth() ? ResourceKind.DEPTH_IMAGE : ResourceKind.SAMPLED_IMAGE,
                t.set(), t.binding(), t.hlslRegister()));
        for (var s : module.samplers()) resources.add(new ResourceBindingReflection(s.name(),
                s.comparison() ? ResourceKind.COMPARISON_SAMPLER : ResourceKind.SAMPLER,
                s.set(), s.binding(), s.hlslRegister()));
        for (var sb : module.storageBuffers()) resources.add(new ResourceBindingReflection(sb.name(),
                sb.writable() ? ResourceKind.STORAGE_BUFFER : ResourceKind.READ_ONLY_STORAGE_BUFFER,
                sb.set(), sb.binding(), sb.hlslRegister()));
        for (var st : module.storageTextures()) resources.add(new ResourceBindingReflection(st.name(),
                ResourceKind.STORAGE_IMAGE, st.set(), st.binding(), st.hlslRegister()));
        if (entry.stage() == ShaderStage.VERTEX) {
            int offset = 0;
            for (var input : entry.inputs()) {
                if (input.builtIn() != null) continue;
                attributes.add(new VertexAttributeReflection(input.semanticName(), input.semanticIndex(),
                        input.location(), input.type(), offset, input.perInstance()));
                offset += input.type().componentCount() * 4;
            }
        }
        return new ShaderEntryReflection(entry.name(), java.util.Objects.requireNonNull(entry.stage()),
                size, fields, resources, attributes);
    }
}
