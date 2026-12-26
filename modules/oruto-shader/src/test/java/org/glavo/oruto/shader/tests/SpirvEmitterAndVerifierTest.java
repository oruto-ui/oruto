package org.glavo.oruto.shader.tests;

import org.glavo.oruto.shader.emit.SpirvEmitter;
import org.glavo.oruto.shader.emit.SpirvVerifier;
import org.glavo.oruto.shader.ui.OrutoUiShaders;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Independent wire-level checks for Vulkan stage interfaces and structured lowering.
@NotNullByDefault
final class SpirvEmitterAndVerifierTest {
    /// Reads a little-endian binary as mutable words for negative fixtures.
    private static int[] words(byte[] binary) {
        int[] words = new int[binary.length / 4];
        ByteBuffer.wrap(binary).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(words);
        return words;
    }

    /// Returns the first matching instruction index after the header.
    private static int find(int[] words, int opcode) {
        for (int at = 5; at < words.length; at += words[at] >>> 16) {
            if ((words[at] & 65535) == opcode) return at;
        }
        throw new AssertionError("Missing opcode " + opcode);
    }

    /// Verifies bidirectional stage linkage, set zero resources, and entry-specific operations.
    @Test void allEntries() {
        var entries = OrutoUiShaders.compileBundle().entries();
        assertEquals(20, entries.size());
        int fragments = 0;
        for (String name : entries.keySet()) {
            byte[] binary = OrutoUiShaders.spirvBytes(name);
            assertArrayEquals(binary, SpirvEmitter.emit(OrutoUiShaders.module(), name));
            SpirvVerifier.verify(binary);
            int[] w = words(binary);
            assertEquals(0x07230203, w[0]);
            assertEquals(0x00010300, w[1]);
            boolean fragment = name.startsWith("ps_");
            if (fragment) fragments++;
            var opcodes = new HashSet<Integer>();
            var sets = new HashSet<Integer>();
            var bindings = new HashMap<Integer, Integer>();
            var locations = new HashMap<Integer, Integer>();
            var flat = new HashSet<Integer>();
            var storage = new HashMap<Integer, Integer>();
            boolean origin = false, query = false;
            int entry = find(w, 15);
            assertEquals(fragment ? 4 : 0, w[entry + 1]);
            int start = 4 * (entry + 3);
            assertEquals(name, new String(binary, start, name.length(), java.nio.charset.StandardCharsets.UTF_8));
            assertEquals(0, binary[start + name.length()]);
            for (int at = 5; at < w.length; at += w[at] >>> 16) {
                int op = w[at] & 65535;
                opcodes.add(op);
                switch (op) {
                    case 16 -> origin |= w[at + 1] == w[entry + 2] && w[at + 2] == 7;
                    case 17 -> query |= w[at + 1] == 50;
                    case 59 -> storage.put(w[at + 2], w[at + 3]);
                    case 71 -> {
                        int id = w[at + 1];
                        switch (w[at + 2]) {
                            case 14 -> flat.add(id);
                            case 30 -> locations.put(id, w[at + 3]);
                            case 33 -> assertNull(bindings.put(id, w[at + 3]));
                            case 34 -> {
                                assertEquals(0, w[at + 3]);
                                assertTrue(sets.add(id));
                            }
                        }
                    }
                }
            }
            assertEquals(fragment, origin, name);
            assertEquals(sets, bindings.keySet());
            assertEquals(6, bindings.size());
            assertEquals(Set.of(0, 1, 2, 3, 4, 5), Set.copyOf(bindings.values()));
            var varyings = new HashSet<Integer>();
            locations.forEach((id, location) -> {
                if (storage.get(id) == (fragment ? 1 : 3)) {
                    assertEquals(location < 4, flat.contains(id));
                    assertTrue(varyings.add(location));
                }
            });
            assertEquals(Set.of(0, 1, 2, 3, 4), varyings);
            if (name.endsWith("sdf_shadow")) assertTrue(opcodes.contains(124), name);
            if (name.equals("ps_sdf_box")) assertTrue(opcodes.contains(252));
            if (name.equals("ps_sdf_box") || name.equals("ps_sdf_shadow")) assertTrue(opcodes.contains(246), name);
            if (Set.of("ps_image_quad", "ps_glyph_quad", "ps_kawase_blur").contains(name))
                assertTrue(query && opcodes.contains(103), name);
            if (Set.of("ps_sparse_strip", "ps_image_quad", "ps_layer_composite").contains(name))
                assertTrue(opcodes.contains(95), name);
            if (Set.of("ps_sdf_box", "ps_glyph_quad", "ps_layer_composite", "ps_kawase_blur").contains(name))
                assertTrue(opcodes.contains(88), name);
        }
        assertEquals(10, fragments);
    }

    /// Serializes a modified stream without repairing its instructions.
    private static void reject(int[] words) {
        byte[] bytes = new byte[4 * words.length];
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(words);
        assertThrows(IllegalArgumentException.class, () -> SpirvVerifier.verify(bytes));
    }

    /// Moves a complete instruction behind a later one, preserving word counts and all IDs.
    private static void move(int[] w, int first, int last) {
        int count = w[first] >>> 16;
        int end = last + (w[last] >>> 16);
        int[] saved = Arrays.copyOfRange(w, first, first + count);
        System.arraycopy(w, first + count, w, first, end - first - count);
        System.arraycopy(saved, 0, w, end - count, count);
    }

    /// Negative fixtures exercise separate verifier invariants rather than corrupting framing alone.
    @Test void rejectsBrokenModules() {
        byte[] good = OrutoUiShaders.spirvBytes("ps_sdf_box");
        SpirvVerifier.verify(good);
        assertThrows(IllegalArgumentException.class, () -> SpirvVerifier.verify(Arrays.copyOf(good, good.length - 1)));
        int[] w = words(good);
        w[0] = 0;
        reject(w);
        w = words(good);
        w[find(w, 15) + 2] = w[3];
        reject(w);
        w = words(good);
        int ret = find(w, 253);
        int[] shorter = new int[w.length - 1];
        System.arraycopy(w, 0, shorter, 0, ret);
        System.arraycopy(w, ret + 1, shorter, ret, w.length - ret - 1);
        reject(shorter);
        w = words(good);
        int firstLocal = find(w, 248) + 2;
        assertEquals(59, w[firstLocal] & 65535);
        int after = firstLocal;
        while ((w[after] & 65535) == 59) after += w[after] >>> 16;
        move(w, firstLocal, after);
        reject(w);
        w = words(good);
        int merge = find(w, 247);
        move(w, merge, merge + (w[merge] >>> 16));
        reject(w);
    }
}
