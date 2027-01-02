package org.glavo.oruto.shader.emit;

import org.glavo.oruto.shader.ir.*;
import java.nio.ByteBuffer;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;

import static java.nio.ByteOrder.LITTLE_ENDIAN;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.glavo.oruto.shader.emit.DXBCOpcode.*;
import static org.glavo.oruto.shader.emit.DXBCOperand.*;
import static org.glavo.oruto.shader.ir.ShaderBuiltIn.*;

/// Token writer for the immediate-indexed subset of SM 5.0.
@NotNullByDefault
final class DXBCProgram {
    /// Saturate the instruction result.
    static final int SAT = 0x2000;
    /// Test a scalar for nonzero bits.
    static final int NZ = 0x40000;
    /// Virtual registers used by the instruction stream.
    final DXBCTemps temps = new DXBCTemps();
    /// Offsets of open loop headers.
    private final ArrayDeque<Integer> loops = new ArrayDeque<>();
    /// Growable instruction stream.
    private int[] words = new int[256];
    /// Number of words in use.
    private int size;
    /// Uniforms read by this entry.
    final Set<UniformBlock> buffers = new LinkedHashSet<>();
    /// Textures read by this entry.
    final Set<TextureBinding> textures = new LinkedHashSet<>();
    /// Samplers read by this entry.
    final Set<SamplerBinding> samplers = new LinkedHashSet<>();
    /// Structured storage buffers referenced by this entry.
    final Set<StorageBufferBinding> storageBuffers = new LinkedHashSet<>();
    /// Writable storage textures referenced by this entry.
    final Set<StorageTextureBinding> storageTextures = new LinkedHashSet<>();
    /// Compute system-value inputs referenced by this entry.
    final Set<ShaderBuiltIn> computeBuiltIns = new LinkedHashSet<>();

    /// Appends a single token.
    private void put(int value) {
        if (size == words.length) words = Arrays.copyOf(words, size * 2);
        words[size++] = value;
    }

    /// Emits a declaration with raw operands.
    private void declare(DXBCOpcode op, int flags, int... args) {
        put(op.code | flags | (args.length + 1) << 24);
        for (int word : args) put(word);
    }

    /// Emits a control-flow instruction.
    void control(DXBCOpcode op) {
        if (op == LOOP) loops.push(size);
        if (op == ENDLOOP) temps.closeLoop(loops.pop(), size);
        put(op.code | 1 << 24);
    }

    /// Emits a scalar test.
    void test(DXBCOpcode op, int flags, DXBCOperand condition) {
        int start = size;
        put(op.code | flags);
        source(condition.scalar(0));
        words[start] |= (size - start) << 24;
    }

    /// Emits a masked arithmetic instruction.
    void emit(DXBCOpcode op, DXBCOperand dst, int mask, DXBCOperand... sources) {
        emit(op, 0, dst, mask, sources);
    }

    /// Places the unused result of imul or udiv in the null register.
    void emit(DXBCOpcode op, int flags, DXBCOperand dst, int mask, DXBCOperand... sources) {
        int start = size;
        put(op.code | flags);
        if (op == IMUL) put(NULL << 12);
        destination(dst, mask);
        if (op == UDIV) put(NULL << 12);
        for (var src : sources) source(src);
        words[start] |= (size - start) << 24;
    }

    /// Uses only the remainder output of an unsigned division.
    void remainder(DXBCOperand dst, int mask, DXBCOperand left, DXBCOperand right) {
        int start = size;
        put(UDIV.code);
        put(NULL << 12);
        destination(dst, mask);
        source(left);
        source(right);
        words[start] |= (size - start) << 24;
    }

    /// Packs equal component types in all four resource lanes.
    private static int resourceType(ShaderType componentType) {
        return switch (componentType) {
            case INT -> 0x3333;
            case UINT -> 0x4444;
            case FLOAT -> 0x5555;
            default -> throw new AssertionError();
        };
    }

    /// Emits a structured storage buffer load with SM 5.0 extended stride metadata.
    void loadStructured(StorageBufferBinding buffer, DXBCOperand dst, DXBCOperand index, int byteOffset, int mask) {
        storageBuffers.add(buffer);
        int start = size;
        put(LD_STRUCTURED.code | 0x80000000);
        // EXTENDED_OPCODE_RESOURCE_DIM (2) | STRUCTURED_BUFFER (12 << 6) | stride (<< 11) | more (bit 31).
        put(0x80000302 | (buffer.strideBytes() << 11));
        // EXTENDED_OPCODE_RESOURCE_RETURN_TYPE (3) | mixed,mixed,mixed,mixed (0x6666 << 6).
        put(0x00199983);
        destination(dst, mask);
        source(index.scalar(0));
        source(literal(byteOffset));
        int swizzle = mask == 1 ? 0x00 : mask == 3 ? 0x44 : mask == 7 ? 0x24 : 0xe4;
        int file = buffer.writable() ? UAV : RESOURCE;
        put(0x100006 | (file << 12) | (swizzle << 4));
        put(buffer.hlslRegister());
        words[start] |= (size - start) << 24;
    }

    /// Emits a structured storage buffer store targeting a UAV register.
    void storeStructured(StorageBufferBinding buffer, DXBCOperand index, int byteOffset, int mask, DXBCOperand value) {
        storageBuffers.add(buffer);
        int start = size;
        put(STORE_STRUCTURED.code);
        put(0x100002 | (UAV << 12) | (mask << 4));
        put(buffer.hlslRegister());
        source(index.scalar(0));
        source(literal(byteOffset));
        source(value);
        words[start] |= (size - start) << 24;
    }

    /// Emits a typed 2D UAV texture store.
    void storeUavTyped(StorageTextureBinding texture, DXBCOperand coord, DXBCOperand value) {
        storageTextures.add(texture);
        int start = size;
        put(STORE_UAV_TYPED.code);
        put(0x100002 | (UAV << 12) | (15 << 4));
        put(texture.hlslRegister());
        source(coord.select("xyyy"));
        source(value);
        words[start] |= (size - start) << 24;
    }

    /// Emits a full workgroup + global UAV memory synchronization barrier (`sync_uglobal_g_t`).
    void sync() {
        put(SYNC.code | (0x0b << 11) | (1 << 24));
    }

    /// Emits the SM 5 extended dimension and return type before the texture operands.
    void texture(DXBCOpcode op, DXBCOperand dst, TextureBinding texture, DXBCOperand coord, DXBCOperand... extra) {
        textures.add(texture);
        int start = size;
        put(op.code | (op == RESINFO ? 0x80001000 : 0x80000000));
        put(0x800000c2); // Extended resource dimension: Texture2D.
        put(3 | resourceType(texture.componentType()) << 6);
        destination(dst, op == RESINFO ? 3 : 15);
        source(coord);
        put(0x107e46);
        put(texture.hlslRegister());
        for (var arg : extra) source(arg);
        words[start] |= (size - start) << 24;
    }

    /// Emits SM 5.0 {@code sample_c_lz} comparing a 2D depth texture against {@code refDepth} at mip 0.
    void textureCompare(DXBCOperand dst, TextureBinding texture, DXBCOperand coord,
                        DXBCOperand sampler, DXBCOperand refDepth) {
        textures.add(texture);
        int start = size;
        put(SAMPLE_C_LZ.code | 0x80000000);
        put(0x800000c2); // Extended resource dimension: Texture2D.
        put(3 | resourceType(texture.componentType()) << 6);
        destination(dst, 1);
        source(coord);
        put(0x107006); // t#.xxxx
        put(texture.hlslRegister());
        source(sampler);
        source(refDepth.scalar(0));
        words[start] |= (size - start) << 24;
    }

    /// Encodes a one-dimensional masked register.
    private void destination(DXBCOperand dst, int mask) {
        put(0x100002 | dst.file() << 12 | mask << 4);
        if (dst.file() == TEMP) temps.use(dst.index(), size);
        put(dst.index());
    }

    /// Encodes a scalar, swizzled register or constant buffer reference.
    private void source(DXBCOperand src) {
        if (src.file() == LITERAL) {
            put(0x4001);
            put(src.index());
        } else if (src.file() == SAMPLER) {
            put(0x106000);
            put(src.index());
        } else if (src.file() == GROUP_INDEX) {
            put((GROUP_INDEX << 12) | 10);
        } else if (src.isComputeBuiltIn()) {
            int selection = src.swizzle() == src.lane(0) * 0x55
                    ? 10 | src.lane(0) << 4 : 6 | src.swizzle() << 4;
            put((src.file() << 12) | selection);
        } else {
            int selection = src.swizzle() == src.lane(0) * 0x55
                    ? 10 | src.lane(0) << 4 : 6 | src.swizzle() << 4;
            int token = (src.file() == BUFFER ? 0x200000 : 0x100000) | src.file() << 12 | selection;
            if (src.modifier() != 0) {
                put(token | Integer.MIN_VALUE);
                put(1 | src.modifier() << 6);
            } else put(token);
            if (src.file() == TEMP) temps.use(src.index(), size);
            put(src.index());
            if (src.file() == BUFFER) put(src.offset());
        }
    }

    /// Shared identity of a signature record and its corresponding declaration.
    @NotNullByDefault
    private record Port(String name, int semantic, int system, ShaderType type, int reg, boolean flat) {}

    /// Maps color locations and dual-source indices to separate pixel registers.
    static int outputRegister(ShaderFunction entry, StageOutput output) {
        if (entry.stage() == ShaderStage.VERTEX) return entry.outputs().indexOf(output);
        return output.builtIn() == FRAG_COLOR ? output.blendIndex() : output.location();
    }

    /// Builds the declarations after lowering has discovered the used resources and peak temporary count.
    byte[] finish(ShaderFunction entry) {
        boolean vertex = entry.stage() == ShaderStage.VERTEX;
        boolean compute = entry.stage() == ShaderStage.COMPUTE;
        var header = new DXBCProgram();
        header.put(compute ? 0x50050 : vertex ? 0x10050 : 0x50);
        header.put(0);
        header.declare(DCL_GLOBAL_FLAGS, 0x800);
        for (var b : buffers) header.declare(DCL_CONSTANT_BUFFER, 0, 0x208e46, b.hlslRegister(), b.sizeBytes() / 16);
        for (var s : samplers) header.declare(DCL_SAMPLER, s.comparison() ? 0x800 : 0, 0x106000, s.hlslRegister());
        for (var t : textures) {
            header.declare(DCL_RESOURCE, 0x1800, 0x107000, t.hlslRegister(), resourceType(t.componentType()));
        }
        for (var sb : storageBuffers) {
            if (sb.writable()) {
                header.declare(DCL_UNORDERED_ACCESS_VIEW_STRUCTURED, 0, 0x11e000, sb.hlslRegister(), sb.strideBytes());
            } else {
                header.declare(DCL_RESOURCE_STRUCTURED, 0, 0x107000, sb.hlslRegister(), sb.strideBytes());
            }
        }
        for (var st : storageTextures) {
            header.declare(DCL_UNORDERED_ACCESS_VIEW_TYPED, 0x1800, 0x11e000, st.hlslRegister(),
                    resourceType(st.componentType()));
        }
        ByteBuffer isgn;
        ByteBuffer osgn;
        if (compute) {
            for (var builtIn : computeBuiltIns) {
                int operand = switch (builtIn) {
                    case GLOBAL_INVOCATION_ID -> (THREAD_ID << 12) | 0x72;
                    case WORKGROUP_ID -> (GROUP_ID << 12) | 0x72;
                    case LOCAL_INVOCATION_ID -> (LOCAL_THREAD_ID << 12) | 0x72;
                    case LOCAL_INVOCATION_INDEX -> GROUP_INDEX << 12;
                    default -> throw new IllegalArgumentException("Unexpected compute built-in: " + builtIn);
                };
                header.declare(DCL_INPUT, 0, operand);
            }
            isgn = emptySignature();
            osgn = emptySignature();
        } else {
            var inputs = new ArrayList<Port>();
            for (var in : entry.inputs()) {
                int system = in.builtIn() == VERTEX_INDEX ? 6 : in.builtIn() == FRAG_COORD ? 1 : 0;
                String name = system == 6 ? "SV_VertexID" : system == 1 ? "SV_Position" : in.semanticName();
                inputs.add(new Port(name, system == 0 ? in.semanticIndex() : 0, system, in.type(), inputs.size(), in.flat()));
            }
            var outputs = new ArrayList<Port>();
            for (var out : entry.outputs()) {
                int reg = outputRegister(entry, out);
                int system = out.builtIn() == POSITION ? 1 : 0;
                String name = !vertex ? "SV_Target" : system == 1 ? "SV_Position" : out.semanticName();
                outputs.add(new Port(name, !vertex ? reg : system == 1 ? 0 : out.semanticIndex(), system, out.type(), reg, false));
            }
            outputs.sort(Comparator.comparingInt(Port::reg));
            isgn = header.signature(inputs, true, vertex);
            osgn = header.signature(outputs, false, vertex);
        }
        int count = temps.assign(words);
        if (count > 0) header.declare(DCL_TEMPS, 0, count);
        if (compute && entry.workgroupSize() != null) {
            var wg = entry.workgroupSize();
            header.declare(DCL_THREAD_GROUP, 0, wg.x(), wg.y(), wg.z());
        }
        header.words[1] = header.size + size;
        var program = ByteBuffer.allocate(header.words[1] * 4).order(LITTLE_ENDIAN);
        program.asIntBuffer().put(header.words, 0, header.size).put(words, 0, size);
        return new DXBCContainer(isgn, osgn, program).encode();
    }

    /// Empty 8-byte signature chunk used by compute shaders.
    private static ByteBuffer emptySignature() {
        return ByteBuffer.allocate(8).order(LITTLE_ENDIAN).putInt(0).putInt(8).rewind();
    }

    /// Writes declarations and 24-byte signature records from the same ordered ports.
    private ByteBuffer signature(List<Port> ports, boolean input, boolean vertex) {
        int length = 8 + 24 * ports.size();
        var names = new LinkedHashMap<String, Integer>();
        for (var port : ports) {
            if (names.putIfAbsent(port.name, length) == null) length += port.name.length() + 1;
        }
        var data = ByteBuffer.allocate((length + 3) & ~3).order(LITTLE_ENDIAN);
        data.putInt(ports.size()).putInt(8);
        for (var p : ports) {
            int mask = mask(p.type);
            int token = (input ? 0x101002 : 0x102002) | mask << 4;
            if (p.system == 6) declare(DCL_INPUT_SGV, 0, token, p.reg, 6);
            else if (p.system == 1) declare(input ? DCL_INPUT_PS_SIV : DCL_OUTPUT_SIV, input ? 0x2000 : 0, token, p.reg, 1);
            else if (!input) declare(DCL_OUTPUT, 0, token, p.reg);
            else if (vertex) declare(DCL_INPUT, 0, token, p.reg);
            else declare(DCL_INPUT_PS, p.flat ? 0x800 : 0x1000, token, p.reg);
            data.putInt(names.get(p.name)).putInt(p.semantic).putInt(p.system)
                    .putInt(p.type.isFloat() ? 3 : p.type.isSignedInt() ? 2 : 1)
                    .putInt(p.reg).putInt(mask | (input ? mask : 15 ^ mask) << 8);
        }
        for (var name : names.keySet()) data.put(name.getBytes(US_ASCII)).put((byte) 0);
        return data.rewind();
    }
}
