package org.glavo.oruto.shader.emit;

import org.glavo.oruto.shader.ir.ShaderStage;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.shader.emit.DXBCContainer.require;
import static org.glavo.oruto.shader.emit.DXBCOpcode.*;

/// Structural verifier for Oruto's single-entry SM 5.0 vertex and pixel shaders.
@NotNullByDefault
public final class DXBCVerifier {
    /// Stage of the tokenized program.
    private final boolean vertex;
    /// Expected masks with system value in the upper bits, by input register.
    private final int[] inputs = new int[32];
    /// Expected output declarations.
    private final int[] outputs;
    /// Declared input and output masks.
    private final int[] declaredInputs = new int[32], declaredOutputs = new int[32];
    /// Constant buffer lengths in 16-byte vectors.
    private final int[] buffers = new int[14];
    /// Component types of declared textures.
    private final int[] textures = new int[128];
    /// Declared sampler slots.
    private final boolean[] samplers = new boolean[16];
    /// Unclosed structured control flow.
    private final ArrayDeque<DXBCOpcode> stack = new ArrayDeque<>();
    /// Number of declared temporary registers.
    private int temps;

    /// Rejects malformed or unsupported containers with an IllegalArgumentException.
    public static void verify(byte @Unmodifiable [] bytes) {
        parse(bytes);
    }

    /// Also checks the execution model against bundle reflection.
    public static void verifyEntry(byte @Unmodifiable [] bytes, ShaderStage stage) {
        require(parse(bytes).vertex == (stage == ShaderStage.VERTEX), "Wrong DXBC stage");
    }

    /// Normalizes truncated operands to the same exception as invalid tokens.
    private static DXBCVerifier parse(byte @Unmodifiable [] bytes) {
        try {
            return new DXBCVerifier(DXBCContainer.decode(bytes));
        } catch (BufferUnderflowException e) {
            throw new IllegalArgumentException("Truncated DXBC record", e);
        }
    }

    /// Validates the program header, signatures and declarations as one unit.
    private DXBCVerifier(DXBCContainer container) {
        var words = container.program().asIntBuffer();
        int version = words.get();
        vertex = version == 0x10050;
        require((vertex || version == 0x50) && words.get() == words.limit(), "Invalid SM 5 program header");
        outputs = new int[vertex ? 32 : 8];
        signature(container.inputs(), inputs, true);
        signature(container.outputs(), outputs, false);
        program(words);
        require(Arrays.equals(inputs, new int[inputs.length]) && Arrays.equals(outputs, new int[outputs.length]),
                "Undeclared DXBC interface");
    }

    /// Checks ASCII names, system values, component types and register ownership.
    private void signature(ByteBuffer data, int[] ports, boolean input) {
        int count = data.getInt();
        int names = 8 + 24 * count;
        require(count >= 0 && count <= ports.length && data.getInt() == 8 && names <= data.limit(),
                "Invalid DXBC signature");
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < count; i++) {
            int offset = data.getInt(), index = data.getInt(), system = data.getInt(), type = data.getInt();
            int reg = data.getInt(), masks = data.getInt(), mask = masks & 255;
            require(offset >= names && offset < data.limit() && index >= 0, "Invalid semantic offset or index");
            var name = new StringBuilder();
            while (offset < data.limit() && data.get(offset) != 0) {
                int ch = data.get(offset++);
                require(ch >= 'A' && ch <= 'Z' || ch >= 'a' && ch <= 'z' || ch == '_'
                        || !name.isEmpty() && ch >= '0' && ch <= '9', "Invalid semantic name");
                name.append((char) ch);
            }
            require(offset < data.limit() && !name.isEmpty()
                    && seen.add(name.toString().toUpperCase(java.util.Locale.ROOT) + ":" + index), "Invalid semantic");
            require(reg >= 0 && reg < ports.length && ports[reg] == 0 && type >= 1 && type <= 3
                    && mask > 0 && mask <= 15 && masks >>> 8 == (input ? mask : 15 ^ mask), "Invalid signature register");
            if (system == 6) {
                require(vertex && input && type == 1 && mask == 1 && index == 0
                        && name.toString().equalsIgnoreCase("SV_VertexID"), "Invalid vertex ID");
            } else if (system == 1) {
                require(vertex != input && type == 3 && mask == 15 && index == 0
                        && name.toString().equalsIgnoreCase("SV_Position"), "Invalid position");
            } else {
                require(system == 0 && (vertex || input || index == reg
                        && name.toString().equalsIgnoreCase("SV_Target")), "Invalid system value");
            }
            ports[reg] = system << 4 | mask;
        }
    }

    /// Each operand parser sees only the declared extent of its instruction.
    private void program(IntBuffer words) {
        boolean declarations = true, returned = false;
        while (words.hasRemaining()) {
            int token = words.get(), length = token >>> 24 & 127;
            DXBCOpcode op = decode(token);
            require(length > 0 && length - 1 <= words.remaining(), "Invalid SM 5 instruction length");
            var args = words.slice(words.position(), length - 1);
            words.position(words.position() + length - 1);
            int flags = token & 0x80fff800;
            if (op.code >= DCL_RESOURCE.code) {
                require(declarations, "Late SM 5 declaration");
                declaration(op, flags, args);
            } else {
                declarations = false;
                instruction(op, flags, args);
            }
            require(!args.hasRemaining(), "Trailing SM 5 operands");
            returned = op == RET;
        }
        require(returned && stack.isEmpty(), "Unterminated SM 5 program");
    }

    /// Checks stage-specific declarations and resource slot limits.
    private void declaration(DXBCOpcode op, int flags, IntBuffer args) {
        switch (op) {
            case DCL_GLOBAL_FLAGS -> require(flags == 0x800, "Invalid global flags");
            case DCL_TEMPS -> {
                int size = args.get();
                require(flags == 0 && temps == 0 && size > 0 && size <= 4096, "Invalid temporary count");
                temps = size;
            }
            case DCL_CONSTANT_BUFFER -> {
                int token = args.get(), reg = args.get(), size = args.get();
                require(flags == 0 && token == 0x208e46 && reg >= 0 && reg < buffers.length && buffers[reg] == 0
                        && size > 0 && size <= 4096, "Invalid constant buffer");
                buffers[reg] = size;
            }
            case DCL_SAMPLER -> {
                int token = args.get(), reg = args.get();
                require(flags == 0 && token == 0x106000 && reg >= 0 && reg < samplers.length && !samplers[reg],
                        "Invalid sampler");
                samplers[reg] = true;
            }
            case DCL_RESOURCE -> {
                int token = args.get(), reg = args.get(), type = args.get();
                require(flags == 0x1800 && token == 0x107000 && reg >= 0 && reg < textures.length && textures[reg] == 0
                        && (type == 0x3333 || type == 0x4444 || type == 0x5555), "Invalid texture");
                textures[reg] = type;
            }
            default -> {
                boolean input = op != DCL_OUTPUT && op != DCL_OUTPUT_SIV;
                int[] ports = input ? inputs : outputs;
                int token = args.get(), reg = args.get(), mask = token >> 4 & 15;
                int system = switch (op) {
                    case DCL_INPUT_SGV, DCL_INPUT_PS_SIV, DCL_OUTPUT_SIV -> args.get();
                    default -> 0;
                };
                require(switch (op) {
                    case DCL_INPUT -> vertex && flags == 0;
                    case DCL_INPUT_SGV -> vertex && flags == 0 && system == 6;
                    case DCL_INPUT_PS -> !vertex && (flags == 0x800 || flags == 0x1000);
                    case DCL_INPUT_PS_SIV -> !vertex && flags == 0x2000 && system == 1;
                    case DCL_OUTPUT -> flags == 0;
                    case DCL_OUTPUT_SIV -> vertex && flags == 0 && system == 1;
                    default -> false;
                }, "Invalid stage declaration");
                require((token & ~0xf0) == (input ? 0x101002 : 0x102002) && mask != 0
                        && reg >= 0 && reg < ports.length && ports[reg] == (system << 4 | mask),
                        "DXBC declaration differs from signature");
                ports[reg] = 0;
                (input ? declaredInputs : declaredOutputs)[reg] = mask;
            }
        }
    }

    /// Checks structured control flow, resource extensions and operand roles.
    private void instruction(DXBCOpcode op, int flags, IntBuffer args) {
        switch (op) {
            case IF, LOOP -> stack.push(op);
            case ELSE -> {
                require(stack.poll() == IF, "Unexpected else");
                stack.push(ELSE);
            }
            case ENDIF -> {
                var parent = stack.poll();
                require(parent == IF || parent == ELSE, "Unexpected endif");
            }
            case ENDLOOP -> require(stack.poll() == LOOP, "Unexpected endloop");
            case BREAKC -> require(stack.contains(LOOP), "Break outside loop");
            case DISCARD -> require(!vertex, "Vertex discard");
            default -> {}
        }
        int textureType = 0;
        if (op.texture()) {
            require(flags == (op == RESINFO ? 0x80001000 : 0x80000000) && args.get() == 0x800000c2,
                    "Invalid texture dimension");
            int type = args.get();
            textureType = type >>> 6;
            require((type & 63) == 3 && textureType != 0, "Invalid texture return type");
        } else if (op == IF || op == BREAKC || op == DISCARD) {
            require(flags == 0 || flags == 0x40000, "Invalid condition flags");
        } else {
            require(flags == 0 || flags == 0x2000 && op.destinations == 1, "Invalid instruction flags");
        }
        for (int i = 0; i < op.destinations; i++) {
            int token = args.get();
            if (op.destinations == 2 && token == 0xd000) continue;
            int reg = args.get(), mask = token >> 4 & 15;
            require(mask != 0 && reg >= 0 && switch (token & ~0xf0) {
                case 0x100002 -> reg < temps;
                case 0x102002 -> reg < outputs.length && (mask & ~declaredOutputs[reg]) == 0;
                default -> false;
            }, "Invalid destination register");
        }
        for (int i = 0; i < op.sources; i++) {
            if (op.texture() && i == 1) {
                int token = args.get(), reg = args.get();
                require(token == 0x107e46 && reg >= 0 && reg < textures.length && textures[reg] == textureType,
                        "Undeclared texture");
            } else if (op == SAMPLE_L && i == 2) {
                int token = args.get(), reg = args.get();
                require(token == 0x106000 && reg >= 0 && reg < samplers.length && samplers[reg], "Undeclared sampler");
            } else {
                source(args);
            }
        }
    }

    /// Accepts scalar literals and immediate-indexed register sources only.
    private void source(IntBuffer args) {
        int token = args.get();
        if (token == 0x4001) {
            args.get();
            return;
        }
        if (token < 0) {
            int modifier = args.get();
            require(modifier == 0x41 || modifier == 0x81 || modifier == 0xc1, "Invalid operand modifier");
            token &= Integer.MAX_VALUE;
        }
        int reg = args.get();
        int selection = token & 15;
        require(reg >= 0 && (selection == 6 || selection == 10 && (token & 0xfc0) == 0), "Invalid source operand");
        switch (token & ~0xfff) {
            case 0x100000 -> require(reg < temps, "Undeclared temporary");
            case 0x101000 -> {
                require(reg < inputs.length, "Invalid input register");
                for (int lane = 0; lane < (selection == 6 ? 4 : 1); lane++) {
                    int component = token >> (4 + lane * 2) & 3;
                    require((declaredInputs[reg] & (1 << component)) != 0, "Undeclared input lane");
                }
            }
            case 0x208000 -> {
                int index = args.get();
                require(reg < buffers.length && index >= 0 && index < buffers[reg], "Invalid constant buffer index");
            }
            default -> throw new IllegalArgumentException("Invalid source register");
        }
    }
}
