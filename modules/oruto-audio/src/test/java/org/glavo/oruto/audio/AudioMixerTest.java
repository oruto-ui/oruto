package org.glavo.oruto.audio;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests mixing math, resampling, soft clipping, looping, fade-out, format conversion, and zero-allocation hot path.
@NotNullByDefault
final class AudioMixerTest {
    @Test
    void mixesVoicesWithGainAndEqualPowerPan() {
        AudioFormat fmt = AudioFormat.STEREO_48K_FLOAT;
        AudioMixer mixer = new AudioMixer(8, fmt, 64);
        float[] mono = new float[64];
        Arrays.fill(mono, 0.2f);
        AudioClip clip = AudioClip.fromFloatPCM(mono, 48_000, 1);

        mixer.play(clip, 1.0f, 0.0f, false); // center -> 0.2, 0.2
        mixer.play(clip, 0.5f, -1.0f, false); // hard left -> 0.1 * sqrt(2), 0.0

        try (Arena arena = Arena.ofConfined()) {
            MemorySegment out = arena.allocate(fmt.bytesForFrames(64), 8);
            assertEquals(64, mixer.render(out, 64, fmt));
            float expectedL = 0.2f + (float) (0.1 * Math.sqrt(2.0));
            float expectedR = 0.2f;
            assertEquals(expectedL, out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, 0L), 1e-4f);
            assertEquals(expectedR, out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, 4L), 1e-4f);
        }
    }

    @Test
    void resamples44k1To48kLinearly() {
        AudioFormat fmt = new AudioFormat(48_000, 1, AudioSampleFormat.FLOAT32);
        AudioMixer mixer = new AudioMixer(4, fmt, 16);
        float[] ramp = new float[16];
        for (int i = 0; i < ramp.length; i++) {
            ramp[i] = i / 16f;
        }
        AudioClip clip = AudioClip.fromFloatPCM(ramp, 44_100, 1);
        mixer.play(clip, 1.0f, 0.0f, false);

        try (Arena arena = Arena.ofConfined()) {
            MemorySegment out = arena.allocate(fmt.bytesForFrames(16), 8);
            mixer.render(out, 16, fmt);
            double expectedStep = 44_100.0 / 48_000.0;
            float s0 = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, 0L);
            float s1 = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, 4L);
            assertEquals(0f, s0, 1e-5f);
            assertEquals((float) (expectedStep / 16.0), s1, 1e-4f);
        }
    }

    @Test
    void softClipperIsLinearBelowKneeAndBoundedAbove() {
        assertEquals(0.25f, AudioMixer.softClip(0.25f), 0f);
        assertEquals(-0.8f, AudioMixer.softClip(-0.8f), 0f);
        assertTrue(AudioMixer.softClip(10.0f) <= 1.0f);
        assertTrue(AudioMixer.softClip(-10.0f) >= -1.0f);
        assertTrue(AudioMixer.softClip(1.2f) > 0.8f && AudioMixer.softClip(1.2f) < 1.0f);
        assertEquals(0f, AudioMixer.softClip(Float.NaN));
    }

    @Test
    void loopsAndFadesOutToCompletion() {
        AudioFormat fmt = new AudioFormat(48_000, 1, AudioSampleFormat.FLOAT32);
        AudioMixer mixer = new AudioMixer(4, fmt, 64);
        float[] wave = {0.5f, 0.5f, 0.5f, 0.5f};
        AudioClip clip = AudioClip.fromFloatPCM(wave, 48_000, 1);
        AudioPlaybackHandle handle = mixer.play(clip, 1.0f, 0.0f, true);

        try (Arena arena = Arena.ofConfined()) {
            MemorySegment out = arena.allocate(fmt.bytesForFrames(64), 8);
            mixer.render(out, 64, fmt);
            assertTrue(handle.isPlaying());
            assertEquals(0.5f, out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, 63L * 4L), 1e-5f);

            // Fade out across 64 frames at 48 kHz -> ~1.333 ms.
            handle.fadeOut(Duration.ofNanos(Math.round(64.0 * 1_000_000_000.0 / 48_000.0)));
            mixer.render(out, 64, fmt);
            float first = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, 0L);
            float last = out.get(ValueLayout.JAVA_FLOAT_UNALIGNED, 63L * 4L);
            assertTrue(first > last);
            assertFalse(handle.isPlaying());
            assertEquals(0, mixer.activeVoices());
        }
    }

    @Test
    void convertsToInt16Int24AndInt32() {
        float[] sample = {0.5f, -0.5f};
        AudioClip clip = AudioClip.fromFloatPCM(sample, 48_000, 2);
        try (Arena arena = Arena.ofConfined()) {
            for (AudioSampleFormat sf : new AudioSampleFormat[]{
                    AudioSampleFormat.INT16, AudioSampleFormat.INT24_PACKED, AudioSampleFormat.INT32}) {
                AudioFormat fmt = new AudioFormat(48_000, 2, sf);
                AudioMixer mixer = new AudioMixer(2, fmt, 1);
                mixer.play(clip, 1.0f, 0.0f, false);
                MemorySegment out = arena.allocate(fmt.bytesForFrames(1), 8);
                mixer.render(out, 1, fmt);
                switch (sf) {
                    case INT16 -> {
                        assertEquals(16_384, out.get(ValueLayout.JAVA_SHORT_UNALIGNED, 0L), 1);
                        assertEquals(-16_384, out.get(ValueLayout.JAVA_SHORT_UNALIGNED, 2L), 1);
                    }
                    case INT24_PACKED -> {
                        int b0 = out.get(ValueLayout.JAVA_BYTE, 0L) & 0xFF;
                        int b1 = out.get(ValueLayout.JAVA_BYTE, 1L) & 0xFF;
                        int b2 = out.get(ValueLayout.JAVA_BYTE, 2L);
                        int val = (b2 << 16) | (b1 << 8) | b0;
                        assertEquals(4_194_304, val, 2);
                    }
                    case INT32 -> assertEquals(1_073_741_824, out.get(ValueLayout.JAVA_INT_UNALIGNED, 0L), 2);
                    default -> fail();
                }
            }
        }
    }

    @Test
    void steadyStateRenderAllocatesZeroBytes() {
        AudioFormat fmt = AudioFormat.STEREO_48K_FLOAT;
        AudioMixer mixer = new AudioMixer(8, fmt, 256);
        float[] loopData = new float[512];
        for (int i = 0; i < loopData.length; i++) {
            loopData[i] = 0.2f * (float) Math.sin(i * 0.05);
        }
        AudioClip clip = AudioClip.fromFloatPCM(loopData, 48_000, 2);
        mixer.warmup(fmt, 256, 16);
        mixer.play(clip, 0.8f, 0.1f, true);

        try (Arena arena = Arena.ofConfined()) {
            MemorySegment out = arena.allocate(fmt.bytesForFrames(256), 8);
            // Warm up active mixing path too so C2 compiles mixVoice/softClip/recordDuration.
            for (int i = 0; i < 64; i++) {
                mixer.render(out, 256, fmt);
            }
            var mx = ManagementFactory.getThreadMXBean();
            if (mx instanceof com.sun.management.ThreadMXBean sunMx && sunMx.isThreadAllocatedMemorySupported()) {
                long before = sunMx.getCurrentThreadAllocatedBytes();
                for (int i = 0; i < 200; i++) {
                    mixer.render(out, 256, fmt);
                }
                long allocated = sunMx.getCurrentThreadAllocatedBytes() - before;
                assertEquals(0L, allocated, "Expected 0 bytes allocated during steady-state AudioMixer.render");
            }
        }
    }
}
