package org.glavo.oruto.spi.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.nativeview.*;
import org.glavo.oruto.spi.external.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.output.*;
import java.lang.foreign.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Borrowed-buffer ownership and damage coalescing.
@NotNullByDefault
class ExternalAndNativeViewSpiTest {
    /// A producer may recycle its buffer while old snapshots are retained.
    @Test void snapshots() throws InterruptedException {
        var data = MemorySegment.ofBuffer(ByteBuffer.allocateDirect(64));
        var format = GpuTextureFormat.BGRA8_UNORM;
        var a = new IntRect(1, 1, 1, 1);
        var b = new IntRect(2, 2, 1, 1);
        var changes = new AtomicInteger();
        try (var channel = new ExternalSurfaceChannel()) {
            channel.setFrameAvailableListener(changes::incrementAndGet);
            channel.submitPixels(4, 4, 16, format, true, data.fill((byte) 1), List.of());
            var old = channel.pixelFrame();
            assertTrue(old.pixels().isReadOnly());
            assertTrue(old.pixels().isNative());
            Thread.startVirtualThread(() -> {
                channel.submitPixels(4, 4, 16, format, true, data.fill((byte) 2), List.of(a));
                channel.submitPixels(4, 4, 16, format, true, data.fill((byte) 3), List.of(b));
            }).join();
            var next = channel.pixelFrame();
            assertEquals(List.of(a,b), next.dirtyRects());
            assertEquals(1, next.pixels().get(ValueLayout.JAVA_BYTE, 0));
            assertEquals(2, next.pixels().get(ValueLayout.JAVA_BYTE, 20));
            assertEquals(3, next.pixels().get(ValueLayout.JAVA_BYTE, 40));
            channel.submitPixels(2, 2, 16, format, true, data, List.of(a));
            assertTrue(channel.pixelFrame().dirtyRects().isEmpty());
            assertEquals(1, old.pixels().get(ValueLayout.JAVA_BYTE, 20));
            channel.submitPopupPixels(new Rect(0,0,2,2), 2,2,8,format,true,data);
            assertTrue(channel.popupFrame().pixels().isReadOnly());
            assertTrue(channel.popupFrame().pixels().isNative());
            channel.clearPopup();
            assertNull(channel.popupFrame());
            assertEquals(6, changes.get());
            assertThrows(IllegalArgumentException.class, () -> channel.submitPixels(2,2,8,format,true,data,List.of(b)));
            assertThrows(IllegalArgumentException.class, () -> channel.submitPopupPixels(Rect.EMPTY,4,4,15,format,true,data));
            assertThrows(IllegalArgumentException.class, () -> new NativeViewPlacement(a,b,Float.NaN,true,false));
        }
    }

    /// Padded heap rows remain isolated from producer writes, later damage and channel teardown.
    @Test void heapSnapshots() {
        var format = GpuTextureFormat.BGRA8_UNORM;
        var dirty = new IntRect(1, 1, 1, 1);
        int[] rows = {1, 2, 0, 3, 4};
        var source = MemorySegment.ofArray(rows);
        ExternalPixelFrame original;
        ExternalPopupFrame popup;
        try (var channel = new ExternalSurfaceChannel()) {
            assertNull(channel.pixelFrame());
            channel.submitPixels(2, 2, 12, format, true, source, List.of());
            channel.submitPopupPixels(new Rect(0, 0, 2, 2), 2, 2, 12, format, true, source);
            Arrays.fill(rows, 5);
            original = channel.pixelFrame();
            assertSame(original, channel.pixelFrame());
            assertFalse(original.pixels().isNative());
            assertTrue(original.pixels().isReadOnly());
            assertEquals(8, original.strideBytes());
            popup = channel.popupFrame();
            assertFalse(popup.pixels().isNative());
            assertTrue(popup.pixels().isReadOnly());
            assertEquals(12, popup.strideBytes());
            channel.submitPixels(2, 2, 12, format, true, source.asReadOnly(), List.of(dirty));
            var updated = channel.pixelFrame();
            assertEquals(List.of(dirty), updated.dirtyRects());
            assertArrayEquals(new int[]{1, 2, 3, 5}, updated.pixels().toArray(ValueLayout.JAVA_INT_UNALIGNED));
            var nativeRows = MemorySegment.ofBuffer(ByteBuffer.allocateDirect(4));
            channel.submitPixels(1, 1, 4, format, true, nativeRows, List.of());
            assertTrue(channel.pixelFrame().pixels().isNative());
            var bytes = MemorySegment.ofArray(new byte[]{6, 7, 8}).asReadOnly();
            channel.submitPixels(3, 1, 3, GpuTextureFormat.R8_UNORM, false, bytes, List.of());
            var gray = channel.pixelFrame();
            assertFalse(gray.pixels().isNative());
            assertArrayEquals(new byte[]{6, 7, 8}, gray.pixels().toArray(ValueLayout.JAVA_BYTE));
        }
        assertArrayEquals(new int[]{1, 2, 3, 4}, original.pixels().toArray(ValueLayout.JAVA_INT_UNALIGNED));
        assertArrayEquals(new int[]{1, 2, 0, 3, 4}, popup.pixels().toArray(ValueLayout.JAVA_INT_UNALIGNED));
    }

    /// Rendering leases survive replacement and close. Software reads freeze only the requested revision.
    @Test void retainedTextures() {
        var releases = new AtomicInteger();
        var reads = new AtomicInteger();
        var desc = new SharedTextureDescriptor(SharedTextureHandleKind.DXGI_SHARED_HANDLE, 2, 2, 2,
                GpuTextureFormat.BGRA8_UNORM, 87, 0);
        ExternalSharedFrame first;
        ExternalSharedFrame second;
        try (var channel = new ExternalSurfaceChannel()) {
            long revision = channel.submitSharedTexture(() -> desc, true, releases::incrementAndGet, version -> {
                reads.incrementAndGet();
                return new ExternalPixelFrame(version, 2, 2, 8, desc.format(), true,
                        MemorySegment.ofArray(new int[4]), List.of());
            });
            first = Objects.requireNonNull(channel.sharedFrame());
            second = Objects.requireNonNull(channel.sharedFrame());
            assertEquals(0, reads.get());
            assertEquals(revision, first.revision());
            assertEquals(revision, second.revision());
            var snapshot = Objects.requireNonNull(channel.pixelFrame());
            assertSame(snapshot, Objects.requireNonNull(first.pixelFallback()).get());
            assertEquals(revision, snapshot.revision());
            assertEquals(1, reads.get());
            channel.submitSharedTexture(() -> desc, true, releases::incrementAndGet, v -> fail());
            assertEquals(0, releases.get());
            var release = Objects.requireNonNull(first.onGpuRelease());
            release.run();
            release.run();
            assertEquals(0, releases.get());
        }
        assertEquals(1, releases.get());
        Objects.requireNonNull(second.onGpuRelease()).run();
        assertEquals(2, releases.get());
    }

    /// A failed descriptor wait cannot leave an invisible lease behind.
    @Test void failedSharedWait() {
        var releases = new AtomicInteger();
        try (var channel = new ExternalSurfaceChannel()) {
            channel.submitSharedTexture(() -> { throw new IllegalStateException(); }, true,
                    releases::incrementAndGet, v -> fail());
            assertThrows(IllegalStateException.class, channel::sharedFrame);
        }
        assertEquals(1, releases.get());
    }

    /// Rejection and stale fallback requests must not strand or reuse a retired texture.
    @Test void retiredSnapshot() {
        var releases = new AtomicInteger();
        var desc = new SharedTextureDescriptor(SharedTextureHandleKind.DXGI_SHARED_HANDLE, 1, 2, 2,
                GpuTextureFormat.BGRA8_UNORM, 87, 0);
        var channel = new ExternalSurfaceChannel();
        channel.submitSharedTexture(() -> desc, true, releases::incrementAndGet, v -> fail());
        var frame = Objects.requireNonNull(channel.sharedFrame());
        channel.close();
        assertEquals(0, releases.get());
        Objects.requireNonNull(frame.onGpuRelease()).run();
        assertThrows(IllegalStateException.class, Objects.requireNonNull(frame.pixelFallback())::get);
        assertThrows(IllegalStateException.class, () ->
                channel.submitSharedTexture(() -> desc, true, releases::incrementAndGet, v -> fail()));
        assertEquals(2, releases.get());
    }

    /// Superseded and never-imported GPU frames release exactly once.
    @Test void release() {
        var count = new AtomicInteger();
        var desc = new SharedTextureDescriptor(SharedTextureHandleKind.DXGI_SHARED_HANDLE, 1, 2, 2,
                GpuTextureFormat.BGRA8_UNORM, 87, 0);
        try (var channel = new ExternalSurfaceChannel()) {
            channel.submitSharedTexture(desc, true, count::incrementAndGet);
            channel.submitSharedTexture(desc, true, count::incrementAndGet);
            assertEquals(1, count.get());
        }
        assertEquals(2, count.get());
    }
}
