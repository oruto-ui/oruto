package org.glavo.oruto.render.gpu;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.glavo.oruto.shader.bundle.ResourceBindingReflection;
import org.glavo.oruto.shader.bundle.ResourceKind;
import org.glavo.oruto.shader.bundle.ShaderBundle;
import org.glavo.oruto.shader.bundle.ShaderEntryReflection;
import org.glavo.oruto.shader.bundle.ShaderTarget;
import org.glavo.oruto.shader.ir.Expr;
import org.glavo.oruto.shader.ir.SamplerBinding;
import org.glavo.oruto.shader.ir.ShaderFunction;
import org.glavo.oruto.shader.ir.ShaderModule;
import org.glavo.oruto.shader.ir.ShaderStage;
import org.glavo.oruto.shader.ir.ShaderType;
import org.glavo.oruto.shader.ir.Stmt;
import org.glavo.oruto.shader.ir.TextureBinding;
import org.glavo.oruto.shader.ir.UniformBlock;
import org.glavo.oruto.shader.ir.WorkgroupSize;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayout;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayoutDescriptor;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayoutEntry;
import org.glavo.oruto.spi.gpu.GPUBindingType;
import org.glavo.oruto.spi.gpu.GPUComputePipelineDescriptor;
import org.glavo.oruto.spi.gpu.GPUShaderFormat;
import org.glavo.oruto.spi.gpu.GPUShaderProgram;
import org.glavo.oruto.spi.gpu.GPUShaderStage;
import org.glavo.oruto.spi.gpu.GPUVertexAttribute;
import org.glavo.oruto.spi.gpu.GPUVertexBufferLayout;
import org.glavo.oruto.spi.gpu.GPUVertexFormat;
import org.glavo.oruto.spi.gpu.GPUVertexStepMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Reflection-free bridge converting {@code oruto-shader} IR modules and compiled {@link ShaderBundle}s
/// into portable {@code oruto-spi} programmable pipeline descriptors.
@NotNullByDefault
public final class ShaderPipelineBridge {
    /// Descriptor set and binding slot identifier used for layout overrides.
    @NotNullByDefault
    public record BindingSlot(int set, int binding) {
        /// Rejects negative descriptor set or binding indices.
        public BindingSlot {
            if (set < 0) {
                throw new IllegalArgumentException("Descriptor set must be non-negative: " + set);
            }
            if (binding < 0) {
                throw new IllegalArgumentException("Descriptor binding must be non-negative: " + binding);
            }
        }
    }

    /// Accumulator merging stage visibility and validating consistency for one {@link BindingSlot}.
    @NotNullByDefault
    private static final class BindingAccumulator {
        /// Resource name declared in the shader IR/reflection.
        final String name;
        /// Base binding type inferred prior to caller overrides.
        final GPUBindingType baseType;
        /// Bitwise OR of {@link GPUShaderStage#mask()} values referencing this slot.
        int stageMask;

        /// Starts tracking a slot from its first referencing stage.
        BindingAccumulator(String name, GPUBindingType baseType, int stageMask) {
            this.name = name;
            this.baseType = baseType;
            this.stageMask = stageMask;
        }

        /// Verifies consistency with an additional reference and merges its stage bit.
        void merge(BindingSlot slot, String otherName, GPUBindingType otherType, int otherStageBit) {
            if (!name.equals(otherName) || baseType != otherType) {
                throw new IllegalArgumentException(
                        "Conflicting binding declaration at " + slot + ": (" + name + ", " + baseType
                                + ") vs (" + otherName + ", " + otherType + ")");
            }
            stageMask |= otherStageBit;
        }
    }

    /// Static bridge utilities only.
    private ShaderPipelineBridge() {}

    /// Builds a {@link GPUShaderProgram} from {@code bundle} for {@code entryName} using a default label.
    public static GPUShaderProgram toShaderProgram(ShaderBundle bundle, String entryName) {
        Objects.requireNonNull(bundle, "bundle");
        Objects.requireNonNull(entryName, "entryName");
        return toShaderProgram(bundle, entryName, bundle.bundleName() + ":" + entryName);
    }

    /// Builds a {@link GPUShaderProgram} from {@code bundle} containing all available target payloads
    /// and a deterministic cache key derived from the bundle name, entry point, and SHA-256 source digest.
    public static GPUShaderProgram toShaderProgram(ShaderBundle bundle, String entryName, String label) {
        Objects.requireNonNull(bundle, "bundle");
        Objects.requireNonNull(entryName, "entryName");
        Objects.requireNonNull(label, "label");
        @Nullable ShaderEntryReflection entry = bundle.entries().get(entryName);
        if (entry == null) {
            throw new IllegalArgumentException("Unknown entry '" + entryName + "' in bundle '"
                    + bundle.bundleName() + "'");
        }
        GPUShaderStage stage = toGPUStage(entry.stage());
        var payloads = new EnumMap<GPUShaderFormat, byte[]>(GPUShaderFormat.class);
        for (ShaderTarget target : ShaderTarget.values()) {
            GPUShaderFormat format = toGPUFormat(target);
            try {
                byte[] bytes = bundle.payload(entryName, target);
                if (bytes.length > 0) {
                    payloads.put(format, bytes);
                }
            } catch (IllegalArgumentException missing) {
                // Skip targets not present in partial bundles.
            }
        }
        if (payloads.isEmpty()) {
            throw new IllegalArgumentException("No shader payloads available for entry '" + entryName
                    + "' in bundle '" + bundle.bundleName() + "'");
        }
        String cacheKey = bundle.bundleName() + ":" + entryName + ":"
                + HexFormat.of().formatHex(bundle.sourceDigestSha256());
        return new GPUShaderProgram(label, cacheKey, stage, entryName, payloads);
    }

    /// Derives dense {@code 0..maxSet} bind-group layout descriptors from reachable bindings in {@code module}.
    public static @Unmodifiable List<GPUBindGroupLayoutDescriptor> deriveBindGroupLayouts(
            ShaderModule module,
            String... entryNames
    ) {
        return deriveBindGroupLayouts(module, Map.of(), entryNames);
    }

    /// Derives dense {@code 0..maxSet} bind-group layout descriptors from reachable bindings in {@code module},
    /// merging stage visibility across entry points and applying validated {@code bindingOverrides}.
    public static @Unmodifiable List<GPUBindGroupLayoutDescriptor> deriveBindGroupLayouts(
            ShaderModule module,
            Map<BindingSlot, GPUBindingType> bindingOverrides,
            String... entryNames
    ) {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(bindingOverrides, "bindingOverrides");
        Objects.requireNonNull(entryNames, "entryNames");
        if (entryNames.length == 0) {
            throw new IllegalArgumentException("At least one entry name is required");
        }
        var functionsByName = new HashMap<String, ShaderFunction>(module.functions().size() * 2);
        for (var function : module.functions()) {
            functionsByName.put(function.name(), function);
        }

        var slots = new LinkedHashMap<BindingSlot, BindingAccumulator>();
        for (String entryName : entryNames) {
            Objects.requireNonNull(entryName, "entryName");
            @Nullable ShaderFunction entry = functionsByName.get(entryName);
            if (entry == null) {
                throw new IllegalArgumentException("Unknown entry '" + entryName + "' in module '"
                        + module.name() + "'");
            }
            @Nullable ShaderStage stage = entry.stage();
            if (stage == null) {
                throw new IllegalArgumentException("Function '" + entryName + "' is not a shader entry point");
            }
            int stageBit = toGPUStage(stage).mask();
            var visited = new HashSet<String>();
            collectFunctionBindings(entry, functionsByName, visited, stageBit, slots);
        }
        return buildLayouts(module.name(), slots, bindingOverrides);
    }

    /// Derives dense {@code 0..maxSet} bind-group layout descriptors from reflection metadata in {@code bundle}.
    public static @Unmodifiable List<GPUBindGroupLayoutDescriptor> deriveBindGroupLayouts(
            ShaderBundle bundle,
            String... entryNames
    ) {
        return deriveBindGroupLayouts(bundle, Map.of(), entryNames);
    }

    /// Derives dense {@code 0..maxSet} bind-group layout descriptors from reflection metadata in {@code bundle},
    /// merging stage visibility across entry points and applying validated {@code bindingOverrides}.
    public static @Unmodifiable List<GPUBindGroupLayoutDescriptor> deriveBindGroupLayouts(
            ShaderBundle bundle,
            Map<BindingSlot, GPUBindingType> bindingOverrides,
            String... entryNames
    ) {
        Objects.requireNonNull(bundle, "bundle");
        Objects.requireNonNull(bindingOverrides, "bindingOverrides");
        Objects.requireNonNull(entryNames, "entryNames");
        if (entryNames.length == 0) {
            throw new IllegalArgumentException("At least one entry name is required");
        }
        var slots = new LinkedHashMap<BindingSlot, BindingAccumulator>();
        for (String entryName : entryNames) {
            Objects.requireNonNull(entryName, "entryName");
            @Nullable ShaderEntryReflection entry = bundle.entries().get(entryName);
            if (entry == null) {
                throw new IllegalArgumentException("Unknown entry '" + entryName + "' in bundle '"
                        + bundle.bundleName() + "'");
            }
            int stageBit = toGPUStage(entry.stage()).mask();
            for (ResourceBindingReflection binding : entry.bindings()) {
                var slot = new BindingSlot(binding.set(), binding.binding());
                GPUBindingType type = toGPUBindingType(binding.kind());
                recordSlot(slots, slot, binding.name(), type, stageBit);
            }
        }
        return buildLayouts(bundle.bundleName(), slots, bindingOverrides);
    }

    /// Creates a {@link GPUComputePipelineDescriptor} for compute entry {@code entryName}, extracting
    /// its {@link WorkgroupSize} metadata from {@code module} and its shader program from {@code bundle}.
    public static GPUComputePipelineDescriptor createComputePipelineDescriptor(
            ShaderModule module,
            ShaderBundle bundle,
            String entryName,
            List<GPUBindGroupLayout> bindGroupLayouts
    ) {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(bundle, "bundle");
        Objects.requireNonNull(entryName, "entryName");
        Objects.requireNonNull(bindGroupLayouts, "bindGroupLayouts");
        @Nullable ShaderFunction entry = null;
        for (var function : module.functions()) {
            if (function.name().equals(entryName)) {
                entry = function;
                break;
            }
        }
        if (entry == null) {
            throw new IllegalArgumentException("Unknown compute entry '" + entryName + "' in module '"
                    + module.name() + "'");
        }
        if (entry.stage() != ShaderStage.COMPUTE) {
            throw new IllegalArgumentException("Entry '" + entryName + "' is not a COMPUTE shader");
        }
        @Nullable WorkgroupSize ws = entry.workgroupSize();
        if (ws == null) {
            throw new IllegalArgumentException("Compute entry '" + entryName + "' is missing WorkgroupSize metadata");
        }
        GPUShaderProgram program = toShaderProgram(bundle, entryName);
        return new GPUComputePipelineDescriptor(
                bundle.bundleName() + ":" + entryName,
                program,
                bindGroupLayouts,
                ws.x(),
                ws.y(),
                ws.z()
        );
    }

    /// Derives tightly packed per-vertex (slot 0) and optional per-instance (slot 1) buffer layouts
    /// from the non-built-in stage inputs of {@code vertexEntryName}.
    public static @Unmodifiable List<GPUVertexBufferLayout> deriveVertexLayouts(
            ShaderModule module,
            String vertexEntryName
    ) {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(vertexEntryName, "vertexEntryName");
        @Nullable ShaderFunction entry = null;
        for (var function : module.functions()) {
            if (function.name().equals(vertexEntryName)) {
                entry = function;
                break;
            }
        }
        if (entry == null) {
            throw new IllegalArgumentException("Unknown vertex entry '" + vertexEntryName + "' in module '"
                    + module.name() + "'");
        }
        if (entry.stage() != ShaderStage.VERTEX) {
            throw new IllegalArgumentException("Entry '" + vertexEntryName + "' is not a VERTEX shader");
        }

        var vertexAttrs = new ArrayList<GPUVertexAttribute>();
        var instanceAttrs = new ArrayList<GPUVertexAttribute>();
        int vertexOffset = 0;
        int instanceOffset = 0;
        for (var input : entry.inputs()) {
            if (input.builtIn() != null) {
                continue;
            }
            GPUVertexFormat format = toGPUVertexFormat(input.type());
            if (input.perInstance()) {
                instanceAttrs.add(new GPUVertexAttribute(
                        input.location(), instanceOffset, format, input.semanticName(), input.semanticIndex()));
                instanceOffset += format.byteSize();
            } else {
                vertexAttrs.add(new GPUVertexAttribute(
                        input.location(), vertexOffset, format, input.semanticName(), input.semanticIndex()));
                vertexOffset += format.byteSize();
            }
        }

        var layouts = new ArrayList<GPUVertexBufferLayout>(2);
        if (!vertexAttrs.isEmpty()) {
            layouts.add(new GPUVertexBufferLayout(vertexOffset, GPUVertexStepMode.VERTEX, vertexAttrs));
        }
        if (!instanceAttrs.isEmpty()) {
            layouts.add(new GPUVertexBufferLayout(instanceOffset, GPUVertexStepMode.INSTANCE, instanceAttrs));
        }
        return List.copyOf(layouts);
    }

    /// Recursively walks {@code function} and any helper functions it calls to gather referenced bindings.
    private static void collectFunctionBindings(
            ShaderFunction function,
            Map<String, ShaderFunction> functionsByName,
            Set<String> visited,
            int stageBit,
            Map<BindingSlot, BindingAccumulator> slots
    ) {
        if (!visited.add(function.name())) {
            return;
        }
        for (Stmt stmt : function.body()) {
            collectStmtBindings(stmt, functionsByName, visited, stageBit, slots);
        }
    }

    /// Walks one statement node collecting referenced bindings and helper calls.
    private static void collectStmtBindings(
            Stmt stmt,
            Map<String, ShaderFunction> functionsByName,
            Set<String> visited,
            int stageBit,
            Map<BindingSlot, BindingAccumulator> slots
    ) {
        switch (stmt) {
            case Stmt.VarDecl varDecl -> {
                if (varDecl.init() != null) {
                    collectExprBindings(varDecl.init(), functionsByName, visited, stageBit, slots);
                }
            }
            case Stmt.Assign assign ->
                    collectExprBindings(assign.value(), functionsByName, visited, stageBit, slots);
            case Stmt.StageOutputWrite write ->
                    collectExprBindings(write.value(), functionsByName, visited, stageBit, slots);
            case Stmt.If ifStmt -> {
                collectExprBindings(ifStmt.condition(), functionsByName, visited, stageBit, slots);
                for (Stmt child : ifStmt.thenBody()) {
                    collectStmtBindings(child, functionsByName, visited, stageBit, slots);
                }
                for (Stmt child : ifStmt.elseBody()) {
                    collectStmtBindings(child, functionsByName, visited, stageBit, slots);
                }
            }
            case Stmt.ForRange loop -> {
                for (Stmt child : loop.body()) {
                    collectStmtBindings(child, functionsByName, visited, stageBit, slots);
                }
            }
            case Stmt.StorageBufferStore store -> {
                var buf = store.buffer();
                recordSlot(slots, new BindingSlot(buf.set(), buf.binding()),
                        buf.name(), GPUBindingType.STORAGE_BUFFER, stageBit);
                collectExprBindings(store.index(), functionsByName, visited, stageBit, slots);
                collectExprBindings(store.value(), functionsByName, visited, stageBit, slots);
            }
            case Stmt.StorageTextureStore store -> {
                var tex = store.texture();
                recordSlot(slots, new BindingSlot(tex.set(), tex.binding()),
                        tex.name(), GPUBindingType.STORAGE_TEXTURE, stageBit);
                collectExprBindings(store.coord(), functionsByName, visited, stageBit, slots);
                collectExprBindings(store.value(), functionsByName, visited, stageBit, slots);
            }
            case Stmt.WorkgroupBarrier ignored -> {
                // No resources referenced.
            }
            case Stmt.Discard ignored -> {
                // No expressions referenced.
            }
            case Stmt.Return ret -> {
                if (ret.value() != null) {
                    collectExprBindings(ret.value(), functionsByName, visited, stageBit, slots);
                }
            }
        }
    }

    /// Walks one expression node collecting uniform, texture, sampler, and helper-call references.
    private static void collectExprBindings(
            Expr expr,
            Map<String, ShaderFunction> functionsByName,
            Set<String> visited,
            int stageBit,
            Map<BindingSlot, BindingAccumulator> slots
    ) {
        switch (expr) {
            case Expr.UniformFieldRef uniformRef -> {
                UniformBlock block = uniformRef.block();
                recordSlot(slots, new BindingSlot(block.set(), block.binding()),
                        block.name(), GPUBindingType.UNIFORM_BUFFER, stageBit);
            }
            case Expr.TexLoad texLoad -> {
                TextureBinding tex = texLoad.texture();
                GPUBindingType texType = tex.depth()
                        ? GPUBindingType.DEPTH_TEXTURE
                        : GPUBindingType.SAMPLED_TEXTURE;
                recordSlot(slots, new BindingSlot(tex.set(), tex.binding()),
                        tex.name(), texType, stageBit);
                collectExprBindings(texLoad.coord(), functionsByName, visited, stageBit, slots);
            }
            case Expr.TexDimensions texDims -> {
                TextureBinding tex = texDims.texture();
                GPUBindingType texType = tex.depth()
                        ? GPUBindingType.DEPTH_TEXTURE
                        : GPUBindingType.SAMPLED_TEXTURE;
                recordSlot(slots, new BindingSlot(tex.set(), tex.binding()),
                        tex.name(), texType, stageBit);
            }
            case Expr.TexSampleLod sample -> {
                TextureBinding tex = sample.texture();
                SamplerBinding sampler = sample.sampler();
                GPUBindingType texType = tex.depth()
                        ? GPUBindingType.DEPTH_TEXTURE
                        : GPUBindingType.SAMPLED_TEXTURE;
                GPUBindingType samplerType = sampler.comparison()
                        ? GPUBindingType.COMPARISON_SAMPLER
                        : GPUBindingType.SAMPLER;
                recordSlot(slots, new BindingSlot(tex.set(), tex.binding()),
                        tex.name(), texType, stageBit);
                recordSlot(slots, new BindingSlot(sampler.set(), sampler.binding()),
                        sampler.name(), samplerType, stageBit);
                collectExprBindings(sample.uv(), functionsByName, visited, stageBit, slots);
                collectExprBindings(sample.lod(), functionsByName, visited, stageBit, slots);
            }
            case Expr.TexSampleCompare compare -> {
                TextureBinding tex = compare.texture();
                SamplerBinding sampler = compare.sampler();
                recordSlot(slots, new BindingSlot(tex.set(), tex.binding()),
                        tex.name(), GPUBindingType.DEPTH_TEXTURE, stageBit);
                recordSlot(slots, new BindingSlot(sampler.set(), sampler.binding()),
                        sampler.name(), GPUBindingType.COMPARISON_SAMPLER, stageBit);
                collectExprBindings(compare.uv(), functionsByName, visited, stageBit, slots);
                collectExprBindings(compare.refDepth(), functionsByName, visited, stageBit, slots);
            }
            case Expr.StorageBufferLoad load -> {
                var buf = load.buffer();
                GPUBindingType type = buf.writable()
                        ? GPUBindingType.STORAGE_BUFFER
                        : GPUBindingType.READ_ONLY_STORAGE_BUFFER;
                recordSlot(slots, new BindingSlot(buf.set(), buf.binding()), buf.name(), type, stageBit);
                collectExprBindings(load.index(), functionsByName, visited, stageBit, slots);
            }
            case Expr.Call call -> {
                for (Expr arg : call.args()) {
                    collectExprBindings(arg, functionsByName, visited, stageBit, slots);
                }
                @Nullable ShaderFunction callee = functionsByName.get(call.functionName());
                if (callee != null) {
                    collectFunctionBindings(callee, functionsByName, visited, stageBit, slots);
                }
            }
            case Expr.Construct construct -> {
                for (Expr arg : construct.args()) {
                    collectExprBindings(arg, functionsByName, visited, stageBit, slots);
                }
            }
            case Expr.Swizzle swizzle ->
                    collectExprBindings(swizzle.value(), functionsByName, visited, stageBit, slots);
            case Expr.Cast cast ->
                    collectExprBindings(cast.value(), functionsByName, visited, stageBit, slots);
            case Expr.Bitcast bitcast ->
                    collectExprBindings(bitcast.value(), functionsByName, visited, stageBit, slots);
            case Expr.Unary unary ->
                    collectExprBindings(unary.value(), functionsByName, visited, stageBit, slots);
            case Expr.Binary binary -> {
                collectExprBindings(binary.left(), functionsByName, visited, stageBit, slots);
                collectExprBindings(binary.right(), functionsByName, visited, stageBit, slots);
            }
            case Expr.Select select -> {
                collectExprBindings(select.condition(), functionsByName, visited, stageBit, slots);
                collectExprBindings(select.whenTrue(), functionsByName, visited, stageBit, slots);
                collectExprBindings(select.whenFalse(), functionsByName, visited, stageBit, slots);
            }
            case Expr.IntrinsicCall intrinsic -> {
                for (Expr arg : intrinsic.args()) {
                    collectExprBindings(arg, functionsByName, visited, stageBit, slots);
                }
            }
            case Expr.BoolLit ignored -> {}
            case Expr.IntLit ignored -> {}
            case Expr.UintLit ignored -> {}
            case Expr.FloatLit ignored -> {}
            case Expr.VarRef ignored -> {}
            case Expr.StageInputRef ignored -> {}
        }
    }

    /// Inserts or merges a binding reference while verifying name and resource-kind consistency.
    private static void recordSlot(
            Map<BindingSlot, BindingAccumulator> slots,
            BindingSlot slot,
            String name,
            GPUBindingType type,
            int stageBit
    ) {
        @Nullable BindingAccumulator existing = slots.get(slot);
        if (existing == null) {
            slots.put(slot, new BindingAccumulator(name, type, stageBit));
        } else {
            existing.merge(slot, name, type, stageBit);
        }
    }

    /// Validates caller overrides and materializes a dense {@code 0..maxSet} list of layout descriptors.
    private static @Unmodifiable List<GPUBindGroupLayoutDescriptor> buildLayouts(
            String ownerName,
            Map<BindingSlot, BindingAccumulator> slots,
            Map<BindingSlot, GPUBindingType> bindingOverrides
    ) {
        for (var override : bindingOverrides.entrySet()) {
            @Nullable BindingSlot slot = override.getKey();
            @Nullable GPUBindingType requested = override.getValue();
            if (slot == null || requested == null) {
                throw new NullPointerException("Binding override key and value must not be null");
            }
            @Nullable BindingAccumulator accumulator = slots.get(slot);
            if (accumulator == null) {
                throw new IllegalArgumentException(
                        "Binding override targets unknown slot " + slot + " in '" + ownerName + "'");
            }
            if (!isCompatibleOverride(accumulator.baseType, requested)) {
                throw new IllegalArgumentException(
                        "Incompatible binding override for slot " + slot + " ('" + accumulator.name
                                + "'): cannot override " + accumulator.baseType + " to " + requested);
            }
        }

        if (slots.isEmpty()) {
            return List.of();
        }

        int maxSet = 0;
        var bySet = new HashMap<Integer, List<GPUBindGroupLayoutEntry>>();
        for (var entry : slots.entrySet()) {
            BindingSlot slot = entry.getKey();
            BindingAccumulator acc = entry.getValue();
            GPUBindingType finalType = bindingOverrides.getOrDefault(slot, acc.baseType);
            maxSet = Math.max(maxSet, slot.set());
            bySet.computeIfAbsent(slot.set(), _ -> new ArrayList<>())
                    .add(new GPUBindGroupLayoutEntry(slot.binding(), acc.stageMask, finalType, acc.name));
        }

        var descriptors = new ArrayList<GPUBindGroupLayoutDescriptor>(maxSet + 1);
        for (int set = 0; set <= maxSet; set++) {
            @Nullable List<GPUBindGroupLayoutEntry> entries = bySet.get(set);
            if (entries == null) {
                descriptors.add(new GPUBindGroupLayoutDescriptor(ownerName + ":set" + set, List.of()));
            } else {
                entries.sort(Comparator.comparingInt(GPUBindGroupLayoutEntry::binding));
                descriptors.add(new GPUBindGroupLayoutDescriptor(ownerName + ":set" + set, entries));
            }
        }
        return List.copyOf(descriptors);
    }

    /// Returns whether {@code baseType} may safely be refined to {@code requested}.
    private static boolean isCompatibleOverride(GPUBindingType baseType, GPUBindingType requested) {
        return switch (baseType) {
            case UNIFORM_BUFFER ->
                    requested == GPUBindingType.UNIFORM_BUFFER
                            || requested == GPUBindingType.DYNAMIC_UNIFORM_BUFFER;
            case SAMPLED_TEXTURE ->
                    requested == GPUBindingType.SAMPLED_TEXTURE
                            || requested == GPUBindingType.DEPTH_TEXTURE;
            case SAMPLER ->
                    requested == GPUBindingType.SAMPLER
                            || requested == GPUBindingType.COMPARISON_SAMPLER;
            case READ_ONLY_STORAGE_BUFFER ->
                    requested == GPUBindingType.READ_ONLY_STORAGE_BUFFER
                            || requested == GPUBindingType.STORAGE_BUFFER;
            default -> baseType == requested;
        };
    }

    /// Maps an {@code oruto-shader} IR stage to the corresponding SPI stage enum.
    private static GPUShaderStage toGPUStage(ShaderStage stage) {
        return switch (stage) {
            case VERTEX -> GPUShaderStage.VERTEX;
            case FRAGMENT -> GPUShaderStage.FRAGMENT;
            case COMPUTE -> GPUShaderStage.COMPUTE;
        };
    }

    /// Maps an {@code oruto-shader} bundle target tag to the corresponding SPI shader format enum.
    private static GPUShaderFormat toGPUFormat(ShaderTarget target) {
        return switch (target) {
            case SPIRV_1_3 -> GPUShaderFormat.SPIRV_1_3;
            case DXBC_5_0 -> GPUShaderFormat.DXBC_5_0;
            case HLSL_SM_5_0 -> GPUShaderFormat.HLSL_SM_5_0;
            case MSL_2_1 -> GPUShaderFormat.MSL_2_1;
            case WGSL -> GPUShaderFormat.WGSL;
            case GLSL_330 -> GPUShaderFormat.GLSL_330;
            case GLSL_430 -> GPUShaderFormat.GLSL_430;
            case ESSL_3_0 -> GPUShaderFormat.ESSL_3_0;
        };
    }

    /// Maps a reflection {@link ResourceKind} to the default SPI {@link GPUBindingType}.
    private static GPUBindingType toGPUBindingType(ResourceKind kind) {
        return switch (kind) {
            case UNIFORM_BUFFER -> GPUBindingType.UNIFORM_BUFFER;
            case SAMPLED_IMAGE -> GPUBindingType.SAMPLED_TEXTURE;
            case SAMPLER -> GPUBindingType.SAMPLER;
            case READ_ONLY_STORAGE_BUFFER -> GPUBindingType.READ_ONLY_STORAGE_BUFFER;
            case STORAGE_BUFFER -> GPUBindingType.STORAGE_BUFFER;
            case STORAGE_IMAGE -> GPUBindingType.STORAGE_TEXTURE;
            case DEPTH_IMAGE -> GPUBindingType.DEPTH_TEXTURE;
            case COMPARISON_SAMPLER -> GPUBindingType.COMPARISON_SAMPLER;
        };
    }

    /// Maps an {@code oruto-shader} vertex attribute type to an SPI {@link GPUVertexFormat}.
    private static GPUVertexFormat toGPUVertexFormat(ShaderType type) {
        return switch (type) {
            case FLOAT -> GPUVertexFormat.FLOAT32;
            case VEC2 -> GPUVertexFormat.FLOAT32X2;
            case VEC3 -> GPUVertexFormat.FLOAT32X3;
            case VEC4 -> GPUVertexFormat.FLOAT32X4;
            case UINT -> GPUVertexFormat.UINT32;
            case IVEC4 -> GPUVertexFormat.SINT32X4;
            default -> throw new IllegalArgumentException("Unsupported vertex attribute type: " + type);
        };
    }
}
