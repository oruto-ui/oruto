package org.glavo.oruto.audio;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests wrap-around, partial I/O, flush, and concurrent SPSC integrity of [LockFreeAudioRingBuffer].
@NotNullByDefault
final class LockFreeAudioRingBufferTest {
    @Test
    void rejectsNonPowerOfTwoCapacity() {
        assertThrows(IllegalArgumentException.class,
                () -> new LockFreeAudioRingBuffer(12, 2, AudioSampleFormat.FLOAT32));
        assertThrows(IllegalArgumentException.class,
                () -> new LockFreeAudioRingBuffer(0, 2, AudioSampleFormat.FLOAT32));
    }

    @Test
    void wrapAroundFloatAndSegmentRoundTrip() {
        try (var ring = new LockFreeAudioRingBuffer(8, 2, AudioSampleFormat.FLOAT32);
             var arena = Arena.ofConfined()) {
            assertEquals(8, ring.capacityFrames());
            assertEquals(8, ring.availableWriteFrames());
            assertEquals(0, ring.availableReadFrames());

            float[] in1 = new float[12]; // 6 stereo frames
            for (int i = 0; i < in1.length; i++) {
                in1[i] = i + 1f;
            }
            assertEquals(6, ring.writeFloat(in1, 0, 6));
            assertEquals(6, ring.availableReadFrames());
            assertEquals(2, ring.availableWriteFrames());

            float[] out1 = new float[8]; // 4 frames
            assertEquals(4, ring.readFloat(out1, 0, 4));
            assertArrayEquals(new float[]{1, 2, 3, 4, 5, 6, 7, 8}, out1);

            // Force wrap-around write of 6 frames into remaining 2 tail slots + 4 head slots.
            float[] in2 = {10, 20, 30, 40, 50, 60, 70, 80, 90, 100, 110, 120};
            assertEquals(6, ring.writeFloat(in2, 0, 6));
            assertEquals(8, ring.availableReadFrames());
            assertEquals(0, ring.availableWriteFrames());
            // Writing when full returns 0 without overwriting unread frames.
            assertEquals(0, ring.writeFloat(in2, 0, 2));

            MemorySegment dst = arena.allocate(8L * ring.bytesPerFrame(), 8);
            assertEquals(8, ring.readSegment(dst, 8));
            float[] expected = {9, 10, 11, 12, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100, 110, 120};
            for (int i = 0; i < expected.length; i++) {
                assertEquals(expected[i], dst.get(ValueLayout.JAVA_FLOAT_UNALIGNED, i * 4L));
            }
            assertEquals(0, ring.availableReadFrames());
            assertEquals(8, ring.availableWriteFrames());
        }
    }

    @Test
    void clearAndRequestClearDiscardUnreadFrames() {
        try (var ring = LockFreeAudioRingBuffer.ofAtLeast(10, 1, AudioSampleFormat.INT16)) {
            assertEquals(16, ring.capacityFrames());
            short[] pcm = {100, 200, 300, 400};
            assertEquals(4, ring.writeInt16(pcm, 0, 4));
            ring.clear();
            assertEquals(0, ring.availableReadFrames());

            assertEquals(4, ring.writeInt16(pcm, 0, 4));
            ring.requestClear();
            assertEquals(0, ring.availableReadFrames());
            assertTrue(ring.applyPendingClear());
            assertEquals(0, ring.availableReadFrames());
        }
    }

    @Test
    void concurrentSingleProducerSingleConsumerIntegrity() throws InterruptedException {
        final int totalFrames = 200_000;
        final int chunkFrames = 64;
        try (var ring = new LockFreeAudioRingBuffer(1024, 2, AudioSampleFormat.FLOAT32)) {
            var failed = new AtomicBoolean();
            Thread producer = Thread.ofPlatform().start(() -> {
                float[] buf = new float[chunkFrames * 2];
                int sent = 0;
                while (sent < totalFrames && !failed.get()) {
                    int n = Math.min(chunkFrames, totalFrames - sent);
                    for (int i = 0; i < n; i++) {
                        int frame = sent + i;
                        buf[i * 2] = frame;
                        buf[i * 2 + 1] = -frame;
                    }
                    int written = ring.writeFloat(buf, 0, n);
                    sent += written;
                    if (written == 0) {
                        Thread.onSpinWait();
                    }
                }
            });

            float[] readBuf = new float[chunkFrames * 2];
            int received = 0;
            while (received < totalFrames) {
                int n = Math.min(chunkFrames, totalFrames - received);
                int read = ring.readFloat(readBuf, 0, n);
                for (int i = 0; i < read; i++) {
                    int expected = received + i;
                    if (readBuf[i * 2] != (float) expected || readBuf[i * 2 + 1] != (float) -expected) {
                        failed.set(true);
                        fail("Sample mismatch at frame " + expected + ": " + readBuf[i * 2] + ", " + readBuf[i * 2 + 1]);
                    }
                }
                received += read;
                if (read == 0) {
                    Thread.onSpinWait();
                }
            }
            producer.join(5_000L);
            assertFalse(producer.isAlive(), "Producer did not finish cleanly");
            assertFalse(failed.get());
        }
    }
}
