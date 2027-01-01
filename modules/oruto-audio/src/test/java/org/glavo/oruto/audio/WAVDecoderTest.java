package org.glavo.oruto.audio;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/// Tests pure-Java WAV decoding across integer PCM, IEEE float, extensible headers, and invalid inputs.
@NotNullByDefault
final class WavDecoderTest {
    @Test
    void decodesPcm8Bit16Bit24Bit32BitAndFloat32() throws IOException {
        byte[] wav8 = buildWav(1, 48_000, 1, 8, new byte[]{(byte) 128, (byte) 255, 0});
        AudioClip c8 = AudioClip.fromWAV(wav8);
        assertEquals(3, c8.frameCount());
        assertEquals(0f, c8.toFloatPCM()[0], 1e-4f);
        assertEquals(127f / 128f, c8.toFloatPCM()[1], 1e-4f);
        assertEquals(-1f, c8.toFloatPCM()[2], 1e-4f);

        ByteBuffer b16 = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
        b16.putShort((short) 16_384).putShort((short) -16_384);
        AudioClip c16 = AudioClip.fromWAV(buildWav(1, 44_100, 2, 16, b16.array()));
        assertEquals(1, c16.frameCount());
        assertEquals(44_100, c16.sampleRate());
        assertEquals(0.5f, c16.toFloatPCM()[0], 1e-4f);
        assertEquals(-0.5f, c16.toFloatPCM()[1], 1e-4f);

        byte[] b24 = {0, 0, 0x40, 0, 0, (byte) 0xC0}; // +0.5, -0.5
        AudioClip c24 = AudioClip.fromWAV(buildWav(1, 48_000, 1, 24, b24));
        assertEquals(0.5f, c24.toFloatPCM()[0], 1e-5f);
        assertEquals(-0.5f, c24.toFloatPCM()[1], 1e-5f);

        ByteBuffer b32 = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
        b32.putInt(1_073_741_824).putInt(-1_073_741_824);
        AudioClip c32 = AudioClip.fromWAV(buildWav(1, 96_000, 1, 32, b32.array()));
        assertEquals(0.5f, c32.toFloatPCM()[0], 1e-5f);
        assertEquals(-0.5f, c32.toFloatPCM()[1], 1e-5f);

        ByteBuffer bf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
        bf.putFloat(0.75f).putFloat(Float.NaN);
        AudioClip cf = AudioClip.fromWAV(buildWav(3, 48_000, 1, 32, bf.array()));
        assertEquals(0.75f, cf.toFloatPCM()[0], 1e-6f);
        assertEquals(0f, cf.toFloatPCM()[1], 1e-6f);
    }

    @Test
    void decodesExtensibleWavFromPath(@TempDir Path dir) throws IOException {
        ByteBuffer payload = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
        payload.putFloat(0.25f).putFloat(-0.25f);
        byte[] wav = buildExtensibleFloatWav(48_000, 2, payload.array());
        Path file = dir.resolve("tone.wav");
        Files.write(file, wav);

        AudioClip clip = AudioClip.fromWAV(file);
        assertEquals(48_000, clip.sampleRate());
        assertEquals(2, clip.channels());
        assertEquals(1, clip.frameCount());
        assertArrayEquals(new float[]{0.25f, -0.25f}, clip.toFloatPCM(), 1e-6f);
    }

    @Test
    void rejectsMalformedOrTruncatedPayloads() {
        assertThrows(IOException.class, () -> AudioClip.fromWAV(new byte[4]));
        assertThrows(IOException.class, () -> AudioClip.fromWAV("NOPE1234WAVE".getBytes()));
        byte[] valid = buildWav(1, 48_000, 1, 16, new byte[]{0, 0, 1, 0});
        byte[] truncated = new byte[valid.length - 1];
        System.arraycopy(valid, 0, truncated, 0, truncated.length);
        assertThrows(IOException.class, () -> AudioClip.fromWAV(truncated));

        byte[] oddAlign = buildWav(1, 48_000, 1, 16, new byte[]{0, 0, 1});
        assertThrows(IOException.class, () -> AudioClip.fromWAV(oddAlign));

        byte[] unsupportedBits = buildWav(1, 48_000, 1, 12, new byte[]{0, 0});
        assertThrows(IOException.class, () -> AudioClip.fromWAV(unsupportedBits));
    }

    /// Builds a minimal valid RIFF/WAVE payload.
    private static byte[] buildWav(int tag, int rate, int channels, int bits, byte[] data) {
        int blockAlign = channels * (bits / 8);
        int totalSize = 44 + data.length;
        ByteBuffer buf = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN);
        buf.put((byte) 'R').put((byte) 'I').put((byte) 'F').put((byte) 'F');
        buf.putInt(totalSize - 8);
        buf.put((byte) 'W').put((byte) 'A').put((byte) 'V').put((byte) 'E');
        buf.put((byte) 'f').put((byte) 'm').put((byte) 't').put((byte) ' ');
        buf.putInt(16);
        buf.putShort((short) tag);
        buf.putShort((short) channels);
        buf.putInt(rate);
        buf.putInt(rate * blockAlign);
        buf.putShort((short) blockAlign);
        buf.putShort((short) bits);
        buf.put((byte) 'd').put((byte) 'a').put((byte) 't').put((byte) 'a');
        buf.putInt(data.length);
        buf.put(data);
        return buf.array();
    }

    /// Builds a minimal `WAVE_FORMAT_EXTENSIBLE` IEEE float WAV payload.
    private static byte[] buildExtensibleFloatWav(int rate, int channels, byte[] data) {
        int blockAlign = channels * 4;
        int totalSize = 12 + 8 + 40 + 8 + data.length;
        ByteBuffer buf = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN);
        buf.put((byte) 'R').put((byte) 'I').put((byte) 'F').put((byte) 'F');
        buf.putInt(totalSize - 8);
        buf.put((byte) 'W').put((byte) 'A').put((byte) 'V').put((byte) 'E');
        buf.put((byte) 'f').put((byte) 'm').put((byte) 't').put((byte) ' ');
        buf.putInt(40);
        buf.putShort((short) 0xFFFE);
        buf.putShort((short) channels);
        buf.putInt(rate);
        buf.putInt(rate * blockAlign);
        buf.putShort((short) blockAlign);
        buf.putShort((short) 32);
        buf.putShort((short) 22);
        buf.putShort((short) 32);
        buf.putInt(0x3);
        buf.putInt(0x00000003);
        buf.put(new byte[]{
                0x00, 0x00, 0x10, 0x00,
                (byte) 0x80, 0x00, 0x00, (byte) 0xAA,
                0x00, 0x38, (byte) 0x9B, 0x71
        });
        buf.put((byte) 'd').put((byte) 'a').put((byte) 't').put((byte) 'a');
        buf.putInt(data.length);
        buf.put(data);
        return buf.array();
    }
}
