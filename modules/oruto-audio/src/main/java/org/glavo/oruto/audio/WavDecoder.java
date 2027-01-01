package org.glavo.oruto.audio;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;

/// Pure-Java RIFF/WAVE decoder supporting PCM 8/16/24/32-bit, IEEE float 32-bit, and `WAVE_FORMAT_EXTENSIBLE`.
@NotNullByDefault
final class WavDecoder {
    /// Standard RIFF integer PCM format tag.
    private static final int WAVE_FORMAT_PCM = 0x0001;
    /// Standard RIFF IEEE floating-point format tag.
    private static final int WAVE_FORMAT_IEEE_FLOAT = 0x0003;
    /// Extensible wave format header tag.
    private static final int WAVE_FORMAT_EXTENSIBLE = 0xFFFE;
    /// Guardrail cap preventing corrupted chunk sizes from exhausting heap memory (256 MiB of float PCM).
    private static final long MAX_DECODED_BYTES = 256L * 1024L * 1024L;
    /// Shared tail bytes of Microsoft `KSDATAFORMAT_SUBTYPE_*` GUIDs after the 32-bit subformat tag.
    private static final byte[] SUBFORMAT_TAIL = {
            0x00, 0x00, 0x10, 0x00,
            (byte) 0x80, 0x00, 0x00, (byte) 0xAA,
            0x00, 0x38, (byte) 0x9B, 0x71
    };

    /// Utility class.
    private WavDecoder() {}

    /// Decodes a complete WAV payload into normalized interleaved float PCM in `[-1.0, 1.0]`.
    static AudioClip decode(byte[] wavBytes) throws IOException {
        if (wavBytes.length < 12) {
            throw new IOException("WAV payload too short: " + wavBytes.length + " bytes");
        }
        ByteBuffer buf = ByteBuffer.wrap(wavBytes).order(ByteOrder.LITTLE_ENDIAN);
        if (buf.get(0) != 'R' || buf.get(1) != 'I' || buf.get(2) != 'F' || buf.get(3) != 'F') {
            throw new IOException("Missing RIFF header");
        }
        if (buf.get(8) != 'W' || buf.get(9) != 'A' || buf.get(10) != 'V' || buf.get(11) != 'E') {
            throw new IOException("Missing WAVE identifier");
        }

        long riffDeclaredEnd = Integer.toUnsignedLong(buf.getInt(4)) + 8L;
        int limit = (int) Math.min(wavBytes.length, riffDeclaredEnd);
        if (riffDeclaredEnd < 12L || limit < 12) {
            throw new IOException("Invalid RIFF chunk size");
        }

        boolean hasFmt = false;
        boolean hasData = false;
        int encodingTag = 0;
        int channels = 0;
        int sampleRate = 0;
        int blockAlign = 0;
        int bitsPerSample = 0;
        int dataOffset = 0;
        int dataSize = 0;

        int pos = 12;
        while (pos + 8 <= limit) {
            int chunkId = buf.getInt(pos);
            long chunkLen = Integer.toUnsignedLong(buf.getInt(pos + 4));
            long payloadStart = pos + 8L;
            long payloadEnd = payloadStart + chunkLen;
            if (payloadEnd > limit) {
                throw new IOException("Truncated WAV chunk at offset " + pos + " (size " + chunkLen + ")");
            }

            if (chunkId == 0x20746D66) { // "fmt "
                if (chunkLen < 16L) {
                    throw new IOException("WAV fmt chunk too short: " + chunkLen);
                }
                int fmtPos = (int) payloadStart;
                int formatTag = Short.toUnsignedInt(buf.getShort(fmtPos));
                channels = Short.toUnsignedInt(buf.getShort(fmtPos + 2));
                sampleRate = buf.getInt(fmtPos + 4);
                blockAlign = Short.toUnsignedInt(buf.getShort(fmtPos + 12));
                bitsPerSample = Short.toUnsignedInt(buf.getShort(fmtPos + 14));

                if (formatTag == WAVE_FORMAT_EXTENSIBLE) {
                    if (chunkLen < 40L) {
                        throw new IOException("Truncated WAVE_FORMAT_EXTENSIBLE fmt chunk");
                    }
                    int cbSize = Short.toUnsignedInt(buf.getShort(fmtPos + 16));
                    if (cbSize < 22) {
                        throw new IOException("Invalid WAVE_FORMAT_EXTENSIBLE cbSize: " + cbSize);
                    }
                    int subTag = buf.getInt(fmtPos + 24);
                    if (!matchesSubtypeTail(wavBytes, fmtPos + 28)) {
                        throw new IOException("Unsupported WAVE_FORMAT_EXTENSIBLE subformat GUID");
                    }
                    encodingTag = subTag;
                } else {
                    encodingTag = formatTag;
                }
                hasFmt = true;
            } else if (chunkId == 0x61746164) { // "data"
                dataOffset = (int) payloadStart;
                dataSize = (int) chunkLen;
                hasData = true;
                if (hasFmt) {
                    break;
                }
            }

            long nextPos = payloadEnd + (chunkLen & 1L);
            if (nextPos <= pos) {
                throw new IOException("Corrupt WAV chunk progression");
            }
            pos = (int) Math.min(limit, nextPos);
        }

        if (!hasFmt) {
            throw new IOException("WAV payload missing fmt chunk");
        }
        if (!hasData) {
            throw new IOException("WAV payload missing data chunk");
        }
        if (channels < AudioFormat.MIN_CHANNELS || channels > AudioFormat.MAX_CHANNELS) {
            throw new IOException("Unsupported WAV channel count: " + channels);
        }
        if (sampleRate < AudioFormat.MIN_SAMPLE_RATE || sampleRate > AudioFormat.MAX_SAMPLE_RATE) {
            throw new IOException("Unsupported WAV sample rate: " + sampleRate);
        }
        int expectedBlockAlign = switch (encodingTag) {
            case WAVE_FORMAT_PCM -> {
                if (bitsPerSample != 8 && bitsPerSample != 16 && bitsPerSample != 24 && bitsPerSample != 32) {
                    throw new IOException("Unsupported PCM bit depth: " + bitsPerSample);
                }
                yield channels * (bitsPerSample / 8);
            }
            case WAVE_FORMAT_IEEE_FLOAT -> {
                if (bitsPerSample != 32) {
                    throw new IOException("Unsupported IEEE float bit depth: " + bitsPerSample);
                }
                yield channels * 4;
            }
            default -> throw new IOException("Unsupported WAV format tag: 0x" + Integer.toHexString(encodingTag));
        };
        if (blockAlign != expectedBlockAlign) {
            throw new IOException("Invalid WAV blockAlign: " + blockAlign + " (expected " + expectedBlockAlign + ")");
        }
        if (dataSize % blockAlign != 0) {
            throw new IOException("WAV data chunk length " + dataSize + " is not aligned to blockAlign " + blockAlign);
        }

        int frameCount = dataSize / blockAlign;
        long totalSamples = (long) frameCount * channels;
        if (totalSamples * Float.BYTES > MAX_DECODED_BYTES || totalSamples > Integer.MAX_VALUE) {
            throw new IOException("Decoded WAV size exceeds safety limit: " + totalSamples + " samples");
        }

        float[] samples = new float[(int) totalSamples];
        decodeSamples(buf, wavBytes, dataOffset, (int) totalSamples, encodingTag, bitsPerSample, samples);
        return new AudioClip(samples, sampleRate, channels, frameCount);
    }

    /// Checks the fixed 12-byte suffix of Microsoft PCM/float subformat GUIDs.
    private static boolean matchesSubtypeTail(byte[] data, int offset) {
        return Arrays.equals(data, offset, offset + SUBFORMAT_TAIL.length, SUBFORMAT_TAIL, 0, SUBFORMAT_TAIL.length);
    }

    /// Converts raw little-endian sample bytes into normalized `[-1.0, 1.0]` floats.
    private static void decodeSamples(
            ByteBuffer buf,
            byte[] raw,
            int dataOffset,
            int totalSamples,
            int encodingTag,
            int bitsPerSample,
            float[] out
    ) {
        if (encodingTag == WAVE_FORMAT_IEEE_FLOAT) {
            int offset = dataOffset;
            for (int i = 0; i < totalSamples; i++) {
                float value = buf.getFloat(offset);
                out[i] = Float.isFinite(value) ? value : 0f;
                offset += 4;
            }
            return;
        }
        switch (bitsPerSample) {
            case 8 -> {
                for (int i = 0; i < totalSamples; i++) {
                    int unsigned = raw[dataOffset + i] & 0xFF;
                    out[i] = (unsigned - 128) / 128f;
                }
            }
            case 16 -> {
                int offset = dataOffset;
                for (int i = 0; i < totalSamples; i++) {
                    out[i] = buf.getShort(offset) / 32_768f;
                    offset += 2;
                }
            }
            case 24 -> {
                int offset = dataOffset;
                for (int i = 0; i < totalSamples; i++) {
                    int b0 = raw[offset] & 0xFF;
                    int b1 = raw[offset + 1] & 0xFF;
                    int b2 = raw[offset + 2];
                    int value = (b2 << 16) | (b1 << 8) | b0;
                    out[i] = value / 8_388_608f;
                    offset += 3;
                }
            }
            case 32 -> {
                int offset = dataOffset;
                for (int i = 0; i < totalSamples; i++) {
                    out[i] = (float) (buf.getInt(offset) / 2_147_483_648.0);
                    offset += 4;
                }
            }
            default -> throw new IllegalStateException("Unexpected PCM bit depth: " + bitsPerSample);
        }
    }
}
