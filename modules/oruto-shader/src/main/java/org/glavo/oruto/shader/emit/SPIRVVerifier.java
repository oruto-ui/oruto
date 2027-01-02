package org.glavo.oruto.shader.emit;

import org.glavo.oruto.shader.ir.ShaderStage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashSet;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Structural verifier for the single-entry SPIR-V 1.3 dialect emitted by this module.
/// Checks instruction framing, ID ownership, interface declarations and control flow.
@NotNullByDefault
public final class SPIRVVerifier {
    /// Original words, including the five-word module header.
    private final int @Unmodifiable [] words;
    /// Result IDs defined anywhere in the module.
    private final Set<Integer> definitions = new HashSet<>();
    /// Deferred references allow forward branches and annotations.
    private final Set<Integer> uses = new HashSet<>();
    /// Declared stage variables.
    private final Set<Integer> ports = new HashSet<>();
    /// IDs in OpEntryPoint after the literal name.
    private final Set<Integer> interfaces = new HashSet<>();
    /// Labels and branch destinations cannot cross function boundaries.
    private final Set<Integer> labels = new HashSet<>();
    /// Forward targets of branches, selections and loops.
    private final Set<Integer> targets = new HashSet<>();
    /// Start of the current instruction.
    private int at = 5;
    /// Operand count of the current instruction.
    private int count;
    /// Nondecreasing logical layout section.
    private int section;
    /// Entry function ID.
    private int entry;
    /// Whether a corresponding function was found.
    private boolean definedEntry;
    /// Decoded entry identifier for comparison against offline reflection.
    private String entryName = "";
    /// Imported math instruction set.
    private int math;
    /// Execution model: 0=Vertex, 4=Fragment, 5=GLCompute.
    private int executionModel = -1;
    /// Whether the required fragment origin was declared.
    private boolean upperLeft;
    /// Whether the required compute LocalSize execution mode was declared.
    private boolean localSize;
    /// Required core shader capability.
    private boolean shader;
    /// Required for size queries.
    private boolean imageQuery;
    /// Exactly one logical memory model.
    private boolean memoryModel;
    /// Whether a function is open.
    private boolean function;
    /// Whether a label has opened a block without a terminator.
    private boolean block;
    /// Only the beginning of the first block can hold locals.
    private boolean locals;
    /// Whether the previous instruction requires a conditional branch.
    private boolean merge;

    /// Creates isolated validation state.
    private SPIRVVerifier(int @Unmodifiable [] words) { this.words = words; }

    /// Rejects malformed little-endian modules with an IllegalArgumentException.
    public static void verify(byte @Unmodifiable [] bytes) {
        parse(bytes);
    }

    /// Confirms that a bundled module exports the advertised name and execution model.
    public static void verifyEntry(byte @Unmodifiable [] bytes, String name, ShaderStage stage) {
        var verifier = parse(bytes);
        int expected = switch (stage) {
            case VERTEX -> 0;
            case FRAGMENT -> 4;
            case COMPUTE -> 5;
        };
        verifier.require(verifier.entryName.equals(name) && verifier.executionModel == expected);
    }

    /// Converts the stream once, retaining its verified entry metadata.
    private static SPIRVVerifier parse(byte @Unmodifiable [] bytes) {
        if (bytes.length % 4 != 0) throw new IllegalArgumentException("Partial SPIR-V word");
        int[] data = new int[bytes.length / 4];
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(data);
        var verifier = new SPIRVVerifier(data);
        verifier.run();
        return verifier;
    }

    /// Verifies host-order words.
    public static void verify(int @Unmodifiable [] words) { new SPIRVVerifier(words).run(); }

    /// Includes the word offset in malformed stream diagnostics.
    private void require(boolean condition) {
        if (!condition) throw new IllegalArgumentException("Invalid SPIR-V at word " + at);
    }

    /// Checks fixed instruction arity.
    private void arity(int n) { require(count == n); }

    /// One-based operand index.
    private int operand(int i) {
        require(i > 0 && i <= count);
        return words[at + i];
    }

    /// Validates an ID against the exclusive module bound.
    private int id(int i) {
        int value = operand(i);
        require(value > 0 && value < words[3]);
        return value;
    }

    /// Marks an ID as used.
    private int use(int i) {
        int value = id(i);
        if (section == 8) require(definitions.contains(value));
        uses.add(value);
        return value;
    }

    /// Registers all remaining operands as references.
    private void rest(int first) {
        for (int i = first; i <= count; i++) use(i);
    }

    /// Every result is single-assignment.
    private void define(int i) { require(definitions.add(id(i))); }

    /// Typed instructions begin with result type and result ID.
    private void typed() { use(1); define(2); }

    /// Returns the first operand following a null-terminated string.
    private int afterString(int start) {
        for (int i = start; i <= count; i++) {
            for (int shift = 0; shift < 32; shift += 8) {
                if (((operand(i) >>> shift) & 255) == 0) {
                    require((operand(i) >>> shift) == 0);
                    return i + 1;
                }
            }
        }
        throw new IllegalArgumentException("Unterminated SPIR-V string");
    }

    /// The compiler uses portable ASCII identifiers and a single ASCII import name.
    private String literal(int start, int end) {
        var text = new StringBuilder();
        for (int i = start; i < end; i++) {
            for (int shift = 0; shift < 32; shift += 8) {
                int c = (operand(i) >>> shift) & 255;
                if (c == 0) return text.toString();
                require(c <= 127);
                text.append((char) c);
            }
        }
        throw new IllegalArgumentException("Missing SPIR-V string terminator");
    }

    /// Walks the stream once and resolves forward references at the end.
    private void run() {
        require(words.length >= 5 && words[0] == 0x07230203 && words[1] == 0x00010300
                && words[2] == 0 && words[3] > 1 && words[4] == 0);
        while (at < words.length) {
            int op = words[at] & 65535;
            count = (words[at] >>> 16) - 1;
            require(count >= 0 && count < words.length - at);
            int next = switch (op) {
                case 17 -> 1;
                case 11 -> 2;
                case 14 -> 3;
                case 15 -> 4;
                case 16 -> 5;
                case 5 -> 6;
                case 71, 72 -> 7;
                case 19, 20, 21, 22, 23, 24, 25, 26, 27, 29, 30, 32, 33, 41, 42, 43, 46 -> 8;
                case 59 -> function ? 9 : 8;
                default -> 9;
            };
            require(next >= section);
            section = next;
            if (section == 9) instruction(op);
            else global(op);
            at += count + 1;
        }
        boolean fragment = executionModel == 4;
        boolean compute = executionModel == 5;
        require(!function && shader && memoryModel && definedEntry
                && upperLeft == fragment && localSize == compute);
        require(ports.equals(interfaces) && definitions.containsAll(uses));
    }

    /// Distinguishes literal operands from references in module declarations.
    private void global(int op) {
        switch (op) {
            case 17 -> {
                arity(1);
                shader |= operand(1) == 1;
                imageQuery |= operand(1) == 50;
            }
            case 11 -> {
                require(math == 0 && afterString(2) == count + 1);
                require(literal(2, count + 1).equals("GLSL.std.450"));
                define(1);
                math = id(1);
            }
            case 14 -> {
                arity(2);
                require(!memoryModel && operand(1) == 0 && operand(2) == 1);
                memoryModel = true;
            }
            case 15 -> {
                int model = operand(1);
                require(entry == 0 && (model == 0 || model == 4 || model == 5));
                executionModel = model;
                entry = use(2);
                int start = afterString(3);
                entryName = literal(3, start);
                require(!entryName.isEmpty());
                for (int i = start; i <= count; i++) require(interfaces.add(use(i)));
            }
            case 16 -> {
                require(use(1) == entry);
                int mode = operand(2);
                if (mode == 7) {
                    arity(2);
                    require(!upperLeft);
                    upperLeft = true;
                } else if (mode == 17) {
                    arity(5);
                    require(!localSize && operand(3) >= 1 && operand(4) >= 1 && operand(5) >= 1);
                    localSize = true;
                } else {
                    require(false);
                }
            }
            case 5 -> { use(1); require(afterString(2) == count + 1); }
            case 71 -> {
                use(1);
                int dec = operand(2);
                arity(dec == 2 || dec == 14 || dec == 24 || dec == 25 ? 2 : 3);
            }
            case 72 -> {
                use(1);
                int dec = operand(3);
                arity(dec == 5 || dec == 24 ? 3 : 4);
            }
            case 19, 20, 26 -> { arity(1); define(1); }
            case 21 -> { arity(3); define(1); }
            case 22 -> { arity(2); define(1); }
            case 23, 24 -> { arity(3); define(1); use(2); }
            case 25 -> { arity(8); define(1); use(2); }
            case 27, 29 -> { arity(2); define(1); use(2); }
            case 30, 33 -> { require(count >= 2); define(1); rest(2); }
            case 32 -> { arity(3); define(1); use(3); }
            case 41, 42, 43, 46 -> { arity(op == 43 ? 3 : 2); typed(); }
            case 59 -> {
                arity(3);
                typed();
                int storage = operand(3);
                require((storage >= 0 && storage <= 3) || storage == 12);
                if (storage == 1 || storage == 3) ports.add(id(2));
            }
            default -> require(false);
        }
    }

    /// Checks block boundaries and validates the operands of executable instructions.
    private void instruction(int op) {
        require(merge == (op == 250));
        merge = false;
        if (op == 54) {
            require(!function);
            arity(4);
            typed();
            use(4);
            definedEntry |= id(2) == entry;
            function = true;
            labels.clear();
            targets.clear();
            return;
        }
        require(function);
        if (op == 55) {
            require(labels.isEmpty());
            arity(2);
            typed();
            return;
        }
        if (op == 56) {
            arity(0);
            require(!block && !labels.isEmpty() && labels.containsAll(targets));
            function = false;
            return;
        }
        if (op == 248) {
            require(!block);
            arity(1);
            define(1);
            locals = labels.isEmpty();
            labels.add(id(1));
            block = true;
            return;
        }
        require(block);
        if (op == 59) {
            require(locals && operand(3) == 7);
            arity(3);
            typed();
            return;
        }
        locals = false;
        switch (op) {
            case 246, 247 -> {
                arity(op == 246 ? 3 : 2);
                targets.add(use(1));
                if (op == 246) {
                    targets.add(use(2));
                    require(id(1) != id(2));
                }
                merge = true;
            }
            case 249 -> { arity(1); targets.add(use(1)); block = false; }
            case 250 -> {
                arity(3);
                use(1);
                targets.add(use(2));
                targets.add(use(3));
                block = false;
            }
            case 252, 253, 255 -> { arity(0); require(op != 252 || executionModel == 4); block = false; }
            case 254 -> { arity(1); use(1); block = false; }
            case 62 -> { arity(2); rest(1); }
            case 99, 224 -> { arity(3); rest(1); }
            case 12 -> { require(count >= 5); typed(); require(use(3) == math); rest(5); }
            case 57, 65, 80 -> { require(count >= 3); typed(); rest(3); }
            case 79, 82 -> { require(count >= 5); typed(); use(3); use(4); }
            case 81 -> { arity(4); typed(); use(3); }
            case 88, 95 -> { arity(6); typed(); use(3); use(4); require(operand(5) == 2); use(6); }
            case 90 -> { arity(7); typed(); use(3); use(4); use(5); require(operand(6) == 2); use(7); }
            case 103 -> { require(imageQuery); arity(4); typed(); rest(3); }
            case 61, 109, 110, 111, 112, 124, 126, 127, 154, 155, 168, 200, 209 -> {
                if (op == 209) require(executionModel == 4);
                arity(3);
                typed();
                use(3);
            }
            case 169 -> { arity(5); typed(); rest(3); }
            default -> {
                require(op == 86 || op >= 128 && op <= 141 || op == 148 || op >= 164 && op <= 167
                        || op >= 170 && op <= 191 || op >= 194 && op <= 199);
                arity(4);
                typed();
                rest(3);
            }
        }
    }
}
