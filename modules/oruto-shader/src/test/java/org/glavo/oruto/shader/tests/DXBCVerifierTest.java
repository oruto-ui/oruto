package org.glavo.oruto.shader.tests;

import org.glavo.oruto.shader.emit.DXBCVerifier;
import org.glavo.oruto.shader.ir.ShaderStage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HexFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Independent known answers from Windows d3dcompiler_47.dll.
@NotNullByDefault
final class DXBCVerifierTest {
    /// D3DCompile("void main() {}", "ps_5_0"), D3DStripShader, then D3DSetBlobPart(PRIVATE_DATA).
    private static byte[] reference(int padding, String digest) {
        int size = 112 + padding;
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x43425844).put(HexFormat.of().parseHex(digest)).putInt(1).putInt(size).putInt(4)
                .putInt(48).putInt(64).putInt(80).putInt(104)
                .putInt(0x4e475349).putInt(8).putInt(0).putInt(8)
                .putInt(0x4e47534f).putInt(8).putInt(0).putInt(8)
                .putInt(0x58454853).putInt(16).putInt(0x50).putInt(4).putInt(0x0100086a).putInt(0x0100003e)
                .putInt(0x56495250).putInt(padding).array();
    }

    /// Exercises tails of 52, 56, 60 and 0 bytes after the checksum field.
    @Test void acceptsNativeChecksums() {
        DXBCVerifier.verify(reference(24, "456568fb5569d37358c773ea12b9a64c"));
        DXBCVerifier.verify(reference(28, "5cc906c9c4b87cff79cd513d09ef9140"));
        DXBCVerifier.verify(reference(32, "a1f8348d43ca1ee0ad41fef3fba10223"));
        DXBCVerifier.verify(reference(36, "89d457bdf11fa04ef6d295db1066b56c"));
    }

    /// The header and even ignored private data are covered.
    @Test void rejectsCorruptionAndWrongStage() {
        var bytes = reference(28, "5cc906c9c4b87cff79cd513d09ef9140");
        assertThrows(IllegalArgumentException.class, () -> DXBCVerifier.verifyEntry(bytes, ShaderStage.VERTEX));
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] ^= 1;
            assertThrows(IllegalArgumentException.class, () -> DXBCVerifier.verify(bytes));
            bytes[i] ^= 1;
            byte[] truncated = java.util.Arrays.copyOf(bytes, i);
            assertThrows(IllegalArgumentException.class, () -> DXBCVerifier.verify(truncated));
        }
    }
}
