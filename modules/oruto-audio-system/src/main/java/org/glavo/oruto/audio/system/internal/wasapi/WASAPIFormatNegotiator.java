package org.glavo.oruto.audio.system.internal.wasapi;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.glavo.oruto.audio.AudioFormat;
import org.glavo.oruto.audio.AudioSampleFormat;
import org.glavo.oruto.win32.abi.Win32GUID;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.*;

/// Package-private WASAPI `WAVEFORMATEX`/`WAVEFORMATEXTENSIBLE` parser and builder
/// extracted from {@link WASAPIAudioBackend}.
@NotNullByDefault
@SuppressWarnings("restricted")
final class WASAPIFormatNegotiator {
    /// Wave format tags.
    private static final int WAVE_FORMAT_PCM = 0x0001;
    private static final int WAVE_FORMAT_IEEE_FLOAT = 0x0003;
    private static final int WAVE_FORMAT_EXTENSIBLE = 0xFFFE;

    /// Global arena holding immutable format subtype GUID constants.
    private static final Arena GUID_ARENA = Arena.global();
    private static final MemorySegment SUBTYPE_PCM = Win32GUID.encode(
            GUID_ARENA, 0x00000001, 0x0000, 0x0010, 0x80, 0x00, 0x00, 0xAA, 0x00, 0x38, 0x9B, 0x71);
    private static final MemorySegment SUBTYPE_IEEE_FLOAT = Win32GUID.encode(
            GUID_ARENA, 0x00000003, 0x0000, 0x0010, 0x80, 0x00, 0x00, 0xAA, 0x00, 0x38, 0x9B, 0x71);

    private WASAPIFormatNegotiator() {}

    /// Parses a `WAVEFORMATEX` or `WAVEFORMATEXTENSIBLE` pointer returned by WASAPI.
    static AudioFormat parseWaveFormat(MemorySegment ptr) throws IOException {
        MemorySegment seg = ptr.reinterpret(40);
        int tag = Short.toUnsignedInt(seg.get(JAVA_SHORT_UNALIGNED, 0));
        int channels = Short.toUnsignedInt(seg.get(JAVA_SHORT_UNALIGNED, 2));
        int sampleRate = seg.get(JAVA_INT_UNALIGNED, 4);
        int bitsPerSample = Short.toUnsignedInt(seg.get(JAVA_SHORT_UNALIGNED, 14));
        int effectiveTag = tag == WAVE_FORMAT_EXTENSIBLE ? seg.get(JAVA_INT_UNALIGNED, 24) : tag;
        AudioSampleFormat sampleFormat = switch (effectiveTag) {
            case WAVE_FORMAT_IEEE_FLOAT -> {
                if (bitsPerSample != 32) {
                    throw new IOException("Unsupported WASAPI float bit depth: " + bitsPerSample);
                }
                yield AudioSampleFormat.FLOAT32;
            }
            case WAVE_FORMAT_PCM -> switch (bitsPerSample) {
                case 16 -> AudioSampleFormat.INT16;
                case 24 -> AudioSampleFormat.INT24_PACKED;
                case 32 -> AudioSampleFormat.INT32;
                default -> throw new IOException("Unsupported WASAPI PCM bit depth: " + bitsPerSample);
            };
            default -> throw new IOException("Unsupported WASAPI wave format tag: 0x" + Integer.toHexString(effectiveTag));
        };
        if (channels < AudioFormat.MIN_CHANNELS || channels > AudioFormat.MAX_CHANNELS
                || sampleRate < AudioFormat.MIN_SAMPLE_RATE || sampleRate > AudioFormat.MAX_SAMPLE_RATE) {
            throw new IOException("Unsupported WASAPI mix format: " + sampleRate + " Hz, " + channels + " ch");
        }
        return new AudioFormat(sampleRate, channels, sampleFormat);
    }

    /// Builds a 40-byte `WAVEFORMATEXTENSIBLE` descriptor for exclusive hardware requests.
    static MemorySegment buildWaveFormatExtensible(AudioFormat format, Arena arena) {
        MemorySegment seg = arena.allocate(40, 4);
        int bits = format.sampleFormat().bytesPerSample() * 8;
        int blockAlign = format.bytesPerFrame();
        int channelMask = switch (format.channels()) {
            case 1 -> 0x4;
            case 2 -> 0x3;
            case 4 -> 0x33;
            case 6 -> 0x3F;
            case 8 -> 0x63F;
            default -> (1 << format.channels()) - 1;
        };
        seg.set(JAVA_SHORT, 0, (short) WAVE_FORMAT_EXTENSIBLE);
        seg.set(JAVA_SHORT, 2, (short) format.channels());
        seg.set(JAVA_INT, 4, format.sampleRate());
        seg.set(JAVA_INT, 8, format.sampleRate() * blockAlign);
        seg.set(JAVA_SHORT, 12, (short) blockAlign);
        seg.set(JAVA_SHORT, 14, (short) bits);
        seg.set(JAVA_SHORT, 16, (short) 22);
        seg.set(JAVA_SHORT, 18, (short) bits);
        seg.set(JAVA_INT, 20, channelMask);
        MemorySegment sub = format.sampleFormat().isFloatingPoint() ? SUBTYPE_IEEE_FLOAT : SUBTYPE_PCM;
        MemorySegment.copy(sub, 0L, seg, 24L, 16L);
        return seg;
    }
}
