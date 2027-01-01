package org.glavo.oruto.shader.tests;

import org.glavo.oruto.shader.emit.DXBCVerifier;
import org.glavo.oruto.shader.ir.ShaderStage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HexFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Native checksum vectors and malformed SM 5 programs.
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

    /// Malformed programs with matching checksums reach the instruction checks.
    private static void reject(String reason, String digest, int... tokens) {
        int size = 92 + 4 * tokens.length;
        var bytes = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x43425844).put(HexFormat.of().parseHex(digest)).putInt(1).putInt(size).putInt(3)
                .putInt(44).putInt(60).putInt(76)
                .putInt(0x4e475349).putInt(8).putInt(0).putInt(8)
                .putInt(0x4e47534f).putInt(8).putInt(0).putInt(8)
                .putInt(0x58454853).putInt(size - 84).putInt(0x50).putInt(tokens.length + 2);
        bytes.asIntBuffer().put(tokens);
        var failure = assertThrows(IllegalArgumentException.class, () -> DXBCVerifier.verify(bytes.array()));
        assertEquals(reason, failure.getMessage());
    }

    /// Instruction lengths, trailing ret and structured branches are mandatory.
    @Test void malformedControlFlow() {
        reject("Invalid SM 5 instruction length", "a488ce99ee6a0700f01b5e3bb2ca027e",
                0x200003e);
        reject("Unterminated SM 5 program", "df213b6f7bf1d8bd10df0872b048c8ed",
                0x100086a);
        reject("Unexpected else", "f8d7734c0fcb073c54d1e66f683e2fb5",
                0x1000012, 0x100003e);
        reject("Unterminated SM 5 program", "e464094997ebd5387290e43fca73fb7a",
                0x1000030, 0x100003e);
        reject("Break outside loop", "84a9c4781125af735eb6aac4544eae33",
                0x3040003, 0x4001, 0xffffffff, 0x100003e);
        reject("Unterminated SM 5 program", "302e91dbd07b9b4755883ef9d7ed2cba",
                0x304001f, 0x4001, 1, 0x100003e);
    }

    /// Operands may only reference declared registers, lanes and buffer elements.
    @Test void undeclaredRegisters() {
        reject("Invalid destination register", "9bc5176a7781634eacdf206d8f9b6369",
                0x2000068, 1, 0x5000036, 0x100012, 1, 0x4001, 0, 0x100003e);
        reject("Undeclared input lane", "0b39e06f856295a4773c6bc78b996684",
                0x2000068, 1, 0x5000036, 0x100012, 0, 0x10100a, 0, 0x100003e);
        reject("Invalid constant buffer index", "20b481dc0ede6541a95b8533c5b5de6c",
                0x4000059, 0x208e46, 0, 1, 0x2000068, 1, 0x6000036, 0x100012, 0, 0x20800a,
                0, 1, 0x100003e);
        reject("Invalid destination register", "dd45f8aa2417b0644a9a325e29caed42",
                0x5000036, 0x102012, 0, 0x4001, 0, 0x100003e);
        reject("Undeclared texture", "e570dfd7c8e45c96ad7b0ce74a82bbfa",
                0x2000068, 1, 0x8900103d, 0x800000c2, 0x155543, 0x100032, 0, 0x4001, 0, 0x107e46,
                2, 0x100003e);
        reject("Undeclared sampler", "93a910fb4e193541b7238fc30b3bb952",
                0x4001858, 0x107000, 0, 0x5555, 0x2000068, 1, 0x8d000048, 0x800000c2, 0x155543, 0x1000f2,
                0, 0x4001, 0, 0x107e46, 0, 0x106000, 1, 0x4001, 0, 0x100003e);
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
