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
            channel.clearPopup();
            assertNull(channel.popupFrame());
            assertEquals(6, changes.get());
            assertThrows(IllegalArgumentException.class, () -> channel.submitPixels(2,2,8,format,true,data,List.of(b)));
            assertThrows(IllegalArgumentException.class, () -> channel.submitPopupPixels(Rect.EMPTY,4,4,15,format,true,data));
            assertThrows(IllegalArgumentException.class, () -> new NativeViewPlacement(a,b,Float.NaN,true,false));
        }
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
